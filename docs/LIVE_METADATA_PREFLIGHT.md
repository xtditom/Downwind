# Controlled live metadata preflight

Phase 1.2C.0 starts from the saved isolated-evaluator checkpoint `ce1287e`. The new action is debug-only. The source flag `LIVE_ENABLED` is false and the URL action stops before TLS setup, DNS or player evaluation. [Saved evaluator evidence](QUICKJS_INTEGRATION.md)

## Worker timing

The saved run recorded 28 of 60 evaluator process lifetimes above 5 seconds. These included ordinary successful EJS jobs. A monotonic trace on the Infinix identified the missing interval between receipt of the Binder result and the start of teardown. In six ordinary EJS jobs the reply arrived at 391–420 ms, while the transaction took 6,853–6,886 ms. JNI load took 2–4 ms, the service read the source in 37–44 ms, QuickJS took 26–46 ms and result writes took less than 1 ms at this resolution.

The client waited for result-pipe EOF while holding the worker binding. EOF arrived when the worker died, with timing consistent with its existing 6.5-second wall guard. The process logs show SIGKILL on these delayed successful jobs without the ordinary ActivityManager unbind reason. The exact owner of the remaining pipe writer was not independently identified.

The client now releases the binding on the bounded Binder completion message. It still drains concurrently. It waits for Binder death, then validates the complete byte count, UTF-8 and JSON before admitting a result or another job. Cancellation and deadline expiry use the same teardown. The CPU, wall, heap, stack and transport limits are unchanged.

Across two full corrected runs of the final APK, six ordinary EJS fixtures completed in 415–469 ms end to end. Binding took 281–307 ms, readiness arrived in 307–333 ms, and JNI load used 3–4 ms of that interval. Worker-side source reads took 37–40 ms, evaluation took 25–35 ms, result writes and validation each took 0–1 ms, binding release took 4–6 ms, and Binder death followed in 17–48 ms. The parent confirmed death and pipe closure in all 60 full-suite evaluator transactions. ActivityManager logged all 60 starts and exits. Hard CPU and wall fixtures died while bound, and cancellation and deadline fixtures released the binding and recovered.

## Metadata path

The probe accepts the canonical HTTPS watch URL for one public video, with exactly one `v` parameter. It calls the pinned `YoutubeIE` directly and reports only a bounded title and duration, avoiding the downloader result-processing and playlist pipeline. The debug downloader also denies both media entry points and skips HLS and DASH. The extractor disables automatic cookie initialization, uses the pinned Web client's default context and declines non-public or live playability results. The transport forwards a short list of headers and omits upstream session headers. It uses an empty cookie jar, no account credentials, external plugins, remote components, runtime discovery, or dependency updates.

The entry point first checks that the isolated evaluator can load and run a fixed local readiness expression. The extractor installs a per-extraction director containing only the isolated QuickJS provider. Provider failures or partial challenge results abort the request. The metadata path has no CLI execution seam. The old CLI stays in the existing trusted fixtures. [Pinned video extractor](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/_video.py) · [Pinned challenge director](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/jsc/_director.py)

## Request boundary

The exact release's `YoutubeDL.urlopen` dispatches via a request director, and its Urllib handler can follow redirects inside the request handler. This probe overrides `urlopen` for the single extractor and uses direct HTTPS, so every dispatch passes the URL and method policy and a redirect is a terminal error. The initial allowlist is restricted to `https://www.youtube.com` on its default port.

| Method and path | Pinned source purpose |
| --- | --- |
| GET `/watch` | HTML and embedded metadata for the submitted ID. Only the matching `v` and the extractor's fixed `bpctr` and `has_verified` values are accepted. |
| POST `/youtubei/v1/player` | Player response for the same video. The pinned extractor skips the embedded player response for its current format path. |
| POST `/youtubei/v1/next` | Initial metadata fallback, restricted to the same video. |
| GET `/iframe_api` | Pinned fallback for discovery of the player revision. |
| GET `/s/player/<8 lowercase hex digits>/player_ias.vflset/en_US/base.js` | Main Web player source for EJS, with no query string. |

Both API calls require a small JSON body with the same video ID and the pinned `prettyPrint=false` query. Plaintext, userinfo, additional ports, other hosts, redirects, private and special-purpose DNS addresses, media CDN, manifests and non-identity response encodings are denied. The client dials a validated DNS answer directly and uses the original host for TLS SNI and hostname checks against the existing certifi bundle. It makes at most six requests, with zero retries, a five-second request deadline, a 7 MiB body cap and a 30-second cooperative total deadline. Cancellation shuts down an active socket and discards a late DNS answer. The system resolver can outlast cancellation, and another network worker is rejected until it returns. The Python deadline is checked at bytecode and transport boundaries. It cannot preempt every C call inside the main process. [Pinned URL entry point](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/YoutubeDL.py) · [Pinned Urllib redirects](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/networking/_urllib.py) · [Pinned Innertube requests](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/_base.py)

## Offline device acceptance

The debug APK installed on the Infinix X6837 (Android 13 / API 33, ARM64, 4 KB pages). ADB drove the app buttons. The offline Gradle build and existing unit test passed. All 86 ELFs match the saved checkpoint by digest, and the APK passed the static 16 KB ELF and ZIP checks. The new metadata asset matches its source and is under the debug source set.

