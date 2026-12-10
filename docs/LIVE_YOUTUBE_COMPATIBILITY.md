# Controlled live YouTube compatibility

## Phase 1.2E.18 internal launcher integration

Started at `ed98cba`. Build the internal launcher with `-PdownwindInternalDownloader=true`. The app uses the packaged XT-VM build #10 V8 library, the unchanged reviewed `98ec7f09-tv` executable and wrapper pin, and the existing isolated-worker controls. Only the approved reference URL is admitted through this entry point. The launcher test used taps and text input on the Infinix X6837 (Android 13 / API 33, ARM64, 4 KiB pages). The diagnostic ticket was absent.

The launcher rejected an unsupported URL and fetched real metadata for the reference. It displayed a duration of **3:40** and two supported options out of nine projected formats. Selecting AAC audio and switching back to 144p MP4 changed the active choice. The MP4 job showed byte progress and Cancel. Itag 160 transferred 1,471,181 B in 528 ms and itag 140 transferred 3,562,598 B in 1,101 ms. Both returned verified HTTP 206 over TLS 1.3. FFprobe accepted both legs, FFmpeg merged the streams and MediaStore saved `Download/Downwind/Downwind-FaX-uawBMJw.mp4`.

Open file played the new export in AI Gallery. FFprobe measured a 256×144 H.264 and 44.1 kHz stereo AAC MP4 of 5,111,115 B lasting 220.055510 s. Host FFmpeg decoded both tracks to the end. The device and pulled file had matching SHA-256 `25d96c1cc6387a30a022ce20a4413eca3e147283d2e831c0e117c6796624dcc7`. Both evaluator worker exits were logged, and there was no remaining staging directory or temporary metadata script. The live run exercised MP4 publication. Offline Android regressions covered the audio plan, cancellation and cleanup.

Nine JVM tests and nine focused Android tests passed. Debug lint completed with zero errors and 14 warnings, including a skipped AndroidX lifecycle lint registry. The internal ARM64 debug APK measured 99,720,753 B and 220,399 KiB installed package files. The ordinary ARM64 debug build measured 58,882,719 B. The unsigned, engine-free release APK measured 1,576,585 B with its existing AndroidX native libraries for four ABIs. APK inspection confirmed the ordinary and release builds exclude the internal path and V8, and the release manifest has no Internet permission. The rebuilt ordinary debug and unsigned release APKs were inspected without installing them.

Both original APKs were restored and verified by hash. The original ordinary ARM64 debug package measured 78,123 KiB installed. The five replaced generated Python cache assets were restored from the original APK and verified. The three earlier exports retained their digests, Wi-Fi and USB keep-awake returned to their starting settings, and the new MP4 was kept. Local test evidence is in `.native-work/app-integration-e18/`.

## Phase 1.2E.17 bounded V8 live integration

Started clean at `93dc94f`. The owner authorized live metadata and one download, merge and local publication for `FaX-uawBMJw`. The debug reference path requires the opt-in installed V8 library and an app-private one-use ticket for this exact URL. It uses the existing pinned Python, yt-dlp and EJS adapter, bounded V8 startup and the exact approved assembled digest as the player gate. The ordinary live gate stays locked. The reference transport allows four forwards at most, using the canonical watch query, two anonymous player profiles and one `tv` player fetch. It denies other requests and sends no media or manifest requests.

The offline transport checks passed for canonical watch construction, duplicate client denial, endpoint and player-variant denial, and the four-request cap. The debug APKs were built offline using the existing native binaries and passed static 16 KiB ZIP alignment. The live test first cancelled before dispatch and verified that this left the one-use ticket intact. The foreground attempt then consumed it.

On the Infinix X6837, API 33, ARM64, every request returned HTTP 200 over verified TLS 1.3. Both player profiles returned `OK`, each with eight raw direct URLs and zero signature ciphers or DRM-marked rows. These counts precede eligibility checks. Metadata elapsed time was 3,394 ms. The evaluator received one live EJS handoff, with the same player revision `98ec7f09-tv` and source length of 2,910,283 B as the reviewed workload. The assembled SHA-256 comparison failed before the player could run. The probe returned `evaluator_input_denied`. The differing bytes were not retained, so the cause of the mismatch remains unverified. No title, duration, resolution list or codec projection completed. Selection, download, merge, publication and playback were therefore outside the executed path.

