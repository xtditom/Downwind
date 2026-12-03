import _hashlib
import _ssl
import ctypes
import hashlib
import hmac
import os
from pathlib import Path
import ssl
import sys


EXPECTED_LIBRARIES = {
    "libcrypto_python.so": "3cbf1744e3e6b41c82f805b0efdd5714e5eaeb7b56bbb573222ec51f6aa6f026",
    "libssl_python.so": "4573d90245d9214127d06682f51c68b3faf0cebf4fadb244e5b6d41f50448ec7",
}
HOST = "downwind.test"
REQUIRED_CIPHERS = {
    ssl.TLSVersion.TLSv1_2: "ECDHE-RSA-AES128-GCM-SHA256",
    ssl.TLSVersion.TLSv1_3: "TLS_AES_128_GCM_SHA256",
}


def require(condition, detail):
    if not condition:
        raise RuntimeError(detail)


def verify_loaded_libraries(native_dir, report):
    mappings = [line.split(maxsplit=5) for line in Path("/proc/self/maps").read_text().splitlines()]
    for name, digest in EXPECTED_LIBRARIES.items():
        path = (native_dir / name).resolve(strict=True)
        observed = {(fields[5], int(fields[4])) for fields in mappings if len(fields) == 6
                    and Path(fields[5].removesuffix(" (deleted)")).name == name}
        require(observed == {(str(path), path.stat().st_ino)}, f"Unexpected mapping for {name}: {observed}")
        with path.open("rb") as library:
            require(hashlib.file_digest(library, "sha256").hexdigest() == digest, f"Digest mismatch: {name}")
        report.append(f"Loaded identity PASS | {path} | SHA-256 {digest}")


