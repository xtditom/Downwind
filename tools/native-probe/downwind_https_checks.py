"""Offline transport checks executed by the embedded CPython debug probe."""

import io
import socket
import ssl
import unittest
from contextlib import contextmanager
from threading import Event
from time import monotonic
from unittest.mock import Mock, patch

import downwind_https as https
from downwind_transfer import BoundedResponse, TransferError
from downwind_transfer_controlled import APPROVED_URL, authorize


PUBLIC = (socket.AF_INET, socket.SOCK_STREAM, socket.IPPROTO_TCP, "", ("8.8.8.8", 443))
HEADERS = b"HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: 4\r\n\r\n"


class Wire:
    family = socket.AF_INET

    def __init__(self, incoming=b""):
        self.incoming = io.BytesIO(incoming)
        self.sent = bytearray()
        self.closed = False
        self.connect_ex = Mock(return_value=0)
        self.do_handshake = Mock()
        self.getpeername = Mock(return_value=PUBLIC[-1])

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.close()

    def close(self):
        self.closed = True

    def setblocking(self, blocking):
        assert blocking is False

    def recv_into(self, buffer):
        return self.incoming.readinto(buffer)

    def send(self, data):
        self.sent.extend(data)
        return len(data)

    def version(self):
        return "TLSv1.3"

    def selected_alpn_protocol(self):
        return "http/1.1"