V8 startup succeeded with the bounded profile and used 60 ms evaluation wall time. Binder death, both closed pipes and the matching ActivityManager exit were confirmed. The network thread exited and neither the ticket nor the temporary script remained. The opt-in ARM64 app APK measured 99,953,455 B and 220,627 KiB installed package files. Both original APK hashes matched after restoration. USB keep-awake returned to `0`, private app data measured 73,262 KiB before and after, and both existing export hashes matched. The focused instrumentation test failed at its metadata-completion assertion as expected for this observed outcome.

This initial attempt stopped at the whole-workload digest. The owner subsequently approved the data-only input path below.

### Phase 1.2E.17 data-only live listing and transfer

The live mode accepts one canonical `n` request with one to eight distinct quoted values. Values are limited to 128 ASCII alphanumeric, underscore, dot, tilde or hyphen characters. The main process and isolated worker independently hash all bytes outside that one array's contents against the reviewed player and EJS wrapper. The focused Android regression accepted changed `n` values and rejected executable changes, signature requests, escaping, injected syntax, duplicate or oversized inputs and output-mode changes. The fresh live payload passed this comparison before V8 loaded, confirming that its bytes outside the data region matched the reviewed capture. The earlier rejected payload was unavailable for byte comparison.

The live probe returned nine formats for *YourDynamicDashboard V2: The Ultimate Privacy-First New Tab Extension (2026 Walkthrough)*, duration **220 s**. Available resolutions were 144p, 360p, 720p and 1080p. The listing included H.264/MP4 and VP9/WebM video, AAC-LC and HE-AAC in M4A, and Opus/WebM audio. On the download attempt, all four metadata requests returned 200 over verified TLS 1.3, the live EJS worker completed in 4,818 ms evaluation wall time with 330,472 KiB peak RSS, and V8 reported zero machine-code events. Both startup and solve workers retired with Binder death, pipe closure and matching Android process exits.

The authorized merge test passed the two exact HTTPS sources in memory to the existing coordinator. It selected video-only H.264 itag 160 (1,471,181 B in the observed listing) and audio-only AAC-LC itag 140 (3,562,598 B). Focused offline checks passed for the CDN hostname and path, wrong or repeated itag, unauthorized query fields and the ordinary transfer's existing query denial. The live transfer uses the existing public-DNS, pinned-peer, TLS, response and size checks. The job returned `TransferFailed(DEADLINE, VIDEO_ONLY)` without a completed video leg. The trace does not place the expiry within DNS, connection, headers or body. The sequential coordinator did not reach audio transfer, FFmpeg merge, publication or playback. No new export was present and the staging cleanup check passed.

Both offline APK builds reused cached native engines. The final opt-in ARM64 debug APK measured 99,958,631 B and 220,631 KiB in readable installed package files. Both original APKs and both changed cached Python modules were restored by exact hash. USB keep-awake returned to `0`, private app data measured 73,262 KiB after restoration, both prior exports matched, and no evaluator worker remained. Local evidence is in `.native-work/live-reference-data-e17/` and `.native-work/live-reference-download-e17/`.

### Phase 1.2E.17 media transfer follow-up

Started clean at `78d3b84`. Each measured run selected itag 160 and received HTTP 200 over verified TLS with `video/mp4` and `Content-Length: 1471181`. Timing and byte counts are from the Infinix X6837 app path. TTFB and headers are relative to sending the GET. Average throughput includes connection setup.

| Limits used | DNS / TCP / TLS (ms) | TTFB / headers (ms) | Body received | Elapsed | Average | Result |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| 30 s overall, 5 s body idle | 3,075 / 8 / 23 | 64 / 66 | 294,912 B | 30,018 ms | 9,825 B/s | Overall deadline in body |
| 199.588 s video, 5 s body idle | 6 / 1,056 / 34 | 75 / 77 | 458,752 B | 40,605 ms | 11,298 B/s | Inactivity deadline in body |
| 199.588 s video, 30 s body idle | 5 / 475 / 789 | 3,385 / 3,388 | 442,368 B | 35,239 ms | 12,553 B/s | Incomplete body, `INTERRUPTED` |