| Check | Observed result |
| --- | --- |
| Metadata and routing | The actual pinned extractor read synthetic watch HTML, player API JSON, and locally written player JS twice. Each run returned the expected title and 42-second duration and solved a challenge through a separate isolated job. |
| Failure and fallback | Tests rejected an unavailable or replaced provider, a failed evaluator startup before a request, malformed JSON, deadline, cancellation and an invalid challenge result. The CLI could not act as a metadata fallback. |
| Request policy | Tests exercised both allowed API shapes, rejected other IDs and hosts, denied plaintext, rejected redirects, blocked credentials and media requests, and enforced the request count. Simulated private DNS answers never reached socket creation. A stalled simulated DNS call reached the five-second request deadline, then unwound without dialing. |
| Approval and cancellation | A valid synthetic URL displayed the owner-approval lock in the normal UI. Tapping Cancel during a repeated offline probe returned the cancellation status. The next offline probe passed in the same app process. |
| Existing regressions | Python, FFmpeg and FFprobe with offline media processing, trusted QuickJS CLI, offline TLS, controlled HTTPS, integrated engine and Android isolation all passed. After the suite, only the main app process remained, with an empty cache and crash buffer. |

The ARM64 debug APK measured 61,587,488 B, the installed directory 80,795 KiB and private app data 73,143 KiB after testing. The new request path was exercised with synthetic HTTP responses and DNS failures. Its certifi context was verified on Android. The first live results are recorded below.

## Security and approval

The separate Android UID limits access to app-private files and removes the app's network permission from the worker. The source, output, stack, heap, CPU and time bounds contain resource use and limit the data returned through Binder and pipes. The worker still parses untrusted source in native code. QuickJS bugs can compromise that worker, and native code could disable its own wall timer. API 33 testing describes this Infinix's behavior. It establishes neither platform-wide teardown behavior nor a hardened release claim.

The upstream issue sweep retained the exact pin. The evaluator uses the UTF-8 conversion API discussed in #1965. The authenticated pinned source already releases the acquired value on the failure path named by that report. Slow compilation of large lexical scopes reinforces the independent hard limits. The CLI's rejection tracker is outside this embedding. Earlier parser, allocator, failure-path and CPU findings still require review before processing external source. [UTF-8 allocation issue](https://github.com/quickjs-ng/quickjs/issues/1965) · [Compilation issue](https://github.com/quickjs-ng/quickjs/issues/1953) · [CLI tracker issue](https://github.com/quickjs-ng/quickjs/issues/1899) · [Pinned risk assessment](JS_SECURITY_REVIEW.md)

1. Review the residual risks and one exact canonical public video URL. Explicitly approve enabling the source flag for the controlled API 33 debug trial.
2. Build offline using the [existing Gradle procedure](PYTHON_PROBE.md#build-and-run). Reuse the verified native outputs by adding `-x :app:prepareDebugPythonProbe` when those outputs are already present. Install with `adb -d install -r app/build/outputs/apk/debug/app-debug.apk` on the same Infinix. Run **Metadata Preflight → Run Offline Metadata Probe** first.
3. Enter the approved URL under **Metadata Preflight** and submit once. Check readiness on-device, the redacted request classes shown in the result, certifi and hostname verification, and bounded completion or explicit failure. The probe must avoid media requests, credentials, and remote EJS components. The public title and duration should match the approved video when present. Confirm the isolated runtime and worker exit if a challenge occurs.
4. Stop on a policy denial, unexpected endpoint or cookie, or any fallback. Further attempts or changes to the allowlist require review.

API 29 and a real 16 KB ARM64 environment remain required before distribution, alongside release signing, release-engine regressions and the existing security approval. The earlier security review also listed those tests at the offline gate. Owner confirmation is required to scope the first controlled debug trial to the already-tested primary device. That confirmation does not satisfy the release checks.

## Phase 1.2C.1 controlled result

On December 4, 2026, the working tree started clean at `022274e`. The owner approved one attempt on the previously tested Infinix X6837 (Android 13 / API 33, ARM64, 4 KB pages). The trial APK was built offline with the temporary approval flag and redacted diagnostics. All 86 native entries matched the locked APK by SHA-256. The installed trial APK passed **Run Offline Metadata Probe** before the single live submission.

| Check | Observed result |
| --- | --- |
| Metadata | `Aasa Pulla Music Video \| GV Prakash Kumar \| Ken Karunaas \| Youth`, 150 seconds. The extractor accepted the returned video ID as matching the approved input. |
| HTTPS and endpoints | `GET /watch` and `POST /youtubei/v1/player` were the two requests. Both passed the existing policy and returned HTTP 200 over TLS 1.3 with certifi chain and hostname verification. |
| Runtime | The fixed 42-byte readiness expression ran in the isolated QuickJS evaluator. It completed in 406 ms with Binder death and pipe closure confirmed. ActivityManager logged the worker's exit after unbind. The extractor did not invoke a player challenge, so live EJS compatibility remains open. |
| Time and cleanup | The app measured 5,904 ms for extraction including readiness. The ADB tap-to-completion sample was 6,232 ms. The cache was empty and only the main app process remained. |

The attempt used the existing request, size, time and retry limits. The debug path kept credentials, cookies, external plugins, remote EJS, runtime fallback and media downloads disabled. The flag is false in the saved source and the temporary diagnostics were removed. The installed locked APK matched its saved SHA-256 and displayed **Metadata preflight LOCKED | owner approval required** with a synthetic URL. The locked ARM64 debug APK measured 61,587,488 B, the installed directory 80,795 KiB and private app data 73,143 KiB. The enabled trial APK was removed after testing.

The normal title and duration flow passed. A separate approval is needed for one challenge-bearing live metadata case. API 29, real 16 KB and release security qualification remain distribution requirements.
