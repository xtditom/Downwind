"""One direct HTTPS GET for the progressive transfer engine."""

import errno
import http.client
import io
import re
import select
import socket
import ssl
from contextlib import ExitStack
from ipaddress import ip_address, ip_network
from threading import Event, Lock, Thread
from time import monotonic
from urllib.parse import urlsplit

import certifi

from downwind_transfer import TransferError


DNS_SLOT = Lock()
GLOBAL_V6 = ip_network("2000::/3")
HEADER_LIMIT = 32768
WHOLE_RANGE_LIMIT = 10 * 1024 * 1024


def parse_destination(url, *, allow_query=False):
    if not isinstance(url, str) or not 0 < len(url) <= 2048 or any(
        not 33 <= ord(char) <= 126 or char in "\\#" or char == "?" and not allow_query for char in url
    ):
        raise TransferError("POLICY_DENIED")
    try:
        parts = urlsplit(url)
        host = parts.hostname
        if (parts.scheme != "https" or not host or parts.netloc not in (host, host + ":443")
                or not "." in host or not re.fullmatch(r"[a-z0-9.-]{1,253}", host)
                or not parts.path.startswith("/")):
            raise TransferError("POLICY_DENIED")
    except ValueError:
        raise TransferError("POLICY_DENIED") from None
    return host, parts.path + ("?" + parts.query if parts.query else "")


def public_targets(records):
    if not records:
        raise TransferError("INTERRUPTED")
    for family, kind, protocol, _, address in records:
        try:
            ip = ip_address(address[0])
            if (kind == socket.SOCK_STREAM and protocol == socket.IPPROTO_TCP and address[1] == 443
                    and ip.is_global and not ip.is_multicast
                    and (family == socket.AF_INET and ip.version == 4 and len(address) == 2
                         or family == socket.AF_INET6 and ip.version == 6 and len(address) == 4
                         and ip in GLOBAL_V6 and not (ip.sixtofour or ip.teredo or ip.scope_id)
                         and address[2:] == (0, 0))):
                continue
        except (ValueError, IndexError):
            pass
        raise TransferError("POLICY_DENIED")
    return records


def time_left(deadline, checkpoint):
    checkpoint()
    remaining = deadline - monotonic()
    if remaining <= 0:
        raise TransferError("DEADLINE")
    return remaining


def resolve(host, deadline, checkpoint):
    # libc DNS is blocking. Only the lookup runs on this thread, never socket or JNI work.
    time_left(deadline, checkpoint)
    if not DNS_SLOT.acquire(blocking=False):
        raise TransferError("BUSY")
    done = Event()
    records = []

    def lookup():
        try:
            records.extend(socket.getaddrinfo(host, 443, type=socket.SOCK_STREAM, proto=socket.IPPROTO_TCP))
        except OSError:
            pass
        finally:
            DNS_SLOT.release()
            done.set()

    try:
        Thread(target=lookup, name="downwind-media-dns", daemon=True).start()
    except Exception:
        DNS_SLOT.release()
        raise
    while not done.wait(min(0.05, time_left(deadline, checkpoint))):
        pass
    time_left(deadline, checkpoint)
    return public_targets(records)


def wait_socket(wire, write, deadline, checkpoint):
    while True:
        readers, writers, errors = select.select(
            [] if write else [wire], [wire] if write else [], [wire],
            min(0.05, time_left(deadline, checkpoint)),
        )
        if readers or writers or errors:
            return


def verify_peer(wire, address):
    peer = wire.getpeername()
    if ip_address(peer[0]) != ip_address(address[0]) or peer[1:] != address[1:]:
        raise TransferError("POLICY_DENIED")


def connect(records, deadline, checkpoint):
    # The system orders the validated addresses. There is no connection or request retry.
    family, kind, protocol, _, address = records[0]
    wire = socket.socket(family, kind, protocol)
    try:
        wire.setblocking(False)
        time_left(deadline, checkpoint)
        status = wire.connect_ex(address)
        if status in (errno.EINPROGRESS, errno.EWOULDBLOCK, errno.EALREADY, errno.EINTR):
            wait_socket(wire, True, deadline, checkpoint)
            status = wire.getsockopt(socket.SOL_SOCKET, socket.SO_ERROR)
        if status:
            raise TransferError("INTERRUPTED")
        verify_peer(wire, address)
        return wire, address
    except BaseException:
        wire.close()
        raise


def tls_call(wire, call, deadline, checkpoint):
    while True:
        time_left(deadline, checkpoint)
        try:
            return call()
        except ssl.SSLWantReadError:
            wait_socket(wire, False, deadline, checkpoint)
        except ssl.SSLWantWriteError:
            wait_socket(wire, True, deadline, checkpoint)


class ResponseStream(io.RawIOBase):
    def __init__(self, wire, checkpoint, evidence, request_started, body_idle_seconds):
        self.wire = wire
        self.checkpoint = checkpoint
        self.evidence = evidence
        self.request_started = request_started
        self.body_idle_seconds = body_idle_seconds
        self.header_remaining = HEADER_LIMIT
        self.header_deadline = monotonic() + 5

    def readable(self):
        return True

    def makefile(self, mode):
        return io.BufferedReader(self, buffer_size=4096)

    def readinto(self, buffer):
        deadline = monotonic() + self.body_idle_seconds
        if self.header_remaining is not None:
            if self.header_remaining <= 0:
                raise TransferError("UNEXPECTED_RESPONSE")
            buffer = memoryview(buffer)[:self.header_remaining]
            deadline = self.header_deadline
        size = tls_call(self.wire, lambda: self.wire.recv_into(buffer), deadline, self.checkpoint)
        if size and "ttfb_ms" not in self.evidence:
            self.evidence["ttfb_ms"] = round((monotonic() - self.request_started) * 1000)
        if self.header_remaining is not None:
            self.header_remaining -= size
        return size


