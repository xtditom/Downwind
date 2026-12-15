"""Direct HTTPS requests and bounded range streaming for the transfer engine."""

import errno
import http.client
import io
import re
import select
import socket
import ssl
from contextlib import ExitStack
from email.utils import format_datetime, parsedate_to_datetime
from ipaddress import ip_address, ip_network
from threading import BoundedSemaphore, Event, Thread
from time import monotonic, sleep
from urllib.parse import urlsplit

import certifi

from downwind_transfer import TransferError


# One lookup slot for each download that may run at once, plus one: a lookup still hanging past its allowance keeps
# its slot until getaddrinfo returns, and the next lookup of either job must not fail with BUSY because of it.
# Must equal MAX_CONCURRENT_JOBS + 1 in DownloadManager.kt (a JVM test compares them). Video lookups never use these.
DNS_SLOTS = 3
DNS_SLOT = BoundedSemaphore(DNS_SLOTS)
GLOBAL_V6 = ip_network("2000::/3")
HEADER_LIMIT = 32768
WHOLE_RANGE_LIMIT = 10 * 1024 * 1024
RANGE_STREAM_LIMIT = 4 * 1024 * 1024 * 1024
RANGE_RETRY_DELAYS = (0.25, 0.5, 1.0, 2.0)
REDIRECT_STATUSES = (301, 302, 303, 307, 308)
MAX_MEDIA_REDIRECTS = 3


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


def validate_headers(response, limit, content_type="video/mp4", *, whole_range=False, byte_range=None):
    ranges = response.headers.get_all("Content-Range", [])
    if byte_range is None:
        partial = whole_range and ranges == [f"bytes 0-{limit - 1}/{limit}"]
        allow_full = True
        expected = limit if response.status == 206 else None
    else:
        start, end = byte_range
        last = min(end, limit - 1)
        partial = ranges == [f"bytes {start}-{last}/{limit}"]
        allow_full = start == 0 and limit <= last + 1
        expected = last - start + 1
    if (response.headers.get_all("Transfer-Encoding") or response.headers.defects
            or not (response.status == 200 and not ranges and allow_full or response.status == 206 and partial)):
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
    if length <= 0 or expected is not None and length != expected:
        raise TransferError("UNEXPECTED_RESPONSE")
    return length


def representation_validator(headers, required_kind=None):
    if required_kind in (None, "ETag"):
        tags = headers.get_all("ETag", [])
        if len(tags) == 1 and re.fullmatch(r'"[\x21\x23-\x7e]{0,254}"', tags[0]):
            return "ETag", tags[0]
        if tags or required_kind == "ETag":
            return None
    modified = headers.get_all("Last-Modified", [])
    dates = headers.get_all("Date", [])
    if len(modified) == len(dates) == 1:
        try:
            stamp = parsedate_to_datetime(modified[0])
            now = parsedate_to_datetime(dates[0])
            # Use a conservative margin for origin clock skew and second-level precision.
            if (format_datetime(stamp, usegmt=True) == modified[0]
                    and format_datetime(now, usegmt=True) == dates[0]
                    and (now - stamp).total_seconds() >= 60):
                return "Last-Modified", modified[0]
        except (TypeError, ValueError, OverflowError):
            pass
    return None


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


def redirect_location(response):
    locations = response.headers.get_all("Location", [])
    if len(locations) != 1 or response.headers.defects:
        raise TransferError("UNEXPECTED_RESPONSE")
    location = locations[0].strip()
    # Absolute HTTPS only. The next hop applies the full destination policy before any DNS lookup.
    if not location.startswith("https://"):
        raise TransferError("POLICY_DENIED")
    return location


