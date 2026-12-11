# Development status history

## Historical Phase 1.2E.27 checkpoint

**Current milestone** — Phase 1.2E.27 qualified a second phone and added higher resolutions, more codecs and large downloads. [Capabilities, limits and evidence](DOWNLOAD_CAPABILITIES.md)

*What changed.*
- VP9 (WebM, with Opus) and AV1 (MP4, with AAC) up to 2160p, 60 fps variants including H.264 720p60 and 1080p60, and Opus audio. Stream copy only.
- Limits rose from 112 MiB to 4 GiB per job, with time, storage and wake-lock allowances to match.
- The screen shows one choice per quality with its size, and warns when the device lists no decoder.

*Evidence (Realme C25s, Android 13, `internal` build).*
- The committed build passed listing, background download, resume, signed update, rollback and audio-only saving.
- New build, live: 2160p60 VP9 (1.48 GB) resumed after force-stop, and again with the screen off in deep Doze; offline resume of a 1440p60 merge; 1080p60, AV1, Opus and cancel passed.
- 34 JVM tests, the affected device tests, both lints (21 findings, unchanged), the release APK check and the static 16 KB check passed. Release APK 18,021,753 B.

*Not verified.* A live `sig` challenge, downloads over 1.5 GB, low-storage refusal on a device, and this build on the Infinix. `BackgroundDownloadDeviceTest` cannot run on the Realme.

*Device state.* Downwind was not installed before and was uninstalled afterwards. Stay-awake, Wi-Fi, Doze, battery reporting and the log buffer were restored. Earlier files in `Download` are unchanged; ten test exports (about 2.6 GB) remain in `Downloads/Downwind`.

Committed as `33d8f48`. [Release engine](RELEASE_ENGINE.md) · [Engine updates](ENGINE_UPDATES.md) · [JavaScript sandbox](JAVASCRIPT_SANDBOX.md)

## Historical Phase 1.2E.26 checkpoint

**Current milestone** — Phase 1.2E.26 made `release` the downloader and hardened the build and engine updates.

*What changed.*
- `release` carries the engine: ARM64 only, app-wide R8, no JavaScript engine, probes or fixtures. `internal` is the same build signed with the debug key. Debug keeps the placeholder UI and probes.
- A downloaded engine must solve a known `n` and `sig` challenge in the sandbox before activation, and again after a WebView or app update.
- Gradle verifies dependency signatures and checksums.

*Measured (ARM64).* Release APK 18.0 MB unsigned, from 39.6 MB without R8. Installed code on the Infinix 36,607 KiB, from 57,727. Static 16 KB check passed.

*Evidence.*
- 30 JVM tests passed. `lintDebug` and `lintRelease` each report 21 findings in existing categories. The new APK check passes the release APK and fails the first R8 build.
- Infinix, debug build: the engine check passed the bundled and signed 2026.12.06 engines and rejected a throwing solver, altered answers and the Phase 1.2E.25 strict-mode defect. Engine recovery and sandbox refusal tests passed; one opt-in case was skipped.
- Infinix, release APK with debug-key signature, live: listing, 720p in the background, force-stop and resume, cancel, signed update, recheck after reinstall, 144p and rollback passed. Saved files were byte-identical to earlier exports.
- API 29 emulator (x86_64, WebView 74): listing and update were refused cleanly. The ARM64 engine did not run there.
- Fixed during the phase: app-wide R8 had removed both JNI callbacks while the build still succeeded.

*Device state.* The earlier debug and test APKs and the settings were restored, the 24 earlier exports are unchanged, and three test exports remain in `Downloads/Downwind`. The restored app's Python files come from the test builds.

Committed and pushed as `b70bacb`. [Release engine](RELEASE_ENGINE.md) · [Engine updates](ENGINE_UPDATES.md) · [JavaScript sandbox](JAVASCRIPT_SANDBOX.md)

## Historical Phase 1.2E.25 checkpoint

**Current milestone** — Phase 1.2E.25 replaced the internal build's `libnode` V8 runtime with AndroidX JavaScriptSandbox 1.1.1, which runs challenges in the installed WebView's isolated sandbox.

*Result.* Qualified on the Infinix X6837 (WebView 160). The internal ARM64 APK fell from 74.7 MB to 39.9 MB, and installed code from 195,095 to 57,955 KiB. Player evaluation fell from about 4.8 s to 1.2–1.4 s.