def validate_headers(response, limit, content_type="video/mp4", *, whole_range=False):
    ranges = response.headers.get_all("Content-Range", [])
    if (response.headers.get_all("Transfer-Encoding") or response.headers.defects
            or not (response.status == 200 and not ranges
                    or whole_range and response.status == 206 and ranges == [f"bytes 0-{limit - 1}/{limit}"])):
        raise TransferError("UNEXPECTED_RESPONSE")
    content = response.headers.get_all("Content-Type", [])
    encoding = response.headers.get_all("Content-Encoding", ["identity"])
    lengths = response.headers.get_all("Content-Length", [])
    if (len(content) != 1 or content[0].strip().lower() != content_type
            or [value.strip().lower() for value in encoding] != ["identity"]
            or len(lengths) != 1 or not re.fullmatch(r"[0-9]{1,10}", lengths[0].strip())):
        raise TransferError("UNEXPECTED_RESPONSE")
    length = int(lengths[0])
    if length > limit:
        raise TransferError("SIZE_LIMIT")
    if length <= 0 or response.status == 206 and length != limit:
        raise TransferError("UNEXPECTED_RESPONSE")
    return length


class HttpsBody(io.RawIOBase):
    def __init__(self, response, cleanup):
        self.response = response
        self.cleanup = cleanup

    def read(self, amount):
        return self.response.read1(amount)

    def close(self):
        try:
            self.cleanup.close()
        finally:
            super().close()


def open_https(url, limit, authorize, checkpoint, evidence, *, allow_query=False, content_type="video/mp4",
               body_idle_seconds=5, whole_range=False):
    host, path = parse_destination(url, allow_query=allow_query)
    authorize(url)  # A caller-owned, fail-closed policy must approve before DNS.
    if whole_range and not 0 < limit <= WHOLE_RANGE_LIMIT:
        raise TransferError("POLICY_DENIED")
    tls = ssl.create_default_context(cafile=certifi.where())
    if tls.verify_mode != ssl.CERT_REQUIRED or not tls.check_hostname:
        raise TransferError("TLS")
    tls.set_alpn_protocols(["http/1.1"])
    started = monotonic()
    with ExitStack() as cleanup:
        try:
            evidence["phase"] = "dns"
            records = resolve(host, started + 4, checkpoint)
            evidence.update(dns_ms=round((monotonic() - started) * 1000), public_dns=True)
            started = monotonic()
            evidence["phase"] = "tcp"
            wire, address = connect(records, started + 5, checkpoint)
            evidence.update(connect_ms=round((monotonic() - started) * 1000), peer_verified=True,
                            address_family=4 if wire.family == socket.AF_INET else 6)
            cleanup.callback(evidence.update, socket_closed=True)
            cleanup.enter_context(wire)
            started = monotonic()
            evidence["phase"] = "tls"
            secured = cleanup.enter_context(tls.wrap_socket(wire, server_hostname=host, do_handshake_on_connect=False))
            tls_call(secured, secured.do_handshake, started + 5, checkpoint)
            verify_peer(secured, address)
            evidence.update(tls_ms=round((monotonic() - started) * 1000), tls=secured.version(),
                            hostname_verified=True, alpn=secured.selected_alpn_protocol())

            if whole_range:
                # Match the first upstream YouTube HttpFD request when one chunk can hold the entire object.
                range_header = f"Range: bytes=0-{WHOLE_RANGE_LIMIT - 1}\r\n"
            else:
                range_header = ""
            pending = memoryview(f"GET {path} HTTP/1.1\r\nHost: {host}\r\nAccept-Encoding: identity\r\n{range_header}Connection: close\r\n\r\n".encode("ascii"))
            started = monotonic()
            evidence["phase"] = "request"
            time_left(started + 5, checkpoint)
            evidence["requests"] = 1
            while pending:
                written = tls_call(secured, lambda: secured.send(pending), started + 5, checkpoint)
                if written <= 0:
                    raise TransferError("INTERRUPTED")
                pending = pending[written:]

            evidence["phase"] = "headers"
            stream = ResponseStream(secured, checkpoint, evidence, started, body_idle_seconds)
            response = http.client.HTTPResponse(stream, method="GET")
            cleanup.callback(response.close)
            response.begin()
            evidence.update(http_status=response.status, headers_ms=round((monotonic() - started) * 1000))
            length = validate_headers(response, limit, content_type, whole_range=whole_range)
            evidence.update(content_type=content_type, content_length=length)
            evidence["phase"] = "body"
            stream.header_remaining = None
            return HttpsBody(response, cleanup.pop_all()), length
        except ssl.SSLError:
            raise TransferError("TLS") from None
        except http.client.RemoteDisconnected:
            raise TransferError("INTERRUPTED") from None
        except http.client.HTTPException:
            raise TransferError("UNEXPECTED_RESPONSE") from None
        except OSError:
            raise TransferError("INTERRUPTED") from None