def open_https(url, limit, authorize, checkpoint, evidence, *, max_redirects=0, **options):
    """Open one validated response, following at most max_redirects GET redirects.

    Every hop repeats URL validation, the caller's authorization, public DNS, peer, TLS and
    deadline checks. The same method and request headers, including Range and If-Range, are sent.
    """
    if not 0 <= max_redirects <= MAX_MEDIA_REDIRECTS:
        raise TransferError("POLICY_DENIED")
    for hop in range(max_redirects + 1):
        body, length, location = open_once(url, limit, authorize, checkpoint, evidence,
                                           follow=hop < max_redirects, **options)
        if location is None:
            return body, length
        evidence["redirects"] = evidence.get("redirects", 0) + 1
        url = location
    raise TransferError("UNEXPECTED_RESPONSE")


def open_once(url, limit, authorize, checkpoint, evidence, *, follow=False, allow_query=False,
              content_type="video/mp4", body_idle_seconds=5, whole_range=False, byte_range=None, validator=None):
    host, path = parse_destination(url, allow_query=allow_query)
    authorize(url)  # A caller-owned, fail-closed policy must approve before DNS.
    if whole_range and not 0 < limit <= WHOLE_RANGE_LIMIT:
        raise TransferError("POLICY_DENIED")
    if byte_range is not None:
        start, end = byte_range
        if whole_range or not 0 <= start < limit <= RANGE_STREAM_LIMIT or not 0 <= end - start < WHOLE_RANGE_LIMIT:
            raise TransferError("POLICY_DENIED")
    tls = ssl.create_default_context(cafile=certifi.where())
    if tls.verify_mode != ssl.CERT_REQUIRED or not tls.check_hostname:
        raise TransferError("TLS")
    tls.set_alpn_protocols(["http/1.1"])
    started = monotonic()
    with ExitStack() as cleanup:
        try:
            evidence.pop("ttfb_ms", None)
            evidence["phase"] = "dns"
            records = resolve(host, started + 4, checkpoint)
            evidence.update(dns_ms=round((monotonic() - started) * 1000), public_dns=True)
            started = monotonic()
            evidence["phase"] = "tcp"
            wire, address = connect(records, started + 5, checkpoint)
            evidence.update(connect_ms=round((monotonic() - started) * 1000), peer_verified=True,
                            address_family=4 if wire.family == socket.AF_INET else 6)
            cleanup.callback(evidence.update, socket_closed=True)
            evidence["socket_closed"] = False
            cleanup.enter_context(wire)
            started = monotonic()
            evidence["phase"] = "tls"
            secured = cleanup.enter_context(tls.wrap_socket(wire, server_hostname=host, do_handshake_on_connect=False))
            tls_call(secured, secured.do_handshake, started + 5, checkpoint)
            verify_peer(secured, address)
            evidence.update(tls_ms=round((monotonic() - started) * 1000), tls=secured.version(),
                            hostname_verified=True, alpn=secured.selected_alpn_protocol())

            if byte_range is not None:
                range_header = f"Range: bytes={start}-{end}\r\n"
                if validator is not None:
                    range_header += f"If-Range: {validator[1]}\r\n"
            elif whole_range:
                # Match the first upstream YouTube HttpFD request when one chunk can hold the entire object.
                range_header = f"Range: bytes=0-{WHOLE_RANGE_LIMIT - 1}\r\n"
            else:
                range_header = ""
            pending = memoryview(f"GET {path} HTTP/1.1\r\nHost: {host}\r\nAccept-Encoding: identity\r\n{range_header}Connection: close\r\n\r\n".encode("ascii"))
            started = monotonic()
            evidence["phase"] = "request"
            time_left(started + 5, checkpoint)
            evidence["requests"] = evidence.get("requests", 0) + 1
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
            if follow and response.status in REDIRECT_STATUSES:
                return None, None, redirect_location(response)  # Closes this connection unread.
            if validator is not None and response.status == 200:
                # RFC 9110 If-Range: a full response means the stored representation no longer matches.
                raise TransferError("ARTIFACT_MISMATCH")
            if (byte_range is not None and response.status in (408, 500, 502, 503, 504)
                    and not response.headers.get_all("Retry-After")):
                raise TransferError("INTERRUPTED")
            length = validate_headers(response, limit, content_type, whole_range=whole_range, byte_range=byte_range)
            if validator is not None and representation_validator(response.headers, validator[0]) != validator:
                raise TransferError("ARTIFACT_MISMATCH")
            evidence.update(content_type=content_type, content_length=length)
            evidence["phase"] = "body"
            stream.header_remaining = None
            return HttpsBody(response, cleanup.pop_all()), length, None
        except ssl.SSLError:
            raise TransferError("TLS") from None
        except http.client.RemoteDisconnected:
            raise TransferError("INTERRUPTED") from None
        except http.client.HTTPException:
            raise TransferError("UNEXPECTED_RESPONSE") from None
        except OSError:
            raise TransferError("INTERRUPTED") from None


