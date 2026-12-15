"""Offline transport checks executed by the embedded CPython debug probe."""

import io
import hashlib
import json
import socket
import ssl
import subprocess
import sys
import tempfile
import unittest
from contextlib import contextmanager
from pathlib import Path
from threading import Event, Thread
from time import monotonic, sleep
from unittest.mock import Mock, patch

import downwind_https as https
import downwind_transfer as transfer
from downwind_media import authorize_reference
from downwind_transfer import BoundedResponse, TransferError, stage
from downwind_transfer_controlled import APPROVED_URL, authorize


PUBLIC = (socket.AF_INET, socket.SOCK_STREAM, socket.IPPROTO_TCP, "", ("8.8.8.8", 443))
HEADERS = b"HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: 4\r\n\r\n"
CONFIG = json.loads(probe_executable)
MEDIA_URL = "https://rr1---sn-abc.googlevideo.com/videoplayback?itag=136&id=fixture"


def media_policy(url):
    # The production policy for a listed itag, applied to the first request and to every redirect hop.
    authorize_reference(url, "136")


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
                # Every slot taken by a lookup that has not returned: the next one is refused, not queued.
                for _ in range(https.DNS_SLOTS - 1):
                    with self.assertRaisesRegex(TransferError, "DEADLINE"):
                        https.resolve("fixture.invalid", monotonic() + 0.1, lambda: None)
                with self.assertRaisesRegex(TransferError, "BUSY"):
                    https.resolve("fixture.invalid", monotonic() + 1, lambda: None)
            finally:
                release.set()
                self.assertTrue(returned.wait(1))
                for _ in range(https.DNS_SLOTS):
                    self.assertTrue(https.DNS_SLOT.acquire(timeout=1))
                for _ in range(https.DNS_SLOTS):
                    https.DNS_SLOT.release()
            dial.assert_not_called()

    def test_two_downloads_and_a_hung_lookup_each_find_a_dns_slot(self):
        # The capacity covers every download that may run at once plus one lookup that has not yet returned.
        release, hung = Event(), Event()

        def answer(host, *args, **kwargs):
            if host == "hung.invalid":
                hung.set()
                release.wait(2)
            return [PUBLIC]

        with self.network() as (_, _, dns, _, _, _):
            dns.side_effect = answer
            try:
                with self.assertRaisesRegex(TransferError, "DEADLINE"):
                    https.resolve("hung.invalid", monotonic() + 0.1, lambda: None)
                self.assertTrue(hung.is_set())
                results = []
                workers = [Thread(target=lambda: results.append(
                    https.resolve("fixture.invalid", monotonic() + 1, lambda: None))) for _ in range(2)]
                for worker in workers:
                    worker.start()
                for worker in workers:
                    worker.join(2)
                self.assertEqual(len(results), 2)
            finally:
                release.set()
                sleep(0.1)

    def test_dns_slot_is_released_after_a_failed_lookup(self):
        with self.network() as (_, _, dns, _, _, _):
            dns.side_effect = OSError("lookup failed")
            for _ in range(https.DNS_SLOTS + 1):
                with self.assertRaisesRegex(TransferError, "INTERRUPTED"):
                    https.resolve("fixture.invalid", monotonic() + 1, lambda: None)
            dns.side_effect = None
            dns.return_value = [PUBLIC]
            for _ in range(https.DNS_SLOTS + 1):
                self.assertEqual(https.resolve("fixture.invalid", monotonic() + 1, lambda: None), [PUBLIC])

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

    @contextmanager
    def ranges(self, *responses):
        raw = [Wire() for _ in responses]
        secured = [Wire(response) for response in responses]
        tls = Mock(verify_mode=ssl.CERT_REQUIRED, check_hostname=True)
        tls.wrap_socket.side_effect = secured
        now = 100

        def sleep_for(seconds):
            nonlocal now
            now += seconds

        with (patch.object(https.socket, "getaddrinfo", return_value=(PUBLIC,)),
              patch.object(https.socket, "socket", side_effect=raw),
              patch.object(https.ssl, "create_default_context", return_value=tls),
              patch.object(https, "sleep", side_effect=sleep_for),
              patch.object(https, "monotonic", side_effect=lambda: now)):
            yield secured
        self.assertTrue(all(wire.closed for wire in raw + secured if wire.sent or wire.getpeername.called))

    @staticmethod
    def partial(start, end, total, data, validator=b'ETag: "fixture"\r\n'):
        headers = (f"HTTP/1.1 206 Partial Content\r\nContent-Type: video/mp4\r\n"
                   f"Content-Length: {end - start + 1}\r\nContent-Range: bytes {start}-{end}/{total}\r\n").encode()
        return headers + validator + b"\r\n" + data

    def test_large_mp4_resume_reuses_progress_writer_and_ffprobe(self):
        boundary = https.WHOLE_RANGE_LIMIT
        output = Path(CONFIG["fixture_dir"])
        native = Path(CONFIG["native_dir"])
        fixtures = Path(sys.prefix) / "media-fixtures"
        evidence = {}
        progress = []

        def poll(downloaded, size):
            if downloaded >= 0:
                progress.append((downloaded, size))
            return 0

        def open_fixture(url, checkpoint):
            return https.RangeBody(url, total, authorize, checkpoint, evidence, "video/mp4"), total

        with tempfile.TemporaryDirectory(dir=output) as directory:
            private = Path(directory)
            for filename in ("h264.mp4", "aac.m4a"):
                subprocess.run([str(native / "libffmpeg.so"), "-nostdin", "-v", "error", "-protocol_whitelist", "file",
                                "-stream_loop", "799", "-i", str(fixtures / filename), "-c", "copy",
                                str(private / filename)],
                               stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                               check=True, timeout=15)
            expected = (private / "h264.mp4").read_bytes()
            sound = (private / "aac.m4a").read_bytes()
        split = 12345
        total = len(expected)
        self.assertTrue(boundary < total < 2 * boundary)
        self.assertTrue(0 < len(sound) < boundary)
        with self.ranges(self.partial(0, boundary - 1, total, expected[:split]),
                         self.partial(split, boundary - 1, total, expected[split:boundary]),
                         self.partial(boundary, total - 1, total, expected[boundary:])) as wires:
            target = output / "large.mp4"
            result = stage(str(native), str(target), APPROVED_URL, total, open_fixture, poll)
            self.assertEqual(hashlib.sha256(target.read_bytes()).digest(), hashlib.sha256(expected).digest())
            self.assertEqual((result["bytes"], result["codecs"]), (total, ["h264"]))
            self.assertEqual(progress[-1], (total, total))
            self.assertEqual(progress, sorted(set(progress)))
            self.assertEqual((evidence["requests"], evidence["completed_ranges"], evidence["retries"]), (3, 2, 1))
            self.assertIn(b"Range: bytes=12345-10485759\r\nIf-Range: \"fixture\"\r\n", wires[1].sent)
            self.assertIn(b"Range: bytes=10485760-20971519\r\n", wires[2].sent)

        def open_small(url, checkpoint):
            return https.RangeBody(url, len(sound), authorize, checkpoint, {}, "audio/mp4"), len(sound)

        response = self.partial(0, len(sound) - 1, len(sound), sound).replace(b"video/mp4", b"audio/mp4", 1)
        with self.ranges(response) as wires:
            target = output / "small.m4a"
            result = stage(str(native), str(target), APPROVED_URL, len(sound), open_small, lambda *_: 0)
            self.assertEqual((result["bytes"], result["codecs"]), (len(sound), ["aac"]))
            self.assertEqual(hashlib.sha256(target.read_bytes()).digest(), hashlib.sha256(sound).digest())
            self.assertIn(b"Range: bytes=0-10485759\r\n", wires[0].sent)

    def test_invalid_continuations_fail_without_accepting_bytes_or_retrying(self):
        first = self.partial(0, 3, 4, b"ab")
        valid = self.partial(2, 3, 4, b"cd")
        for second in (valid.replace(b"2-3/4", b"1-2/4"), valid.replace(b"2-3/4", b"2-3/5"),
                       valid.replace(b"Length: 2", b"Length: 1"), HEADERS + b"abcd",
                       valid.replace(b'"fixture"', b'"changed"'), valid.replace(b'ETag: "fixture"\r\n', b""),
                       valid.replace(b"Length: 2", b"Length: 2\r\nContent-Length: 2")):
            with self.ranges(first, second) as wires:
                body = https.RangeBody(APPROVED_URL, 4, authorize, lambda: None, {}, "video/mp4")
                with body:
                    self.assertEqual(body.read(4), b"ab")
                    with self.assertRaisesRegex(TransferError, "UNEXPECTED_RESPONSE|ARTIFACT_MISMATCH"):
                        body.read(4)
                    self.assertEqual(body.offset, 2)
                self.assertTrue(all(wire.closed for wire in wires))

    def test_retry_budget_cancellation_and_no_validator(self):
        incomplete = self.partial(0, 3, 4, b"")
        evidence = {}
        with self.ranges(*([incomplete] * 5)) as wires:
            with https.RangeBody(APPROVED_URL, 4, authorize, lambda: None, evidence, "video/mp4") as body:
                with self.assertRaisesRegex(TransferError, "INTERRUPTED"):
                    body.read(4)
            self.assertEqual((evidence["requests"], evidence["retries"]), (5, 4))
            self.assertTrue(all(wire.closed for wire in wires))

        def stop_on_backoff():
            if evidence["retries"]:
                raise TransferError("CANCELLED")

        evidence = {}
        with self.ranges(incomplete) as wires:
            with https.RangeBody(APPROVED_URL, 4, authorize, stop_on_backoff, evidence, "video/mp4") as body:
                with self.assertRaisesRegex(TransferError, "CANCELLED"):
                    body.read(4)
            self.assertEqual(evidence["requests"], 1)
            self.assertTrue(wires[0].closed)

        boundary = https.WHOLE_RANGE_LIMIT
        with self.ranges(self.partial(0, boundary - 1, boundary + 1, b"x", b"")):
            with https.RangeBody(APPROVED_URL, boundary + 1, authorize, lambda: None, {}, "video/mp4") as body:
                with self.assertRaisesRegex(TransferError, "ARTIFACT_MISMATCH"):
                    body.read(4)
                self.assertEqual(body.offset, 0)

    @contextmanager
    def hops(self, *responses, addresses=None):
        """One fresh DNS answer, socket and TLS session per response, as each redirect hop requires."""
        raw = [Wire() for _ in responses]
        secured = [Wire(response) for response in responses]
        tls = Mock(verify_mode=ssl.CERT_REQUIRED, check_hostname=True)
        tls.wrap_socket.side_effect = secured
        answers = [[PUBLIC] if address is None else [(*PUBLIC[:-1], (address, 443))]
                   for address in (addresses or [None] * len(responses))]
        with (patch.object(https.socket, "getaddrinfo", side_effect=answers) as dns,
              patch.object(https.socket, "socket", side_effect=raw) as dial,
              patch.object(https.ssl, "create_default_context", return_value=tls)):
            yield secured, dns, dial, tls
        self.assertTrue(all(wire.closed for wire in raw + secured if wire.sent or wire.getpeername.called))

    @staticmethod
    def redirect(location, status=b"302 Found"):
        return b"HTTP/1.1 " + status + b"\r\nLocation: " + location + b"\r\nContent-Length: 0\r\n\r\n"

    def test_media_redirects_follow_validated_hops_with_the_same_range(self):
        hop = MEDIA_URL.replace("rr1---sn-abc", "rr2---sn-def").encode()
        final = self.partial(0, 3, 4, b"data")
        for status in (b"301 Moved Permanently", b"302 Found", b"303 See Other", b"307 Temporary Redirect",
                       b"308 Permanent Redirect"):
            evidence = {}
            with self.subTest(status=status), self.hops(self.redirect(hop, status), final) as (wires, dns, _, tls):
                with https.RangeBody(MEDIA_URL, 4, media_policy, lambda: None, evidence, "video/mp4") as body:
                    self.assertEqual(body.read(4), b"data")
                self.assertEqual((evidence["requests"], evidence["redirects"], evidence["retries"]), (2, 1, 0))
                self.assertEqual(dns.call_count, 2)
                self.assertEqual([call.kwargs["server_hostname"] for call in tls.wrap_socket.call_args_list],
                                 ["rr1---sn-abc.googlevideo.com", "rr2---sn-def.googlevideo.com"])
                self.assertTrue(wires[1].sent.startswith(b"GET /videoplayback?itag=136&id=fixture HTTP/1.1\r\n"
                                                         b"Host: rr2---sn-def.googlevideo.com\r\n"))
                self.assertIn(b"\r\nRange: bytes=0-10485759\r\n", wires[0].sent)
                self.assertIn(b"\r\nRange: bytes=0-10485759\r\n", wires[1].sent)

        chain = [self.redirect(hop)] * https.MAX_MEDIA_REDIRECTS
        evidence = {}
        with self.hops(*chain, final):
            with https.RangeBody(MEDIA_URL, 4, media_policy, lambda: None, evidence, "video/mp4") as body:
                self.assertEqual(body.read(4), b"data")
            self.assertEqual((evidence["requests"], evidence["redirects"]), (4, 3))

        # A fourth redirect is not followed, and an exhausted chain is not retried.
        evidence = {}
        with self.hops(*chain, self.redirect(hop)) as (_, dns, _, _):
            with https.RangeBody(MEDIA_URL, 4, media_policy, lambda: None, evidence, "video/mp4") as body:
                with self.assertRaisesRegex(TransferError, "UNEXPECTED_RESPONSE"):
                    body.read(4)
                self.assertEqual(body.offset, 0)
            self.assertEqual((evidence["requests"], evidence["redirects"], dns.call_count), (4, 3, 4))

        with self.assertRaisesRegex(TransferError, "POLICY_DENIED"):
            https.open_https(MEDIA_URL, 4, media_policy, lambda: None, {}, allow_query=True, max_redirects=4)

    def test_unsafe_redirect_destinations_are_denied_before_dns(self):
        host = b"https://rr2---sn-def.googlevideo.com"
        for location, error in ((b"http://rr2---sn-def.googlevideo.com/videoplayback?itag=136", "POLICY_DENIED"),
                                (b"https://example.com/videoplayback?itag=136", "POLICY_DENIED"),
                                (b"https://googlevideo.com.example.com/videoplayback?itag=136", "POLICY_DENIED"),
                                (b"https://a.b.googlevideo.com/videoplayback?itag=136", "POLICY_DENIED"),
                                (host + b"/other?itag=136", "POLICY_DENIED"),
                                (host + b"/videoplayback?itag=137", "POLICY_DENIED"),
                                (host + b"/videoplayback?id=fixture", "POLICY_DENIED"),
                                (host + b"/videoplayback?itag=136&itag=136", "POLICY_DENIED"),
                                (host + b"/videoplayback?itag=136&range=0-1", "POLICY_DENIED"),
                                (host + b"/videoplayback?itag=136&s=x", "POLICY_DENIED"),
                                (host + b"/videoplayback?itag=136#x", "POLICY_DENIED"),
                                (host + b":444/videoplayback?itag=136", "POLICY_DENIED"),
                                (b"https://user@rr2---sn-def.googlevideo.com/videoplayback?itag=136", "POLICY_DENIED"),
                                (b"https://RR2---sn-def.googlevideo.com/videoplayback?itag=136", "POLICY_DENIED"),
                                (b"/videoplayback?itag=136", "POLICY_DENIED"),
                                (b"//rr2---sn-def.googlevideo.com/videoplayback?itag=136", "POLICY_DENIED"),
                                (host + b"/videoplayback?itag=136\xe2\x80\xa6", "POLICY_DENIED"),
                                (b"", "POLICY_DENIED")):
            evidence = {}
            with self.subTest(location=location), self.hops(self.redirect(location)) as (_, dns, dial, _):
                with https.RangeBody(MEDIA_URL, 4, media_policy, lambda: None, evidence, "video/mp4") as body:
                    with self.assertRaisesRegex(TransferError, error):
                        body.read(4)
                self.assertEqual((dns.call_count, dial.call_count, evidence["requests"]), (1, 1, 1))
                self.assertEqual(evidence["retries"], 0)

        missing = b"HTTP/1.1 302 Found\r\nContent-Length: 0\r\n\r\n"
        doubled = self.redirect(MEDIA_URL.encode()).replace(b"\r\n\r\n", b"\r\nLocation: " + MEDIA_URL.encode() + b"\r\n\r\n")
        for response in (missing, doubled):
            with self.hops(response) as (_, dns, _, _):
                with https.RangeBody(MEDIA_URL, 4, media_policy, lambda: None, {}, "video/mp4") as body:
                    with self.assertRaisesRegex(TransferError, "UNEXPECTED_RESPONSE"):
                        body.read(4)
                self.assertEqual(dns.call_count, 1)

        # A permitted name must still resolve to a public address before the next hop dials.
        hop = MEDIA_URL.replace("rr1---sn-abc", "rr2---sn-def").encode()
        for private in ("127.0.0.1", "10.0.0.1", "192.168.1.1"):
            with self.hops(self.redirect(hop), b"", addresses=[None, private]) as (_, dns, dial, _):
                with https.RangeBody(MEDIA_URL, 4, media_policy, lambda: None, {}, "video/mp4") as body:
                    with self.assertRaisesRegex(TransferError, "POLICY_DENIED"):
                        body.read(4)
                self.assertEqual((dns.call_count, dial.call_count), (2, 1))

    def test_redirect_hops_honor_cancellation_and_tls(self):
        hop = MEDIA_URL.replace("rr1---sn-abc", "rr2---sn-def").encode()
        evidence = {}

        def cancel_after_redirect():
            if evidence.get("redirects"):
                raise TransferError("CANCELLED")

        with self.hops(self.redirect(hop), self.partial(0, 3, 4, b"data")) as (_, dns, dial, _):
            with https.RangeBody(MEDIA_URL, 4, media_policy, cancel_after_redirect, evidence, "video/mp4") as body:
                with self.assertRaisesRegex(TransferError, "CANCELLED"):
                    body.read(4)
            self.assertEqual((dns.call_count, dial.call_count, evidence["requests"]), (1, 1, 1))

        with self.hops(self.redirect(hop), self.partial(0, 3, 4, b"data")) as (wires, _, _, _):
            wires[1].do_handshake.side_effect = ssl.SSLCertVerificationError("fixture")
            evidence = {}
            with https.RangeBody(MEDIA_URL, 4, media_policy, lambda: None, evidence, "video/mp4") as body:
                with self.assertRaisesRegex(TransferError, "TLS"):
                    body.read(4)
            self.assertEqual((evidence["requests"], evidence["redirects"]), (1, 1))
            self.assertEqual(wires[1].sent, b"")

    def test_small_response_and_strong_last_modified_resume(self):
        for response in (HEADERS + b"data", self.partial(0, 3, 4, b"data", b"")):
            with self.ranges(response) as wires:
                with https.RangeBody(APPROVED_URL, 4, authorize, lambda: None, {}, "video/mp4") as body:
                    self.assertEqual(body.read(4), b"data")
                    self.assertEqual(body.read(4), b"")
                self.assertIn(b"Range: bytes=0-10485759\r\n", wires[0].sent)

        modified = b"Last-Modified: Thu, 01 Jan 2026 00:00:00 GMT\r\n"
        validator = modified + b"Date: Thu, 01 Jan 2026 00:01:00 GMT\r\n"
        first = self.partial(0, 3, 4, b"ab", validator)
        second = self.partial(2, 3, 4, b"cd", validator)
        with self.ranges(first, second) as wires:
            with https.RangeBody(APPROVED_URL, 4, authorize, lambda: None, {}, "video/mp4") as body:
                self.assertEqual(body.read(4) + body.read(4), b"abcd")
            self.assertIn(b"If-Range: Thu, 01 Jan 2026 00:00:00 GMT\r\n", wires[1].sent)


    def test_continuation_from_a_retained_offset_sends_the_stored_validator(self):
        stored = ("ETag", '"fixture"')
        with self.ranges(self.partial(2, 3, 4, b"cd")) as wires:
            with https.RangeBody(APPROVED_URL, 4, authorize, lambda: None, {}, "video/mp4",
                                 offset=2, validator=stored) as body:
                self.assertEqual(body.read(4), b"cd")
            self.assertIn(b'Range: bytes=2-10485759\r\nIf-Range: "fixture"\r\n', wires[0].sent)
        # A full response to If-Range, or a different validator, means the representation changed.
        for response in (HEADERS + b"data", self.partial(2, 3, 4, b"cd", b'ETag: "changed"\r\n')):
            with self.ranges(response):
                with https.RangeBody(APPROVED_URL, 4, authorize, lambda: None, {}, "video/mp4",
                                     offset=2, validator=stored) as body:
                    with self.assertRaisesRegex(TransferError, "ARTIFACT_MISMATCH"):
                        body.read(4)
        for offset, validator in ((2, None), (4, stored), (-1, stored)):
            with self.assertRaisesRegex(TransferError, "ARTIFACT_MISMATCH"):
                https.RangeBody(APPROVED_URL, 4, authorize, lambda: None, {}, "video/mp4", offset=offset,
                                validator=validator)


