import hashlib
import http.client
from pathlib import Path
import socket
import ssl

import certifi
from yt_dlp import YoutubeDL
from yt_dlp.globals import plugin_dirs


BUNDLE_SHA256 = "bb92c6ac31c92f4f553bffd6bf093db02c858c23e111b0b4df9bafa3fdbe00d1"
ENDPOINTS = (("www.python.org", "/robots.txt"), ("pypi.org", "/robots.txt"))
MAX_BYTES = 2048


def check(condition, message):
    if not condition:
        raise RuntimeError(message)


def verify_https(host, path, context):
    addresses = socket.getaddrinfo(host, 443, type=socket.SOCK_STREAM)
    check(addresses, "DNS returned no address")
    connection = http.client.HTTPSConnection(host, timeout=8, context=context)
    try:
        connection.connect()
        protocol = connection.sock.version()
        cipher = connection.sock.cipher()[0]
        check(connection.sock.getpeercert(), "Peer certificate missing")
        connection.request("GET", path, headers={"Accept-Encoding": "identity", "Connection": "close"})
        with connection.getresponse() as response:
            check(response.status == 200, f"Expected HTTP 200, received {response.status}; redirects are disabled")
            data = response.read1(MAX_BYTES)
            check(0 < len(data) <= MAX_BYTES, "Expected a nonempty bounded read")
        return f"{host} | DNS resolved | HTTP 200 | {protocol} {cipher} | {len(data)} bytes read"
    finally:
        connection.close()


def verify_failures(context, report):
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sink:
        sink.bind(("127.0.0.1", 0))
        port = sink.getsockname()[1]
        try:
            with socket.create_connection(("127.0.0.1", port), timeout=1):
                raise RuntimeError("Unexpected connection to the non-listening test port")
        except ConnectionRefusedError:
            report.append("Network failure PASS | controlled connection refused")

        # Accept a TCP connection at the kernel level while withholding the TLS response.
        sink.listen(1)
        try:
            with socket.create_connection(("127.0.0.1", port), timeout=0.5) as client:
                with context.wrap_socket(client, server_hostname="downwind.test"):
                    raise RuntimeError("Unexpected TLS handshake with the stalled receiver")
        except TimeoutError:
            report.append("Request timeout PASS | bounded TLS handshake with a stalled loopback peer")


def run():
    report = []
    try:
        ca_path = Path(certifi.where())
        check(hashlib.sha256(ca_path.read_bytes()).hexdigest() == BUNDLE_SHA256, "certifi CA digest mismatch")
        explicit = ssl.create_default_context(cafile=str(ca_path))
        roots = set(explicit.get_ca_certs(binary_form=True))
        check(roots, "certifi contains no trust anchors")
        plugin_dirs.value = []
        with YoutubeDL({"quiet": True, "nocheckcertificate": False, "proxy": "", "cachedir": False,
                        "remote_components": [], "js_runtimes": {}}, auto_init=False) as ydl:
            handler = ydl._request_director.handlers["Urllib"]
            check(handler.verify and not handler.prefer_system_certs, "yt-dlp CA configuration mismatch")
            # Inspect the actual HTTPS context installed in the pinned handler's opener.
            opener = handler._create_instance({}, ydl.cookiejar)
            contexts = [item._context for item in opener.handlers if hasattr(item, "_context")]
            check(len(contexts) == 1, "Expected exactly one yt-dlp HTTPS context")
            context = contexts[0]
            for candidate in (explicit, context):
                check(candidate.check_hostname and candidate.verify_mode == ssl.CERT_REQUIRED,
                      "TLS verification is not enabled")
            check(set(context.get_ca_certs(binary_form=True)) == roots, "yt-dlp trust anchors differ from certifi")
            report.append(f"Certificate trust PASS | Python and yt-dlp Urllib verified with {len(roots)} certifi roots")
            for (host, path), tls_context, label in zip(ENDPOINTS, (explicit, context), ("Python", "yt-dlp Urllib context")):
                report.append(f"{label} HTTPS PASS | {verify_https(host, path, tls_context)}")
        verify_failures(explicit, report)
        report.append("HTTPS probe PASS")
    except Exception as error:
        report.append(f"HTTPS probe FAIL | {type(error).__name__}: {error}")
    return "\n".join(report)


probe_report = run()