class HttpsChecks(unittest.TestCase):
    @contextmanager
    def network(self, response=HEADERS + b"data", records=(PUBLIC,)):
        raw, secured = Wire(), Wire(response)
        tls = Mock(verify_mode=ssl.CERT_REQUIRED, check_hostname=True)
        tls.wrap_socket.return_value = secured
        with (patch.object(https.socket, "getaddrinfo", return_value=records) as dns,
              patch.object(https.socket, "socket", return_value=raw) as dial,
              patch.object(https.ssl, "create_default_context", return_value=tls) as context):
            yield raw, secured, dns, dial, tls, context

    def open(self, checkpoint=lambda: None, evidence=None, url=APPROVED_URL, limit=4):
        return https.open_https(url, limit, authorize, checkpoint, {} if evidence is None else evidence)

    def test_strict_policy_denies_before_dns(self):
        with self.network() as (_, _, dns, dial, _, _):
            for url in (APPROVED_URL.replace("developer.", "other."), APPROVED_URL + "x",
                        APPROVED_URL.replace("https:", "http:"), APPROVED_URL.replace(".org/", ".org:444/"),
                        APPROVED_URL + "?", APPROVED_URL + "#", APPROVED_URL.replace("//", "//user@")):
                with self.subTest(url=url), self.assertRaisesRegex(TransferError, "POLICY_DENIED"):
                    self.open(url=url)
            dns.assert_not_called()
            dial.assert_not_called()

    def test_dns_and_actual_peer(self):
        for invalid in ("127.0.0.1", "10.0.0.1", "224.0.0.1", "192.0.2.1"):
            with self.network(records=(PUBLIC, (*PUBLIC[:-1], (invalid, 443)))) as (_, _, _, dial, _, _):
                with self.assertRaisesRegex(TransferError, "POLICY_DENIED"):
                    self.open()
                dial.assert_not_called()
        with self.network() as (raw, secured, _, _, tls, _):
            raw.getpeername.return_value = ("8.8.4.4", 443)
            with self.assertRaisesRegex(TransferError, "POLICY_DENIED"):
                self.open()
            tls.wrap_socket.assert_not_called()
            self.assertTrue(raw.closed)
            self.assertEqual(secured.sent, b"")

    def test_dns_wait_is_bounded_and_late_answer_cannot_dial(self):
        release, started, returned = Event(), Event(), Event()

        def delayed(*args, **kwargs):
            started.set()
            release.wait(2)
            returned.set()
            return [PUBLIC]

        with self.network() as (_, _, dns, dial, _, _):
            dns.side_effect = delayed
            try:
                with self.assertRaisesRegex(TransferError, "DEADLINE"):
                    https.resolve("fixture.invalid", monotonic() + 0.1, lambda: None)
                self.assertTrue(started.is_set())
                self.assertFalse(returned.is_set())
                with self.assertRaisesRegex(TransferError, "BUSY"):
                    https.resolve("fixture.invalid", monotonic() + 1, lambda: None)
            finally:
                release.set()
                self.assertTrue(returned.wait(1))
                self.assertTrue(https.DNS_SLOT.acquire(timeout=1))
                https.DNS_SLOT.release()
            dial.assert_not_called()

    def test_tls_honors_sni_and_verified_trust_and_closes(self):
        evidence = {}
        actual = ssl.create_default_context(cafile=https.certifi.where())
        self.assertTrue(actual.check_hostname)
        self.assertEqual(actual.verify_mode, ssl.CERT_REQUIRED)
        with self.network() as (raw, secured, _, _, tls, context):
            body, length = self.open(evidence=evidence)
            self.assertEqual(length, 4)
            with body:
                self.assertEqual(body.read(2) + body.read(2), b"data")
                self.assertFalse(secured.closed)
            context.assert_called_once_with(cafile=https.certifi.where())
            raw.connect_ex.assert_called_once_with(PUBLIC[-1])
            tls.wrap_socket.assert_called_once_with(raw, server_hostname="developer.mozilla.org",
                                                   do_handshake_on_connect=False)
            self.assertEqual(secured.sent, b"GET /shared-assets/videos/flower.mp4 HTTP/1.1\r\n"
                             b"Host: developer.mozilla.org\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n")
            self.assertTrue(raw.closed and secured.closed and evidence["socket_closed"])

    def test_certificate_failure_stops_before_http(self):
        with self.network() as (raw, secured, _, _, _, _):
            secured.do_handshake.side_effect = ssl.SSLCertVerificationError("fixture")
            evidence = {"requests": 0}
            with self.assertRaisesRegex(TransferError, "TLS"):
                self.open(evidence=evidence)
            self.assertTrue(raw.closed and secured.closed and evidence["socket_closed"])
            self.assertEqual(evidence["requests"], 0)
            self.assertEqual(secured.sent, b"")

    def test_redirects_framing_and_encoding_are_rejected(self):
        cases = ((b"HTTP/1.1 302 Found\r\nLocation: https://other.invalid/\r\n\r\n", "UNEXPECTED_RESPONSE"),
                 (HEADERS.replace(b"Length: 4", b"Length: 5"), "SIZE_LIMIT"),
                 (HEADERS.replace(b"Length: 4", b"Length: -4"), "UNEXPECTED_RESPONSE"),
                 (HEADERS.replace(b"Length: 4", b"Length: 4\r\nContent-Length: 4"), "UNEXPECTED_RESPONSE"),
                 (HEADERS.replace(b"Length: 4", b"Length: 4\r\nTransfer-Encoding: chunked"), "UNEXPECTED_RESPONSE"),
                 (HEADERS.replace(b"Length: 4", b"Length: 4\r\nContent-Encoding: gzip"), "UNEXPECTED_RESPONSE"),
                 (HEADERS.replace(b"video/mp4", b"text/html"), "UNEXPECTED_RESPONSE"),
                 (HEADERS.replace(b"Content-Length: 4\r\n", b""), "UNEXPECTED_RESPONSE"),
                 (HEADERS.replace(b"Content-Length: 4", b"X-Large: " + b"x" * https.HEADER_LIMIT), "UNEXPECTED_RESPONSE"))
        for response, error in cases:
            with self.network(response) as (raw, secured, dns, dial, _, _):
                evidence = {}
                with self.assertRaisesRegex(TransferError, error):
                    self.open(evidence=evidence)
                dns.assert_called_once()
                dial.assert_called_once()
                self.assertTrue(raw.closed and secured.closed)
                self.assertEqual(evidence["requests"], 1)

    def test_interrupted_body_and_independent_stream_ceiling(self):
        with self.network(HEADERS + b"ab") as (_, secured, _, _, _, _):
            body, length = self.open()
            with BoundedResponse(body, APPROVED_URL, length, 4, lambda: None) as response:
                self.assertEqual(response.read(4), b"ab")
                with self.assertRaisesRegex(TransferError, "INTERRUPTED"):
                    response.read(4)
            self.assertTrue(secured.closed)
        with BoundedResponse(io.BytesIO(b"abcde"), APPROVED_URL, None, 4, lambda: None) as response:
            self.assertEqual(response.read(4), b"abcd")
            with self.assertRaisesRegex(TransferError, "SIZE_LIMIT"):
                response.read(4)

    def test_reference_range_must_cover_the_exact_object(self):
        partial = HEADERS.replace(b"200 OK", b"206 Partial Content").replace(
            b"\r\n\r\n", b"\r\nContent-Range: bytes 0-3/4\r\n\r\n")
        for headers in (HEADERS, partial):
            with self.network(headers + b"data") as (_, secured, _, _, _, _):
                body, length = https.open_https(APPROVED_URL, 4, authorize, lambda: None, {}, whole_range=True)
                with body:
                    self.assertEqual(length, 4)
                    self.assertEqual(body.read(4), b"data")
                self.assertIn(b"\r\nRange: bytes=0-10485759\r\n", secured.sent)
        for headers, range_requested in ((partial, False), (partial.replace(b"0-3/4", b"1-3/4"), True),
                                         (partial.replace(b"Length: 4", b"Length: 3"), True),
                                         (b"HTTP/1.1 302 Found\r\nLocation: https://other.invalid/\r\n\r\n", True)):
            with self.network(headers) as (raw, secured, _, _, _, _):
                with self.assertRaisesRegex(TransferError, "UNEXPECTED_RESPONSE"):
                    https.open_https(APPROVED_URL, 4, authorize, lambda: None, {}, whole_range=range_requested)
                self.assertTrue(raw.closed and secured.closed)

    def test_stalled_headers_and_body_poll_job_and_close(self):
        for headers_ready, outcome in ((False, "DEADLINE"), (True, "CANCELLED")):
            with self.network(HEADERS) as (raw, secured, _, _, _, _):
                if not headers_ready:
                    secured.recv_into = Mock(side_effect=ssl.SSLWantReadError())
                stalled = False

                def checkpoint():
                    if stalled:
                        raise TransferError(outcome)

                def wait_for_data(*args):
                    nonlocal stalled
                    stalled = True
                    return [], [], []

                with patch.object(https.select, "select", side_effect=wait_for_data):
                    with self.assertRaisesRegex(TransferError, outcome):
                        body, _ = self.open(checkpoint)
                        with body:
                            secured.recv_into = Mock(side_effect=ssl.SSLWantReadError())
                            body.read(4)
                self.assertTrue(raw.closed and secured.closed)

    def test_longer_body_inactivity_keeps_header_deadline_and_resets_between_reads(self):
        now = 100
        deadlines = []

        def receive(wire, call, deadline, checkpoint):
            deadlines.append(deadline)
            https.time_left(deadline, checkpoint)
            return call()

        with (patch.object(https, "monotonic", side_effect=lambda: now),
              patch.object(https, "tls_call", side_effect=receive),
              https.ResponseStream(Wire(b"abc"), lambda: None, {}, now, 30) as stream):
            now = 103
            self.assertEqual(stream.readinto(bytearray(1)), 1)
            stream.header_remaining = None
            now = 104
            self.assertEqual(stream.readinto(bytearray(1)), 1)
            now = 125
            self.assertEqual(stream.readinto(bytearray(1)), 1)

        self.assertEqual(deadlines, [105, 134, 155])


output = io.StringIO()
result = unittest.TextTestRunner(stream=output, verbosity=2).run(unittest.defaultTestLoader.loadTestsFromTestCase(HttpsChecks))
probe_report = output.getvalue() + ("HTTPS policy checks PASS" if result.wasSuccessful() else "HTTPS policy checks FAIL")