class Representation(io.RawIOBase):
    """An in-memory range source with If-Range behavior and an optional interruption point."""

    def __init__(self, data, offset, validator, current, log, fail_at=None):
        self.data, self.position, self.expected, self.current = data, offset, validator, current
        self.validator = current
        self.log, self.fail_at, self.opened = log, fail_at, False
        log.append(offset)

    def readable(self):
        return True

    def read(self, amount=-1):
        if not self.opened:
            self.opened = True
            if self.expected is not None and self.expected != self.current:
                raise TransferError("ARTIFACT_MISMATCH")
        if self.fail_at is not None and self.position >= self.fail_at:
            raise TransferError("INTERRUPTED")
        end = len(self.data) if amount < 0 else self.position + amount
        if self.fail_at is not None:
            end = min(end, self.fail_at)
        data = self.data[self.position:end]
        self.position += len(data)
        return data


class ResumableChecks(unittest.TestCase):
    DATA = bytes(range(256)) * 20  # 5,120 bytes
    VALIDATOR = ("ETag", '"one"')

    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(dir=CONFIG["fixture_dir"])
        self.target = str(Path(self.directory.name) / "media.mp4")
        patches = (patch.object(transfer, "SYNC_BYTES", 1000), patch.object(transfer, "OVERLAP_BYTES", 100),
                   patch.object(transfer, "WRITE_CHUNK", 300),
                   patch.object(transfer, "inspect_media", side_effect=lambda _, path, __: {"bytes": path.stat().st_size}))
        for item in patches:
            item.start()
            self.addCleanup(item.stop)
        self.addCleanup(self.directory.cleanup)

    def stage(self, data=DATA, current=VALIDATOR, fail_at=None, boot=7, key="136", poll=lambda *_: 0):
        log, evidence = [], {}
        opener = lambda offset, validator, _: Representation(data, offset, validator, current, log, fail_at)
        result = transfer.stage_resumable("/unused", self.target, len(data), key, opener, poll, boot=boot,
                                          evidence=evidence)
        return result, log, evidence

    def interrupted(self, fail_at=2500):
        with self.assertRaisesRegex(TransferError, "INTERRUPTED"):
            self.stage(fail_at=fail_at)
        self.assertEqual(Path(self.target + ".part").stat().st_size, fail_at)
        state = json.loads(Path(self.target + ".state").read_text())
        # Checkpoints fall on the first write past each 1,000-byte boundary.
        self.assertEqual((state["checkpoint"], state["validator"], state["sha256"]), (2100, list(self.VALIDATOR), None))

    def finished(self, result, data=DATA):
        self.assertEqual(Path(self.target).read_bytes(), data)
        self.assertEqual(result["sha256"], hashlib.sha256(data).hexdigest())
        self.assertFalse(Path(self.target + ".part").exists())

    def test_same_boot_continues_after_the_last_written_byte(self):
        self.interrupted()
        result, log, evidence = self.stage()
        self.finished(result)
        self.assertEqual(log, [2400])  # Only the 100-byte overlap is fetched again.
        self.assertEqual((evidence["resume"], evidence["resumed_from"]), ("continued", 2500))

    def test_other_or_unknown_boot_continues_from_the_durable_checkpoint(self):
        for boot in (8, None):
            self.interrupted()
            result, log, evidence = self.stage(boot=boot)
            self.finished(result)
            self.assertEqual((log, evidence["resumed_from"]), ([2000], 2100))
            Path(self.target).unlink()
            Path(self.target + ".state").unlink()

    def test_changed_validator_or_overlap_restarts_the_stream(self):
        self.interrupted()
        changed = bytes(reversed(self.DATA))
        result, log, evidence = self.stage(data=changed, current=("ETag", '"two"'))
        self.finished(result, changed)
        self.assertEqual((log, evidence["resume"]), ([2400, 0], "restarted"))
        Path(self.target).unlink()
        Path(self.target + ".state").unlink()
        self.interrupted()
        with open(self.target + ".part", "r+b") as part:
            part.seek(2450)
            part.write(b"\xff")
        result, log, evidence = self.stage()
        self.finished(result)
        self.assertEqual((log, evidence["resume"]), ([2400, 0], "restarted"))

    def test_other_stream_or_size_and_malformed_state_are_not_reused(self):
        for change in ({"key": "137"}, {"total": 9}, {"checkpoint": True}, {"extra": 1}, {"validator": ["Weak", "x"]}):
            self.interrupted()
            path = Path(self.target + ".state")
            state = json.loads(path.read_text())
            state.update(change)
            path.write_text(json.dumps(state))
            result, log, _ = self.stage(boot=9)
            self.finished(result)
            self.assertEqual(log, [0])
            Path(self.target).unlink()

    def test_completed_stream_is_reused_only_with_matching_bytes(self):
        result, log, _ = self.stage()
        self.finished(result)
        again, log, evidence = self.stage()
        self.assertEqual((log, evidence["resume"], again["sha256"]), ([], "complete", result["sha256"]))
        with open(self.target, "r+b") as media:
            media.write(b"\xff")  # The first fixture byte is 0x00.
        again, log, evidence = self.stage()
        self.finished(again)
        self.assertEqual((log, evidence["resume"]), ([0], "none"))

    def test_cancellation_keeps_retained_bytes_and_identity(self):
        def poll(downloaded, _):
            return 1 if downloaded >= 1500 else 0

        with self.assertRaisesRegex(TransferError, "CANCELLED"):
            self.stage(poll=poll)
        self.assertGreaterEqual(Path(self.target + ".part").stat().st_size, 1500)
        self.assertEqual(json.loads(Path(self.target + ".state").read_text())["checkpoint"], 1200)
        result, log, _ = self.stage()
        self.finished(result)
        self.assertEqual(len(log), 1)
        self.assertGreater(log[0], 0)


output = io.StringIO()
suite = unittest.TestSuite(unittest.defaultTestLoader.loadTestsFromTestCase(case) for case in (HttpsChecks, ResumableChecks))
result = unittest.TextTestRunner(stream=output, verbosity=2).run(suite)
probe_report = output.getvalue() + ("HTTPS policy checks PASS" if result.wasSuccessful() else "HTTPS policy checks FAIL")