*Evidence.*
- Offline: eight fixtures, including three real-player replays, gave the same answers as the V8 worker. Timeout, cancellation and heap limit ended the sandbox and the next job recovered.
- Live: listing, 720p download, force-stop and resume, signed update to yt-dlp 2026.12.06, 144p download and rollback passed. Saved files were byte-identical to earlier exports.
- Fixed during the phase: the sandbox compiles in strict mode, which broke EJS 0.9.0 on the updated engine. Source now runs through an indirect `eval`.

*Trade-offs.* The app no longer controls JIT or the V8 version, and there is no CPU limit or second admission check inside the runtime process. Devices without a capable WebView are refused; none was tested.

Committed as `c24d958`. [Evidence](JAVASCRIPT_SANDBOX.md) · [Release engine](RELEASE_ENGINE.md)

## Historical Phase 1.2E.24 checkpoint

**Current milestone** — Phase 1.2E.24 makes internal-build downloads recoverable.

*What happens now.* A job interrupted by process death, Android's time limit or a transient failure keeps its verified partial data in a private journal. When the app is reopened, it offers **Resume** or **Discard**.
- Partial bytes are reused only when itag, size, `lmt`, the HTTP validator and a 64 KiB overlap all match; otherwise that stream restarts.
- A user cancel is sticky and removes the job's data and its own pending entry.
- Publication recovery never makes a second copy and touches only the job's own entries.
- No signed URLs are stored.

*Evidence.*
- Offline: device tests passed for interruption, cancellation, a changed source, publication recovery and process death during transfer, processing and publication.
- Live: on the Infinix, the approved 720p video was force-stopped at 18.3 MB through the internal build and resumed from that offset with fresh URLs. The saved file was byte-identical to the earlier export.

*Release assessment.* `libnode` is not suitable for public release. Qualify JavaScriptSandbox next. The other engines are current. The release build lacks an ABI filter, signing and app-wide R8.

Committed and pushed as `db9a124`. [Evidence](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e24-persistent-download-recovery) · [Release engine](RELEASE_ENGINE.md)

**Next step** — Owner review of the uncommitted changes. Recommended next milestone, which needs approval to add the `androidx.javascriptengine` dependency: qualify JavaScriptSandbox as the release JavaScript runtime with offline fixture parity and one live challenge, then measure size without `libnode`. Still open: release path and signing, live `sig` challenges, Android 10 runtime, actual 16 KB runtime and Android 14+ foreground-service limits.

## Historical Phase 1.2E.23 checkpoint

**Current milestone** — Phase 1.2E.23 built a separate internal test build (`:app:assembleInternal`, non-debuggable, no probes or fixtures, 74.7 MB ARM64 APK). It contains the qualified engine and yt-dlp updater. Media downloads now follow up to three redirects, each hop re-checked against the full destination, DNS and TLS policy; this was tested offline only, as no live redirect occurred. Downloads continue in a foreground service with notification progress and Cancel. On the Infinix, a live 720p download through the internal build kept running after Home and screen-off and saved a file byte-identical to the earlier export. The vendor freezer froze the instrumented test process with the screen off, so that device test is opt-in. Follow-up runs through the internal build also passed with a temporarily throttled network: 425 s with the screen off, and 297 s in forced deep Doze. Both saved files matched earlier exports byte for byte, and the freezer acted only after each job ended. [Evidence and limits](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e23-application-integration-and-background-downloads)

**Next step** — Owner review of the uncommitted changes. No vendor workaround is needed on current evidence. Open, each needing approval: how the release build will package the engines (the V8 build is experimental without security fixes); persistence after process death. Live `sig` challenges, Android 10 runtime and actual 16 KB runtime remain open.

## Historical Phase 1.2E.22 checkpoint

