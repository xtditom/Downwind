# JavaScriptSandbox runtime

Phase 1.2E.25, December 11, 2026; release use and API 29 refusal added in 1.2E.26 the same day. The downloader now runs EJS challenges in AndroidX JavaScriptSandbox and packages no JavaScript engine. The former isolated V8 worker remains in the debug build as a development reference.

**Verdict.** Qualified on the primary device and used by the `release` build since 1.2E.26. A public release still depends on the [open blockers](RELEASE_ENGINE.md#open-blockers).

## Design

[SandboxRuntime](../app/src/engine/kotlin/me/ditom/downwind/engine/SandboxRuntime.kt) implements [ChallengeRuntime](../app/src/engine/kotlin/me/ditom/downwind/engine/ChallengeRuntime.kt). The library connects to a service of the installed Android System WebView, which runs WebView's V8 in an `isolatedProcess` with its own UID and none of Downwind's permissions or files.

- One sandbox per extraction job, a fresh isolate per evaluation.
- Required features: isolate termination, isolate heap limit, and evaluation without the Binder transaction limit. A missing feature or provider refuses the job before any network request, with "Downwind needs an up-to-date Android System WebView". There is no in-app fallback.
- Result contract unchanged: exactly one `console.log` string, one JSON object without duplicate keys, 256 KiB at most. `WebAssembly` is removed from the global object, as before.
- Admission is unchanged: a reviewed record or the registered solver program ([Engine updates](ENGINE_UPDATES.md#player-admission)).
- Download recovery uses the same paths as before. Since 1.2E.26 the updater's offline check [solves known challenges](ENGINE_UPDATES.md#engine-updates) here.

**Strict mode.** The sandbox compiles top-level scripts in strict mode. The upstream solver is an ordinary script: EJS 0.9.0 declares a `structuredClone` polyfill inside a block, which strict mode hides. The first build passed the 0.8.0 fixtures and the offline update check, then failed live on the updated engine with `ReferenceError: structuredClone is not defined`. The runtime now passes the source to an indirect `eval`, which restores ordinary script semantics. A device regression covers it.

## Changes to the security boundary

| Control | Former V8 worker | JavaScriptSandbox |
| --- | --- | --- |
| Process | Downwind's isolated service | WebView's isolated sandbox service |
| Admission check | Host and, again, inside the worker | Host only |
| JIT | Forced off | Not controllable by the app |
| CPU limit | 8 s `RLIMIT_CPU` | None |
| Wall limit | 12 s worker timer, 14 s parent | 14 s per evaluation, enforced by closing the sandbox. 45 s per job |
| Memory | V8 heap 240 MiB, external 8 MiB, 512 MiB RSS stop, 2 GiB free-memory admission | 256 MiB isolate heap limit |
| Stop confirmation | App observes Binder death and closed pipes | No API. The device test observed process exit |
| V8 security fixes | Only after a native rebuild | With WebView updates. The app cannot pin a version |

What is lost is defence in depth inside the process: JIT-less execution, the CPU limit and the second admission check. What is gained is a maintained V8 behind a maintained sandbox. A kernel or V8 flaw reachable from admitted player code remains a residual risk. Network and file denial rest on Android's isolated process and WebView; the test confirmed a separate UID and the absence of `fetch`, `XMLHttpRequest`, `WebSocket`, `require` and `process`, but cannot probe system calls from inside the sandbox.

## Dependency

`androidx.javascriptengine:javascriptengine:1.1.1`, the current stable release ([release notes](https://developer.android.com/jetpack/androidx/releases/javascriptengine), [API](https://developer.android.com/reference/androidx/javascriptengine/JavaScriptSandbox)), Apache-2.0. Packaged in every build type since 1.2E.26. It declares `minSdk` 26.

- AAR SHA-256 `cd941752c295975f1d405e07b3ca935d4c3b1b7e63c8f1cea1e64375facf31a9`, POM `6aa021a99d90c80ea8a01a8a6d0a7c70c5801aa790fe44ed069d35540bddf681`. Both match Google Maven's published `.sha256` files. Since 1.2E.26 Gradle also [verifies its signature](RELEASE_ENGINE.md#dependency-verification).
- New transitive code: Guava `32.0.1-android` (the library uses `MoreExecutors`, so it cannot be dropped), `concurrent-futures` and `jspecify`.
- No permission or manifest component is added.

## Device qualification

Infinix X6837, Android 13 (API 33), ARM64, 4 KiB pages, WebView `com.google.android.webview` 160.0.8195.6. All nine `JS_FEATURE_*` checks reported support. `SandboxQualificationTest` runs in the V8 debug build.

**Parity.** Eight fixtures returned the same answers from both runtimes, three runs each: four synthetic EJS fixtures, one mixed listing workload and three private real-player replays (`98ec7f09`, `b6fad11a` with EJS 0.8.0, and `b6fad11a` with EJS 0.9.0). The real-player answers also matched their recorded digests.

**Latency and memory** (last run's third sample; the worker's time includes starting its process; memory is the peak resident set of the runtime process):

| Fixture | Source bytes | V8 worker | Sandbox | V8 peak RSS | Sandbox peak RSS |
| --- | --- | --- | --- | --- | --- |
| small | 159,452 | 484 ms | 51 ms | 154 MB | 99 MB |
| packed table | 1,180,581 | 850 ms | 194 ms | 169 MB | 118 MB |
| object records | 595,704 | 1,175 ms | 281 ms | 194 MB | 129 MB |
| structured | 2,866,721 | 1,118 ms | 568 ms | 204 MB | 137 MB |
| mixed listing | 2,521,762 | 2,659 ms | 768 ms | 279 MB | 186 MB |
| player 98ec7f09 | 2,910,283 | 5,255 ms | 1,409 ms | 334 MB | 220 MB |
| player b6fad11a | 2,918,848 | 5,399 ms | 1,454 ms | 344 MB | 220 MB |

Memory values are KiB / 1000. V8 peaks come from the first qualification run, sandbox peaks from the last. After a player run the sandbox process measured about 120 MB PSS.

**Initialization.** Connecting a sandbox took 57–152 ms. Creating an isolate and installing the capture took 5–17 ms, against 327–375 ms to bind and arm a V8 worker.

**Limits and failures.**

| Case | Observed |
| --- | --- |
| Endless loop, 2 s budget | `TIMEOUT` after 2.0 s, process gone about 70 ms later |
| Cancel after 500 ms | `CANCELLED` after 0.52 s, process gone about 75 ms later |
| Endless allocation | `WORKER_DIED` after 4–7 s; the next evaluation reconnected and passed |
| 16 MiB `ArrayBuffer` loop | Refused at 256 MiB with a catchable error. The heap limit counted buffers on this WebView |
| Real players under a smaller heap | Pass at 96 MiB, fail at 64 MiB |
| 8 MiB source | Evaluated |
| Second concurrent sandbox | Fails closed (`LOAD_ERROR`) |
| Provider without the features | Refused before Python starts (injected runtime; no such device was available) |

Other regressions passed on this build: engine import failure and recovery with the in-app compatibility check, extraction fixtures, worker admission (`SolverProgramDeviceTest`) and download recovery. 28 JVM tests passed.

## Live verification

Through the internal build and the launcher, with the approved reference `FaX-uawBMJw`:

- Bundled yt-dlp 2026.11.23: ten options listed. The player was admitted both as a reviewed record and, when YouTube served another revision, dynamically.
- 720p downloaded, merged and saved: 18,829,201 B, byte-identical to the earlier verified export.
- Force-stop during a second 720p download, then **Resume**: 11,403,264 B were kept, fresh URLs were resolved through the sandbox, and the saved file was byte-identical.
- The in-app updater detected, authenticated, checked and activated yt-dlp 2026.12.06. Listing and a 144p download (5,111,115 B, byte-identical) passed, then rollback to the bundled engine.

**Compared with the previous internal build**, same device and network:

| Measure | Previous (V8) | Sandbox |
| --- | --- | --- |
| Player evaluation | 4.75 s, 4.88 s | 1.2–1.4 s |
| First listing after install | 12.6 s | 8.7 s |
| Second listing | 8.4 s | 4.6 s |

Listing times include the network and are single samples. The two sandbox listing times were taken before the strict-mode fix, which added about 0.1–0.2 s of evaluation.

## Size and packaging

| Measure, internal ARM64 | Previous | Sandbox | Change |
| --- | --- | --- | --- |
| APK | 74,744,997 B | 39,921,811 B | −34,823,186 B (−47%) |
| Installed code directory (`du -sk`) | 195,095 KiB | 57,955 KiB | −137,140 KiB (−70%) |
| — `lib/arm64` | 122,016 KiB | 18,920 KiB | |
| Dex in APK | 21,337,192 B | 23,460,528 B | +2,123,336 B (library and Guava, not minified) |

Removed from the internal APK: `libnode.so`, the V8 bridge, the QuickJS-NG evaluator library and its JNI wrapper, the evaluator service and the V8 and evaluator notices. App data size was unchanged. The release APK is unchanged at 1,642,153 B. The ordinary debug APK grew from 59,034,950 B to about 62 MB; incremental packaging varies it by some hundred kilobytes.

Static 16 KB check: zipalign and 14 ELF files passed. This says nothing about WebView's own libraries, and no 16 KB device was tested.

## Limitations

- One capable WebView version. An outdated one (74, on an API 29 x86_64 emulator) was [refused as designed](RELEASE_ENGINE.md#android-compatibility-phase-12e26) in 1.2E.26. No capable WebView on API 29, non-Google WebView or 16 KB device was tested, and the minimum WebView version that has the required features is not established.
- A WebView update changes the runtime without a Downwind release. The strict-mode case shows that behaviour can differ between hosts of the same engine family.
- In 1.2E.25 the updater's check only loaded the solver scripts and passed 2026.12.06 while solving still failed. Since 1.2E.26 it solves a synthetic player, which reproduces and catches that failure.
- Live `sig` challenges remain unexercised.
- The private replay fixtures stay under `.native-work/`, so the parity test needs the owner's machine.

## Reproduce

```powershell
$r='.native-work/sandbox-e25/replay-assets'
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest -PdownwindV8DeviceProbe=true "-PdownwindReviewedPlayerReplay=$r"
adb shell am instrument -w -r -e class me.ditom.downwind.SandboxQualificationTest me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner
```

The directory holds `listing-mixed.js`, `e16-player-input.js`, `expected-n.json`, `reviewed-player-input.js`, `reviewed-player-answers.json` and `updated-engine-input.js`. Without them the parity and heap tests are skipped. Raise the log buffer (`adb logcat -G 4M`) before collecting `DownwindSandbox` lines, and restore it afterwards.

The device was returned to its starting state: original app and test APKs reinstalled and verified by SHA-256, cached Python files and app data size equal to the baseline, the downloaded engine removed, and keep-awake, log buffer, ingress limit and Wi-Fi restored. All earlier downloads are unchanged. Four new exports were kept in Downloads/Downwind (`720p` (2), (3), (4) and `144p` (2)). Local evidence is in `.native-work/sandbox-e25/`.