The debug reference transfer gets 20 s plus the verified length at 8 KiB/s, bounded to 30–900 s per leg. The observed audio allowance was 454.888 s and the combined allowance was 684.476 s, including 30 s for merge and publication. The media body gets a fresh 30 s inactivity timer per read. DNS remains at 4 s and TCP, TLS, request write and headers at 5 s each. Ordinary callers retain their existing limits. Telemetry reports timing, framing and byte counts without recording media URLs. The last interruption occurred before both revised limits. Its upstream cause remains unknown. The measured CDN throughput gives no measurement of the owner's line speed.

The retry aimed at H.264 itag 134 stopped before transfer with `evaluator_input_denied`. The assembled EJS workload was 2,918,850 B, up 8,567 B from the last accepted workload. The maximum allowed variable challenge region is 1,054 B, so bytes outside that region changed. The pinned executable check prevented execution and the reference selection remains itag 160. Resuming the live test requires owner approval for a capture-only run and security review of the fresh executable before any pin update. Audio transfer, FFmpeg merge, publication and playback remain unverified.

Five focused JVM transfer tests and nine offline HTTPS checks passed. Android instrumentation compiled with the cached engines. The failed transfer runs closed their sockets and cleared staging. Both original APKs and three cached Python modules were restored by SHA-256. Private app data remained at 73,262 KiB, both prior exports matched, USB keep-awake returned to `0`, and no evaluator process remained. Sanitized run evidence is in `.native-work/live-reference-{timing,budget,idle,alt}-e17/`.

### Phase 1.2E.17 matched transfer comparison

Started clean at `82d49c5`. A four-request anonymous capture returned HTTP 200 for each request. The `98ec7f09-tv` player was byte-identical to the previous review. The reconstructed workload had two valid data-only `n` values, and the executable hash matched the existing pin. The pin stayed unchanged. The first Android retry stopped before metadata because the handset had no default network and DNS failed for YouTube and a control hostname. Reconnecting to the saved Wi-Fi restored resolution and the live extract passed.

| Same handset, Wi-Fi and formats | H.264 itag 160 | AAC-LC itag 140 |
| --- | --- | --- |
| Downwind full GET | 1,471,181 B in 117.443 s, 12,527 B/s, HTTP 200, media inspection passed | HTTP 302 in 140 ms, 0 B, stopped at response validation |
| Pinned standard yt-dlp in Termux, owner run | 1.40 MiB, 881.11 KiB/s, CLI elapsed 00:01 | 3.40 MiB, 1.38 MiB/s, CLI elapsed 00:02, M4A fixup completed |
| Downwind bounded range | 1,471,181 B in 419 ms, 3,509,893 B/s, HTTP 206 | 3,562,598 B in 1,004 ms, 3,550,018 B/s, HTTP 206 |

The earlier MDN control delivered 1,128,375 B in 4.010 s using Downwind's transport. The Termux comparison used the same video, player pin, client selection and format IDs, with separately acquired signed endpoints. The successful Termux transfer rules out a general handset or Wi-Fi throughput ceiling. Downwind's HTTP 302 rejection explains its audio failure. The pinned upstream `HttpFD` starts these YouTube formats with a 10 MiB HTTP range and permits retry and resume for short bodies. Downwind's previous single GET sent no `Range` and rejected redirects. [MDN transfer evidence](CORE_HTTPS_TRANSFER.md)

The debug reference path now matches the initial upstream range for expected objects up to 10 MiB. It validates HTTP 206 against the exact full-object `Content-Range` and `Content-Length`, or accepts a full HTTP 200 with the expected size. It sends one request and rejects redirects, unsolicited partial responses, inconsistent totals and incomplete bodies. The ordinary transfer keeps its full GET. Ten focused offline transport tests passed.

The ranged run verified TLS and peers for both legs. DNS/TCP/TLS took 6/10/14 ms for video and 5/4/9 ms for audio. TTFB and headers took 58/59 ms and 41/42 ms respectively. Both sockets closed and FFprobe accepted both legs. With the upstream request shape in place, the HTTP 302 did not recur and no redirect or retry was needed. The CDN's internal decision is unknown.