**Current milestone** — Phase 1.2E.22 qualified recovery and general videos in the internal build. A broken engine package, a cancelled update and a lost network left a working engine in place. The build now accepts any single public video link; the reference and four more approved videos listed and saved on the Infinix X6837. Fixed: widescreen videos offered audio only, streams over 32 MiB always failed, and a slow DNS retry timed listings out. [Evidence and limits](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e22-general-videos-and-recovery) · [Engine recovery](ENGINE_UPDATES.md#recovery-verification-phase-12e22)

**Next step** — Owner review of the uncommitted changes. The downloader is reliable enough to start planning standard-app integration, not to ship. Settle first, each needing approval: following media redirects (one download failed on HTTP 302), background execution, and how the release build will package the engines (it contains none, and the V8 build is experimental without security fixes). Live `sig` challenges, interrupted-job persistence, Android 10 runtime and actual 16 KB runtime remain open.

## Historical Phase 1.2E.21 checkpoint

**Current milestone** — Phase 1.2E.21 removes routine player review from the internal build and adds authenticated engine updates. An unknown player now runs in the unchanged isolated V8 worker when it fits the active engine's registered solver program and came from YouTube in that job; the reviewed catalog still matches first. The app installed the signed yt-dlp 2026.12.06 release over bundled 2026.11.23 on the Infinix X6837, then listed the approved reference through dynamic admission and saved 1080p and 720p MP4s identical to the earlier verified exports. [Mechanism, evidence and limitations](ENGINE_UPDATES.md)

**Next step** — Owner review of the uncommitted changes. A future yt-dlp release can still need an app change when it alters requests or the extractor internals the app relies on. General URLs, live signature challenges, interrupted-job persistence, Android 10 runtime and actual 16 KB runtime remain open.

## Historical Phase 1.2E.20 checkpoint

**Current milestone** — Phase 1.2E.20 identified two coexisting player revisions. Both are pinned in an APK-authenticated catalog that the app and isolated worker verify independently. The new `b6fad11a-tv` record matched two XT-VM known answers on Android. The internal launcher saved and opened the approved reference at 1080p, 720p and 144p on the Infinix X6837 (API 33, ARM64). The logged 1080p video completed three validated ranges and saved a 32,782,331-byte MP4 in 18.241 s from the download tap. All three files passed full video and audio decoding. [Live and replay evidence](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e20-reviewed-player-catalog-and-hd-qualification)

**Next step** — Review the internal build and use the catalog review procedure for future revisions. Live qualification covers the approved reference and `n` challenge profile. Signature challenges, interrupted-job persistence, Android 10 runtime and actual 16 KB runtime remain open.

## Historical Phase 1.2E.19 checkpoint

Bounded range recovery passed device fixtures with an interrupted 11,375,298-byte video stream. FFmpeg and MediaStore produced an 18,167,227-byte playable export. The live attempt stopped at the player admission check. [Range fixture evidence](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e19-bounded-ranges-and-recovery)

## Historical Phase 1.2E.18 checkpoint

The opt-in launcher fetched the approved reference and published a 5,111,115-byte 144p MP4 from the two selected streams. Open file played the export in AI Gallery. Ordinary debug and unsigned release packages excluded the internal UI and V8. [Launcher and playback evidence](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e18-internal-launcher-integration)

## Historical Phase 1.2E.17 checkpoint

The debug probe matched upstream's bounded initial Range and received HTTP 206 on both streams. FFmpeg merged and MediaStore published `Downwind-Reference-FaX-uawBMJw.mp4` (5,111,115 B). Android decoding and owner playback confirmed the reference output. [Matched comparison and playback evidence](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e17-matched-transfer-comparison)

## Historical Phase 1.2E.16 checkpoint

The exact `98ec7f09-tv` capture produced two independent `n` answers on XT-VM under verified OS isolation. Both matched the single offline build #10 replay on the Infinix X6837. The worker returned in 5,304 ms end to end with 6,193 ms cumulative CPU at reply and 332,416 KiB peak RSS. Binder death, both closed pipes and the Android process exit were verified. Both original APKs, the USB setting and both export hashes were restored or verified. Signature compatibility was untested. [Reference and replay results](REFERENCE_EXTRACTION.md#phase-12e16-verified-reference-and-android-replay)

## Historical Phase 1.2E.15 checkpoint

Clean local `main` and the locally recorded `origin/main` both pointed to `8762ec3` at the start.

| Area | Phase 1.2E.15 checkpoint |
| --- | --- |
| Workload | The verified XT-VM build #10 passed the trusted mixed EJS fixture that previously hit the heap ceiling. Both challenge answers matched. Effective managed heap was 240 MiB. The job took 2,683 ms end to end, consumed 3,179 ms of cumulative worker CPU at reply and reached 278,024 KiB sampled worker RSS. |
| Qualification | Three focused Android tests passed on the Infinix X6837, API 33, ARM64, 4 KiB pages. Verified cancellation during evaluation, CPU and wall stops, the RSS stop using a stricter control threshold, fresh-worker recovery and the existing evaluator limits. All 17 workers had system exit, Binder death and pipe closure evidence. No approved actual-player fixture was available. [Measurements and controls](LISTING_RUNTIME_ASSESSMENT.md#phase-12e15-bounded-v8-device-qualification) |
| Device handoff | Restored both original APKs in place through Android's interactive installer after ADB restoration stalled at package verification. Installed SHA-256 matched the backups for the app (`c3f9cb4fe7abed11d5b2d96c6a5e101f8e4fc1b27ce1cbc323daa96cd555d810`) and test APK (`7ff864ddcf4ea1fc1b76ccb302fd0be1032bbec54d351fcfd841038f6315ce80`). Package verification settings were preserved. USB keep-awake is `0`, private app data measured 73,262 KiB, both export hashes match, and no evaluator worker remains. Removed the temporary phone-side APK copies after verification. |
| Next action | Owner review of the completed qualification and restoration. Build #10 remains experimental and live extraction remains locked. |

## Historical Phase 1.2E.14 checkpoint

Phase 1.2E.14 started with local `main` and the locally recorded `origin/main` at `d447184` and preserved the owner's existing `AGENTS.md` edit.

| Area | Phase 1.2E.14 checkpoint |
| --- | --- |
| Compatibility | Termux Node.js solved a real challenge on the same device with unrecorded limits and resource use. Build #10 uses a V8-only, JIT-less isolate with an 88 MiB managed heap. The mixed EJS fixture aborted after 3,591 ms end to end. Last sampled cumulative CPU was 3,247 ms and the RSS high-water sample was 257,004 KiB. Phase 1.2E.14 resolved the retained device crash frame to V8's `Reached heap limit` path in the verified binary. |
| Evidence and blocker | Reverified the cached XT-VM `libnode.so` and mixed fixture hashes, the pinned yt-dlp provider, and 3,038,504 KiB `MemAvailable` on the device. The prior player bytes and matching challenge answers were unavailable in the approved evidence. Prior device tests cover retirement, guards, cancellation on arm and recovery under the existing profile. Phase 1.2E.14 ran no new evaluator jobs. |
| Next approval | Keep build #10 experimental. Obtain an approved known-answer workload from the prior player or explicitly approve a bounded, capture-only reference after security review. The proposed debug-only profile adds a managed-heap allowance, finite CPU and wall budgets, and a sampled resident-memory stop. An approved run of the existing mixed fixture can diagnose the old failure under the new budget while actual-player compatibility stays open. [Assessment and proposed trial](LISTING_RUNTIME_ASSESSMENT.md#phase-12e14-runtime-compatibility-resolution) |

## Historical Phase 1.2E.13 checkpoint

Phase 1.2E.13 began with local `main` and `origin/main` at `fbc751a`. The preceding Phase 1.2E.12 working-tree changes were present at the start and preserved.

| Area | Phase 1.2E.13 checkpoint |
| --- | --- |
| Offline product path | Both device replay tests passed. Fixed local metadata projected through the real extractor and isolated QuickJS path, four typed plans published verified combined and audio files, and cancellation and policy failures cleaned staging. Actual YouTube extraction and production source selection remain open. [Integration results](OFFLINE_LISTING_INTEGRATION.md) |
| EJS profiling | Nine controlled QuickJS runs passed with confirmed worker exit. Parse was the dominant measured phase for the packed-table and object-record fixtures. The object-record parser sampled up to 21,832,623 B current allocation and the evaluation reached a 24,428,913 B peak. Generation took 167–176 ms. Allocation ownership and the original live failure site remain unresolved. [Preprocessing assessment](EJS_PREPROCESSING_ASSESSMENT.md) |
| Verification | Eight JVM tests and 11 ordinary offline Android cases passed, with three opt-in cases skipped. The exact original APKs and USB setting were restored. Both existing exports matched their original digests, and ordinary APKs excluded experimental V8. |
| Next approval | Review a bounded source-selection adapter design using the offline replay. Investigate parser and generator allocation boundaries before implementing a solver optimization. Retain QuickJS-NG as ordinary and the qualified V8 candidate as experimental. The mandatory alpha, optional beta and qualified stable gates still apply. |

## Historical Phase 1.2E.12 checkpoint

Phase 1.2E.12 began from clean `main` at `fbc751a`, the Node.js 24.24.0 device qualification checkpoint.

| Area | Phase 1.2E.12 checkpoint |
| --- | --- |
| Functional result | On the API 33, 4 KB Infinix X6837, V8 completed 2/2 1 MiB repeated-helper trials and QuickJS-NG completed 0/2. Neither engine completed the mixed listing-shaped workload, the larger repeated-helper input or the upper heap control. Both completed 2/2 lower heap controls. [Evidence and fixture digests](LISTING_RUNTIME_ASSESSMENT.md) |
| Resource and lifecycle evidence | V8 reported native fatal allocation failures in three fixtures. QuickJS's explicit upper-heap rejection and SIGKILLs near its cumulative CPU guard are distinct outcomes. All 23 workers retired with confirmed pipe closure. All 46 foreground checks and fresh-worker recovery ran successfully. The ordinary APKs and USB keep-awake were restored by verification, and both existing exports retained their hashes. |
| Regression verification | Eight JVM tests and 11 offline Android cases passed, with three opt-in cases skipped. The original ordinary APKs exclude experimental V8 and the listing fixtures. |
| Architecture and next approval | Keep QuickJS-NG as the ordinary runtime and investigate the shared EJS preprocessing bottleneck. Propose a separately approved trusted offline format-projection and coordinator replay alongside targeted parser and generator work. Live listing, background behavior, API 29 runtime, actual 16 KB runtime and dependency reachability remain open. The mandatory alpha, optional beta and qualified stable gates still apply. [Decision](LISTING_RUNTIME_ASSESSMENT.md#packaging-restoration-and-next-product-work) |

## Historical Phase 1.2E.11 checkpoint

Phase 1.2E.11 began at `cc8dcce` and landed at `fbc751a`. Earlier checkpoints include `fc78327` (24.24.0 build preparation), `c3f5eeb` (trusted offline runtime comparison), `2620717` (paired lifecycle verification), `385193f` (wall-time diagnosis), `cfc256b` (guarded V8 device checkpoint), `c48ed44` (JNI compile-and-link qualification), `bccea62` (artifact qualification), `897e014` (multi-stream coordination), `b5b6cc6` (integrated media postprocessing), `9ef8d44` (Bellard security gate), `42da639` (alternative runtime feasibility), `f95bf83` (live EJS heap exhaustion), `ea1b1c4` (runtime reassessment), `76f0821` (end-to-end download), `dc48840` (MediaStore publication), `574ddd9` (controlled HTTPS staging), `b90470e` (progressive staging), `dfde999` (evaluator memory diagnosis), `490c9e2` (EJS output optimization), `d345471` (evaluator calibration), `9429e07` (workload diagnosis), `a08a761` (networking compatibility), `a0d26b7` (matched reference), `dd4744c` (anonymous comparison), `3a31cd7` (zero-format diagnosis), `fa1517f` (live format probe), `375559a` (first live metadata), `022274e` (metadata preflight), `ce1287e` (isolated EJS integration), `3548a02` (isolated evaluator build), `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Qualified XT-VM build #10, Node.js **24.24.0**, through the debug-only isolated route on Infinix X6837 (API 33, ARM64, 4 KB). The archive, packaged library and installed library matched the approved hashes. [Artifact identity and device results](V8_DEVICE_QUALIFICATION.md#phase-12e11-nodejs-24240-device-qualification) |
| Verification | Guarded loading, ICU, snapshot startup, trusted JIT-less checks, isolation, allocator cleanup, cancellation, CPU and wall guards, and fresh-worker recovery passed. All 24 paired fixtures matched historical result digests. Binder death, pipe closure and process exit were confirmed for all 40 worker-backed jobs. [Device evidence](V8_DEVICE_QUALIFICATION.md#guarded-startup-isolation-and-retirement) |
| Verified app baseline | Restored both ordinary APKs by digest and USB keep-awake to `0`. Eight JVM tests and 11 offline Android cases passed, with three opt-in cases skipped. Both existing exports retained their digests. [Packaging and restoration](V8_DEVICE_QUALIFICATION.md#packaging-and-restoration) |
| Packaging and size | The build #10 opt-in ARM64 debug APK measured 99,617,103 B and 220,299 KiB readable installed size. The original ordinary ARM64 debug app measured 58,845,348 B and 78,123 KiB. The restored app data measured the original 73,262 KiB. Both restored APKs exclude experimental V8 payloads. |
| Known limitations | Background and interrupted lifecycle, API 29 runtime, actual 16 KB devices, managed heap pressure and bundled dependency reachability remain open. The fixture sample showed higher V8 worker memory on all four inputs, with lower latency on two. Live listing remains locked. [Fixture and architecture results](V8_DEVICE_QUALIFICATION.md#trusted-fixture-comparison) |