def verify_crypto(native_dir, report):
    data = b"abc"
    require(_hashlib.openssl_sha256(data).hexdigest() ==
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", "SHA-256 vector")
    require(hashlib.sha512(data).hexdigest() ==
            "ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a"
            "2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f", "SHA-512 vector")
    require(hmac.digest(b"\x0b" * 20, b"Hi There", "sha256").hex() ==
            "b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7", "HMAC-SHA256 vector")
    first, second = ssl.RAND_bytes(32), ssl.RAND_bytes(32)
    require(ssl.RAND_status() and len(first) == len(second) == 32 and first != second, "OpenSSL RAND")
    report.append("Crypto PASS | SHA-256, SHA-512, HMAC-SHA256, RAND status and two 32-byte outputs")

    crypto = ctypes.CDLL(str(native_dir / "libcrypto_python.so"))
    fetch = crypto.EVP_MD_fetch
    fetch.argtypes = [ctypes.c_void_p, ctypes.c_char_p, ctypes.c_char_p]
    fetch.restype = ctypes.c_void_p
    free = crypto.EVP_MD_free
    free.argtypes = [ctypes.c_void_p]
    free.restype = None
    digest = fetch(None, b"SHA256", b"provider=default")
    require(digest, "SHA-256 unavailable from the default provider")
    free(digest)
    report.append("Default provider PASS | EVP_MD_fetch SHA256 with provider=default")


def handshake(fixtures, version, *, trust=True, hostname=HOST, cert="server"):
    client_context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    server_context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    for context in (client_context, server_context):
        context.minimum_version = context.maximum_version = version
        if version == ssl.TLSVersion.TLSv1_2:
            context.set_ciphers(REQUIRED_CIPHERS[version])
        require(REQUIRED_CIPHERS[version] in {cipher["name"] for cipher in context.get_ciphers()},
                f"Required cipher unavailable for {version.name}")
    require(client_context.verify_mode == ssl.CERT_REQUIRED and client_context.check_hostname,
            "Certificate and hostname checking must be enabled")
    require(client_context.cert_store_stats()["x509"] == 0, "Expected an empty trust store")
    if trust:
        client_context.load_verify_locations(cafile=str(fixtures / "ca.pem"))
        require(client_context.cert_store_stats()["x509_ca"] == 1, "Expected exactly one fixture CA")
    server_context.load_cert_chain(fixtures / f"{cert}.pem", fixtures / "server-key.pem")

    client_in, client_out, server_in, server_out = (ssl.MemoryBIO() for _ in range(4))
    client = client_context.wrap_bio(client_in, client_out, server_hostname=hostname)
    server = server_context.wrap_bio(server_in, server_out, server_side=True)
    endpoints = ((client, client_out, server_in), (server, server_out, client_in))
    complete = set()
    for _ in range(32):
        for peer, outgoing, incoming in endpoints:
            if peer not in complete:
                try:
                    peer.do_handshake()
                    complete.add(peer)
                except (ssl.SSLWantReadError, ssl.SSLWantWriteError):
                    pass
            if outgoing.pending:
                incoming.write(outgoing.read())
        if len(complete) == 2:
            break
    require(len(complete) == 2, f"TLS handshake stalled for {version.name}")
    expected_version = {ssl.TLSVersion.TLSv1_2: "TLSv1.2", ssl.TLSVersion.TLSv1_3: "TLSv1.3"}[version]
    require(client.version() == server.version() == expected_version, "Wrong negotiated TLS version")
    cipher = client.cipher()[0]
    require(cipher == server.cipher()[0] and cipher in {c["name"] for c in client_context.get_ciphers()},
            "Wrong negotiated TLS cipher")
    require(("DNS", HOST) in client.getpeercert()["subjectAltName"] and client.getpeercert(binary_form=True),
            "Peer certificate parsing failed")
    for sender, outgoing, incoming, receiver, payload in (
        (client, client_out, server_in, server, b"downwind request"),
        (server, server_out, client_in, client, b"downwind response"),
    ):
        require(sender.write(payload) == len(payload), "Short TLS write")
        ciphertext = outgoing.read()
        require(ciphertext and payload not in ciphertext, "Missing encrypted application data")
        incoming.write(ciphertext)
        require(receiver.read(len(payload)) == payload, "Decrypted data mismatch")
    return f"{expected_version} | {cipher} | parsed peer certificate and encrypted exchange both directions"


def run(fixtures, native_dir):
    report = []
    try:
        # CPython splits the numeric OpenSSL version into major, minor, fix, patch and status.
        require(ssl.OPENSSL_VERSION_INFO[:4] == (3, 5, 0, 10)
                and ssl.OPENSSL_VERSION.split()[:2] == ["OpenSSL", "3.5.10"]
                and ssl.OPENSSL_VERSION == _ssl.OPENSSL_VERSION,
                f"Unexpected OpenSSL version: {ssl.OPENSSL_VERSION} {ssl.OPENSSL_VERSION_INFO}")
        report.append(f"Imports PASS | ssl, _ssl, hashlib, _hashlib | {ssl.OPENSSL_VERSION}")
        verify_loaded_libraries(native_dir, report)
        verify_crypto(native_dir, report)
        for version in REQUIRED_CIPHERS:
            report.append(f"Trusted handshake PASS | {handshake(fixtures, version)}")
        for label, codes, options in (
            ("untrusted CA", {20}, {"trust": False}),
            ("wrong hostname", {62}, {"hostname": "wrong.downwind.test"}),
            ("expired leaf", {10}, {"cert": "expired"}),
        ):
            try:
                handshake(fixtures, ssl.TLSVersion.TLSv1_3, **options)
            except ssl.SSLCertVerificationError as error:
                require(error.verify_code in codes, f"Wrong rejection for {label}: {error.verify_message}")
                report.append(f"Rejected {label} PASS | verify code {error.verify_code}: {error.verify_message}")
            else:
                raise RuntimeError(f"Unexpected trusted handshake: {label}")
        report.append(f"Recovery PASS | {handshake(fixtures, ssl.TLSVersion.TLSv1_3)}")
        report.append("Offline TLS PASS")
    except Exception as error:
        report.append(f"Offline TLS FAIL | {error}")
    return "\n".join(report)


fixtures_dir = Path(probe_executable)
probe_report = run(fixtures_dir, Path((fixtures_dir / "native-dir.txt").read_text(encoding="utf-8")))
