# Core transfer foundation

Phase 1.2D.1 starts from `dfde999` on `main`. The controlled path stages one direct progressive MP4 from a locally authored fixture, independently of YouTube player discovery and JavaScript. The existing YouTube diagnostic and its live approval lock stay separate.

## Responsibilities and lifecycle

- `ProgressiveTransfer` accepts a typed request with an HTTPS URL, byte ceiling and operation deadline. It admits one active job per coordinator, creates a unique directory under the app's private cache, and reports measured bytes with an optional total. Cancellation and failure have distinct typed results. The caller runs `stage` off the UI thread. A `Staged` result transfers ownership of the private file and its byte count, duration and codecs. Closing it removes the job directory. User-visible success will require publication in a later milestone.
- The debug adapter shares the existing lazy CPython interpreter and single worker. Its fixed JNI entry calls one bundled Python function with typed values and a scoped checkpoint callback. It accepts no Python source, custom arguments or arbitrary executable paths from the caller. The adapter and fixture remain debug-only. The Kotlin lifecycle can be reused in a release integration once that packaging is approved.
- The pinned yt-dlp `HttpFD` writes `.part` data and renames it inside the private directory. It runs once with resume, retries, plugins, runtime discovery and remote components disabled. The supplied response is closed on every exit. The adapter checks declared length and bounds streamed bytes independently, including unknown-length bodies. Staging accepts at most 32 MiB and a 30-second cooperative budget. Test requests use smaller bounds.
- FFprobe runs from the installer-managed native library directory after transfer. It inspects only the local MOV/MP4 container via the file protocol with external data references disabled. It bounds output, rejects error output, counts packets, and checks declared frame counts when present. The milestone accepts H.264 video and AAC audio with at most one of each. Cancellation or deadline expiry while probing kills and waits for the child. This is container and packet verification. Full decoding and playback are separate checks.
- A failure deletes the private job directory after Python and any FFprobe child return. Cleanup failure has its own result. Asynchronous process death or a device restart can leave a cache entry. Stale-job recovery and file publication are deferred. The cache is excluded from normal Android backup. No new manifest permission or storage location was introduced.

The progressive engine never invokes the extractor or JavaScript evaluator. This keeps runtime choice and EJS compatibility out of the transfer interface. The metadata probe, synthetic EJS workloads, and experimental controls remain in the debug source path.

## Network boundary

The only opener in this checkpoint accepts the exact synthetic `transfer.invalid` fixture URL and reads a bundled file. It creates no socket and performs no DNS lookup. The transfer engine accepts a single GET with identity encoding and no extra headers, ranges, body or request extensions. No yt-dlp handler, cookie file, proxy, redirect code or network fallback is invoked. URL validation checks shape and request bounds. The opener is responsible for approving each destination underneath it.

The first external test requires owner approval of the exact URL, permitted hosts and paths, redirect policy, expected artifact including size and preferably its SHA-256, and the target device. Add one HTTPS opener for that source. Require an exact approved host and path on port 443, validate DNS addresses against the public address policy and dial only a validated address while preserving the approved hostname for TLS SNI and certificate verification. Verify the connected peer address. Reject redirects initially. If redirects later become necessary, apply the complete URI, DNS, peer and TLS checks to each approved hop. Disable credentials, proxies and cookies. Bound DNS, connect, handshake and blocking reads within the operation deadline and check cancellation between them. Accept only the intended successful identity response and validate headers before forwarding the body. The existing metadata transport documents a pinned-dial pattern with different bulk and response requirements. [Networking compatibility](NETWORK_COMPATIBILITY.md)

The transfer deadline is cooperative. Startup, filesystem calls and any future blocking network calls need separate bounded behavior where they cannot poll. Offline fixtures establish no external HTTPS, DNS, redirect or server behavior. Native parser exposure, device storage behavior, export, API 29/16 KB runtime and any release packaging need separate verification.

## Build and verification

The ordinary debug build reuses the verified cloud evaluator archive and its original export surface. `-PdownwindEvaluatorDiagnostics=true` selects the previously verified local source build and compiles the stats-aware JNI shim to match it. The source archive and export map are declared only for that build. Both paths use the same pinned revision and unchanged evaluator limits. No new dependency or manifest permission is needed. [Evaluator provenance](QUICKJS_EVALUATOR.md#cloud-artifact-verification)

Offline Gradle builds and all four JVM tests passed. The Android instrumentation suite passed both tests on the Infinix X6837 (Android 13 / API 33, ARM64, 4 KB). The first headless run timed out before transfer progress and left an empty cache directory when the instrumentation exited. The foreground retry passed. The final test launches the app activity itself, passed in 8.125 s, and left no staging directories. The old empty directory was removed before that run.

| Device case | Observed result |
| --- | --- |
| Known length and recovery with unknown length | Both staged all 15,063 bytes, byte-for-byte identical to the local fixture. FFprobe verified H.264 and 1,000 ms. Each job produced four increasing progress events. The second reported unknown total. Closing each artifact removed its directory. |
| Invalid and unapproved input | HTTP input returned `INVALID_INPUT`. A different HTTPS host returned `POLICY_DENIED` without opening the fixture. Both had zero progress. |
| Short stream, cancellation and deadline | The short body reported 6,000 B and returned `INTERRUPTED`. Cancellation and the simulated deadline each stopped after 4,096 B. Each job removed the directory and partial file. |
| Size and storage failures | A 6,000 B ceiling rejected the declared larger body before writes and stopped an unknown-length body after 4,096 B. A directory at the intended `.part` path produced a typed `STORAGE` failure. All three cleaned up. |
| Bad artifact | FFprobe rejected both 5,600 B of non-media and a 6,000 B truncated MP4 sent at its stated length. Neither produced a staged result. |

The baseline and allocation builds both passed the existing offline isolated engine suite. Each reported worker teardown and pipe closure for all 50 transactions. The opt-in build emitted 38 end-of-evaluation allocation snapshots. The baseline emitted none. The baseline also passed the separate isolation, offline metadata and format projection checks. The final installed baseline matched its APK hash and displayed the live approval lock. No external request was made. Realistic EJS completion remains open.

APK comparison found exactly two native differences between the variants among 86 ELF inputs, the evaluator core and its matching shim. The baseline core matched the verified cloud digest with 20 exports. The opt-in core had 21 exports. The Python JNI bridge was the only native change in the opt-in build relative to `dfde999`. It passed static ARM64 ELF and 16 KB LOAD alignment checks, with only CPython, `libc` and `libdl` dependencies. Both APKs passed static 16 KB ZIP alignment. The release merged manifest still excludes the debug probe services and INTERNET permission. No release APK was built or measured.

| ARM64 debug build | APK bytes | Installed package KiB | Private app data KiB |
| --- | ---: | ---: | ---: |
| Final default | 59,008,848 | 78,283 | 73,198 |
| Allocation diagnostics | 59,009,087 | 78,283 | 73,202 |