FFmpeg merged and MediaStore committed `Download/Downwind/Downwind-Reference-FaX-uawBMJw.mp4`, 5,111,115 B. The file had 256×144 H.264 video and 44.1 kHz stereo AAC, lasting 220.055510 s. Its SHA-256 was `25d96c1cc6387a30a022ce20a4413eca3e147283d2e831c0e117c6796624dcc7` on-device and after pulling for independent verification. Host FFmpeg decoded both tracks to EOF. The live instrumentation reached the saved-file assertion and cleared staging, then hit a fixture-oriented mono-only assertion during audio decoding. Two evaluator workers retired, confirmed by Binder death, pipe closure and Android process exits.

The playback verifier now decodes a bounded sample for the stereo reference while keeping existing mono fixture checks. The focused offline Android replay opened the existing MediaStore export and passed. It read both encoded tracks, decoded a video frame and decoded 352,800 PCM samples across both audio channels with a nonzero peak. Original app and test APKs matched their SHA-256 backups. Cached assets were restored from the original app APK, private app data returned to 73,262 KiB, both earlier exports matched, and the published file was retained. Wi-Fi and USB keep-awake returned to their initial settings. Local logs are in `.native-work/live-reference-wifi-e17/` and `.native-work/live-reference-range-e17/`.

## Historical Phase 1.2E.2 live result

Phase 1.2E.2 began from clean `main` at `ea1b1c4`. The owner approved one metadata and HTTPS format-listing operation for the prior reference video `FaX-uawBMJw` on the Infinix X6837 (Android 13 / API 33, ARM64, 4 KB pages). The direct HTTPS transfer and publication path was outside this test. [Compatibility reassessment](YOUTUBE_COMPATIBILITY_REASSESSMENT.md) · [Prior Termux reference](REFERENCE_EXTRACTION.md)

The temporary build reused the authenticated QuickJS-NG allocation diagnostic core and reproduced the previous 5-second CPU / 96 MiB shim. It kept the 6.5-second independent wall timer, 5-second bind budget, 7-second parent job budget, 30-second operation deadline, 512 KiB stack, and 8 MiB source and 256 KiB result ceilings. The existing pinned yt-dlp and bundled EJS ran with the compact result adapter, without the offline timing wrapper. The two evaluator libraries matched the Phase 1.2E.1 upper profile by SHA-256. The APK passed static 16 KB ZIP alignment. The manifest, bundled wheels and the other 84 native files matched the ordinary APK.

The ordinary live flag stayed false. Only the temporary probe could admit the approved video by consuming an app-private one-use ticket. The unarmed build returned the approval lock. Before arming, the device passed the isolated evaluator and resource suite, including a deliberate rejection at the 96 MiB heap ceiling, the small trusted CLI comparison, the separate isolation probe and the offline metadata and endpoint-policy checks. The temporary logger records numeric worker stages and projected format fields, without raw player source, challenge answers or media URLs.

## Single live result

The app stopped after **10,938 ms** with `evaluator_failed`. The isolated readiness job returned successfully. The extractor dispatched **one** actual EJS job and received `EVALUATION_ERROR` with **zero result bytes**. It entered the first HTTPS candidate, retained zero rows and stopped before final format projection. Eligible format count was unavailable, and the app returned no format IDs, codecs, resolutions, containers or sizes. The direct URL fields below are raw response counts and do not establish eligibility.

| Response | HTTP / playability | Formats / adaptive | Direct URLs | Signature / legacy cipher | HLS / DASH reference |
| --- | --- | ---: | ---: | ---: | --- |
| Web watch page | 200 / `OK` | 0 / 7 | 0 | 0 / 0 | No / No |
| `tv_samsung` player API | 200 / `OK` | 1 / 7 | 8 | 0 / 0 | No / No |
| `visionos` player API | 200 / `OK` | 0 / 8 | 8 | 0 / 0 | Yes / No |

The fourth response was the default `tv` player script, also HTTP 200. All four requests passed the existing policy and used verified TLS 1.3 with HTTP/1.1 ALPN. The same-video anonymous POSTs used the existing origin and visitor-header policy. The HLS reference was counted in the response and never opened. No access denial, unexpected destination, redirect, retry, remote component, fallback runtime or media request occurred.

## Worker evidence

