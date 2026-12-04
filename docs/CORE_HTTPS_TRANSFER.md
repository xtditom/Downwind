# First controlled HTTPS transfer

Phase 1.2D.2 starts at `b90470e`. It exercises the existing progressive transfer pipeline with one owner-approved MDN reference artifact. The source and its expected bytes and digest are scoped to the controlled debug entry point. The ordinary offline fixture and live YouTube lock remain separate. [Core transfer foundation](CORE_TRANSFER_FOUNDATION.md)

## Transport and policy

- The opener validates the HTTPS URI and checks the approved origin and exact path before resolving. It accepts GET and port 443 only. It sends identity encoding and closes the connection after the response. Credentials, cookies, proxies, redirects and alternate networking handlers have no execution path.
- DNS results must all be public IPv4 or global-unicast IPv6 with no scope, mapped, tunnel or multicast addresses. The client connects to the first validated address and verifies the connected address and port before and after TLS. There is no alternate-IP or HTTP retry. TLS uses the bundled certifi roots, SNI and mandatory certificate hostname verification against the authorized hostname.
- A single resolver thread gives the caller a cancellable wait of up to four seconds. An underlying libc lookup may outlast that wait. It holds the resolver slot until it returns, and a late result cannot open a connection. The TCP connection, TLS handshake, request write and headers each have a five-second phase bound. The socket is nonblocking and waits poll the job at intervals of at most 50 ms. Each body read has a five-second inactivity bound. All phases also check the original job deadline. These are cooperative controls, and they do not provide hard termination during interpreter startup, filesystem calls or libc DNS.
- Response headers are capped at 32 KiB. The transport requires HTTP 200, one `video/mp4` content type and one positive Content-Length. It rejects transfer encoding and any content coding other than identity. The reference uses the expected byte count as an additional bound. The existing yt-dlp HTTP downloader writes private staging progress and enforces a separate streamed-byte limit. Response and socket resources close before file inspection. SHA-256 is verified before passing the artifact to FFprobe.

## Device procedure

Build the ordinary ARM64 debug and instrumentation APKs with the offline Gradle wrapper. Run the default instrumentation suite first. The `controlledHttpsArtifact` test is skipped unless explicitly enabled. On the authorized physical device, run only that test with the `downwindControlledHttps` instrumentation argument set to `true`. The test checks the staged media and SHA-256, byte progress and removal of the job directory on close. Error handling stops at the first discrepancy. The transport never contacts another URL.

Starting in Phase 1.2D.4, that opt-in test shares the download-and-save coordinator and its one-use approval with the debug action. The historical staging-only procedure above describes Phase 1.2D.2. [End-to-end download](END_TO_END_DOWNLOAD.md)

## Observed results

On December 4, 2026, the Infinix X6837 (Android 13 / API 33, ARM64, 4 KB pages) made **one** external GET. It used a public DNS result, verified the connected IPv4 peer before and after TLS, and completed TLS 1.3 with hostname and certificate verification and HTTP/1.1 ALPN. The response was HTTP 200, `video/mp4`, with a declared length of 1,128,375 bytes. The app issued no redirect, repeat, or live cancellation request.

The existing downloader staged **1,128,375 bytes** with 284 strictly increasing progress events and the known total on every event. SHA-256 matched the owner’s Windows reference and a second read from Android instrumentation matched it again. The digest was `0cd83d944a6ca7822b4a8306cecc60a36e859b041f6702c6a1ad9ead78924451`. FFprobe accepted the MP4 container and packet counts, with H.264 and AAC and a duration of **5,055 ms**, matching the reference. The response and socket closed before inspection, and closing the staged result removed the private directory.

| Stage | Elapsed |
| --- | ---: |
| DNS, TCP, TLS | 61 ms, 1,065 ms, 58 ms |
| Request write and response headers | 37 ms |
| Downloader open through transfer and socket close, including the network stages above | 4,010 ms |
| SHA-256 and FFprobe | 3 ms, 79 ms |
| First progress and staged result from test submission, including lazy Python initialization | 7,229 ms, 10,038 ms |

Four JVM tests and three offline Android instrumentation tests passed before the GET. The latter ran eight embedded Python transport checks using scripted sockets and the real HTTP parser. They covered URI and path denial before DNS, invalid and mixed address results, peer mismatch, bounded DNS wait, redirects, response headers and encoding, simulated certificate failure, interrupted bodies, cancellation, deadline, byte ceiling and cleanup. The progressive fixture also exercised cancellation and failure after partial writes and recovery within the same process. The actual external run verified successful certificate validation and cleanup. Faults and cancellation were exercised with offline fixtures.

The progressive suite passed again after the external run. The installed APK matched the local SHA-256, the device displayed the live YouTube approval lock, and only the main app process remained with an empty cache. The ordinary ARM64 debug APK measured 59,009,148 bytes, up 300 bytes from the prior installed APK. The installed package directory measured 78,283 KiB, with 73,226 KiB of private app data. All 86 native files, the Python wheel archive and the metadata gate asset matched the prior APK. Static 16 KB ZIP alignment passed. No release APK was built.

Verification covers one direct artifact on one Android 13 device. Redirects remain denied. API 29, real 16 KB devices, live faults, shared-storage publication and live YouTube extraction remain open. The next product milestone for approval is to publish an already verified staged file through Android Downloads and verify that cancellation and failed copies leave no visible partial file.