class RangeBody(io.RawIOBase):
    """Expose one contiguous, validated stream to the existing private-file writer."""

    def __init__(self, url, total, authorize, checkpoint, evidence, content_type, *, offset=0, validator=None):
        """A non-zero offset continues a retained representation and requires its stored validator."""
        if not 0 < total <= RANGE_STREAM_LIMIT:
            raise TransferError("SIZE_LIMIT")
        if not 0 <= offset < total or offset and validator is None:
            raise TransferError("ARTIFACT_MISMATCH")
        self.url = url
        self.total = total
        self.authorize = authorize
        self.checkpoint = checkpoint
        self.evidence = evidence
        self.content_type = content_type
        self.offset = offset
        self.remaining = 0
        self.validator = validator
        self.body = None
        self.retries = 0
        evidence.update(completed_ranges=0, retries=0)

    def open_range(self):
        end = (self.offset // WHOLE_RANGE_LIMIT + 1) * WHOLE_RANGE_LIMIT - 1
        self.body, self.remaining = open_https(
            self.url, self.total, self.authorize, self.checkpoint, self.evidence,
            allow_query=True, content_type=self.content_type, body_idle_seconds=20,
            byte_range=(self.offset, end), validator=self.validator, max_redirects=MAX_MEDIA_REDIRECTS,
        )
        if self.offset == 0:
            self.validator = representation_validator(self.body.response.headers)
            if self.validator is None and self.remaining < self.total:
                raise TransferError("ARTIFACT_MISMATCH")
            self.evidence["validator"] = self.validator[0] if self.validator else "none"

    def read(self, amount):
        if self.closed:
            raise ValueError("Read from a closed range stream")
        if amount == 0 or self.offset == self.total:
            return b""
        while True:
            self.checkpoint()
            try:
                if self.body is None:
                    self.open_range()
                data = self.body.read(min(amount, self.remaining) if amount >= 0 else self.remaining)
                if not data:
                    raise TransferError("INTERRUPTED")
                if len(data) > self.remaining:
                    raise TransferError("UNEXPECTED_RESPONSE")
                remaining = self.remaining - len(data)
                if not remaining:
                    self.close_range()
                    self.evidence["completed_ranges"] += 1
                self.offset += len(data)
                self.remaining = remaining
                return data
            except (http.client.IncompleteRead, OSError, TransferError) as error:
                self.close_range()
                if isinstance(error, ssl.SSLError) and not isinstance(error, ssl.SSLEOFError):
                    raise TransferError("TLS") from None
                reason = error.args[0] if isinstance(error, TransferError) else "INTERRUPTED"
                if reason not in ("INTERRUPTED", "DEADLINE", "BUSY"):
                    raise
                # The operation checkpoint distinguishes phase timeouts from an expired job.
                self.checkpoint()
                if self.retries == len(RANGE_RETRY_DELAYS) or self.offset and self.validator is None:
                    raise TransferError(reason) from None
                deadline = monotonic() + RANGE_RETRY_DELAYS[self.retries]
                self.retries += 1
                self.evidence["retries"] = self.retries
                while (remaining := deadline - monotonic()) > 0:
                    self.checkpoint()
                    sleep(min(remaining, 0.05))

    def close_range(self):
        if self.body is not None:
            body = self.body
            self.body = None
            body.close()

    def close(self):
        try:
            self.close_range()
        finally:
            super().close()