The actual player job ran in PID `7559`, isolated UID `99349`. The source was **2,866,722 B**. JNI setup took 3 ms, pipe read 9 ms and UTF-8 validation 11 ms. `JS_Eval` returned after **4,196 ms wall time** and **4,350 ms of additional process CPU**. Cumulative CPU was 4,901 ms at the exception and 4,921 ms when the worker sent its result. Total job wall time including binding and teardown was 4,624 ms. The worker sent its result 4,241 ms after arming, with about 79 ms of CPU allowance and 2,259 ms on the independent wall timer remaining.

QuickJS recorded **four heap-ceiling rejections and zero underlying allocator failures** during `JS_Eval`. The first rejection was an 88-byte allocation at 100,663,230 B against the 100,663,296 B ceiling. Peak engine allocation was 100,663,286 B, 10 B below the ceiling. The account fell to 1,348,831 B after the call returned and 1,348,567 B at the final snapshot. Peak process RSS was 227,388 KiB and final worker PSS was 135,470 KiB. The main app separately sampled 260,848 KiB PSS. These are different measurements and do not establish a concurrent peak total.

The engine reported `exception_unknown_null` before result encoding. The allocation telemetry confirms a heap-ceiling failure in this live attempt. The exact EJS statement remains unknown. Source transport, CPU termination, an underlying allocator failure and an Android kill during evaluation were not the observed failure path. Android logged both workers as `ISOLATED NOT NEEDED` after unbind. ActivityManager recorded both deaths and the client confirmed pipe closure for both jobs. The network worker had returned. This outcome does not identify the sender of the earlier Phase 1.2C.6 `SIGKILL`. [Earlier live result](NETWORK_COMPATIBILITY.md#single-live-result)

## Engineering decision

The pinned isolated QuickJS stack remains useful as the small Android reference and the known-answer offline control. The actual reference listing exhausted the approved 96 MiB profile before producing output. The trace found no transport, output-encoding or cleanup defect that accounts for the failure. Keep the current product pipeline and ordinary evaluator defaults. The next approval should cover a bounded comparison against one authenticated Android V8-based runtime candidate in equivalent isolation. Node.js on the same Infinix through Termux is the prior functional reference for the EJS workload. An Android candidate still needs a verified build and runtime contract. Skip another ceiling ladder with the same QuickJS build.

| Approach | Trade-off and gate |
| --- | --- |
| Current isolated QuickJS-NG | Small, verified ARM64 evaluator with an established source-only interface, lifecycle and cleanup checks. Its live result fell short at the approved budget. Retain it as the comparison control and revisit a targeted integration correction if a trace demonstrates one. |
| One Android V8-based candidate | Use the same pinned EJS, result contract and parent networking policy. Establish provenance, reproducible Bionic ARM64 builds, API 29 and 16 KB support, APK and installed sizes, cold-start and evaluation CPU, whole-process memory, file and network denial, hard timeout, cancellation and pipe cleanup before deciding whether to adopt it. A Termux result does not qualify an app build. |
| Packaging patterns from existing Android tools | Use YTDLnis's independently versioned companion packages as a distribution reference, Seal as an example of consuming a wrapper from the UI, and youtubedl-android's installed-binary lifecycle as a packaging reference. Their different payloads and process permissions do not provide comparable APK sizes or establish Downwind's isolated boundary. A wrapper replacement alone would not identify or resolve the measured evaluator bottleneck. [Prior engine research](ENGINE_RESEARCH.md) · [Runtime security review](JS_SECURITY_REVIEW.md) |

## Restoration

The ordinary ARM64 debug APK was reinstalled and matched its local SHA-256. The metadata screen displayed the owner approval lock, the cached metadata script matched the checked-in source, and the one-use ticket and diagnostic APK were removed. The permanent evaluator remains at 3 CPU seconds and 64 MiB, with allocation diagnostics opt-in. Only the main app process remained, with an empty cache. The two existing Downloads files matched their earlier checksums. The ordinary APK measured 59,009,148 B and its installed directory 78,283 KiB. The temporary diagnostic measured 58,705,498 B and 77,987 KiB installed. These are APK-profile measurements, with no new runtime size estimate. One live operation occurred, with no media download, repeat or production code change.
