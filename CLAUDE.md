# CLAUDE.md

Project rules, approval gates and efficiency expectations live in AGENTS.md and apply in full:

@AGENTS.md

This file adds codebase orientation only. Start milestone work from [docs/STATUS.md](docs/STATUS.md) (it holds only the current checkpoint; earlier ones are in [docs/STATUS_HISTORY.md](docs/STATUS_HISTORY.md)).

## What the app is right now

Downwind is now a public, on-device YouTube downloader for Android (Kotlin, Compose, single `:app` module, `me.ditom.downwind`, minSdk 29, compile/target 37, `arm64-v8a`). It is a prototype: the ordinary launcher still shows a placeholder greeting. The working download flow exists only in an opt-in internal debug build, and it admits only the single approved reference URL (`PythonProbe.REFERENCE_URL`).

## Source layout

Source sets are swapped by Gradle properties in [app/build.gradle.kts](app/build.gradle.kts):

| Path | Contents |
| --- | --- |
| `app/src/main/java/.../download/` | `DownloadCoordinator` (single active job, stages, outcomes, cancellation) and `DownloadPlan` (Progressive / Merge / SaveAudio / ExtractAudio). |
| `.../transfer/` | `ProgressiveTransfer` (staged HTTP writes, progress, validation), `OperationDeadline`. |
| `.../media/` | `MediaPostprocessor` (FFmpeg merge/extract plus FFprobe checks), `NativeMediaTools` (runs `libffmpeg.so`/`libffprobe.so` from `nativeLibraryDir` as child processes). |
| `.../storage/` | `MediaStaging` (private job dirs), `MediaPublisher` (pending MediaStore.Downloads entry, then verify and commit), `PublicationName`. |
| `.../ui/theme/` | Compose Material 3 theme. |
| `app/src/standard/kotlin/` | `DownwindContent` for ordinary debug and all release builds (placeholder UI). |
| `app/src/internal/kotlin/` + `internal/assets/` | Internal launcher: `DownwindDownloadViewModel`, `DownwindContent`, `engine/YouTubeEngine` (listing, download and engine updates), `internal_youtube.py`, the update compatibility check and the pinned yt-dlp release key. |
| `app/src/debug/` | Engine and probes: `engine/PythonEngine` (embedded CPython + yt-dlp), engine release download, signature check and storage ([docs/ENGINE_UPDATES.md](docs/ENGINE_UPDATES.md)), `probe/*` (isolated evaluator service, isolation probe, V8 device probe, `PythonProbeActivity` launcher), Python assets. Debug manifest adds INTERNET, two `isolatedProcess` services and the probe launcher. |
| `app/src/v8Reference/assets/` | Reviewed reference-player catalog, packaged only in V8 builds. |
| `app/src/test/` | JVM unit tests. `app/src/androidTest/` holds device tests (transfer, coordinator, postprocessing, publication, multistream, V8 qualification). |
| `tools/native-probe/` | `Prepare-Probe.ps1` (called by Gradle to stage native libs and assets), Python engine scripts, JNI and C bridges, fixture generators. |
| `tools/native-build/` | Native engine build scripts (FFmpeg, QuickJS, OpenSSL, Node/V8 for Android), patches, ELF/ABI checks. CI ([build-native-engines.yml](.github/workflows/build-native-engines.yml)) runs these only by manual `workflow_dispatch`. |
| `tools/diagnostics/` | Python fixture and assessment scripts. |
| `docs/` | Core docs (REQUIREMENTS, ARCHITECTURE, ROADMAP, TESTING, STATUS) plus one evidence document per phase. Read only the section you need. |

Keep this separation: engine code and output parsing stay out of Compose, and Android storage APIs stay out of engine code.

## Build variants and flags

| Gradle property | Effect |
| --- | --- |
| (none) | Ordinary debug: the standard UI plus the debug probe stack (Python, FFmpeg, QuickJS-NG evaluator, OpenSSL). Release always uses the standard source set and contains no probes. |
| `-PdownwindInternalDownloader=true` | Internal launcher UI and assets. Implies the V8 probe. |
| `-PdownwindV8DeviceProbe=true` | Packages experimental XT-VM build #10 `libnode.so` and the V8 probe. Builds into `app/build/v8-device/` so ordinary APKs never retain V8 bytes. |
| `-PdownwindEvaluatorDiagnostics=true` | Allocation diagnostics build in `app/build/ejs-diagnostics/`. |
| `-PdownwindActualPlayerReplay=true`, `-PdownwindReviewedPlayerReplay=<path>` | Adds private replay fixtures under `.native-work` to androidTest assets. The path must stay inside `.native-work`. |

**Debug builds depend on local, untracked inputs.** `prepareDebugPythonProbe` (and `prepareDebugV8DeviceProbe`) read pinned archives, wheels and fixtures from `.native-work/` (gitignored), the NDK `28.2.13676358` Windows toolchain, and `pwsh.exe`. A fresh clone cannot build debug without them. Release does not need them. Pinned versions are named in `app/build.gradle.kts`: Python 3.14.10, FFmpeg 8.1.4, QuickJS-NG 0.18.0, OpenSSL 3.5.10, yt-dlp 2026.11.23, yt_dlp_ejs 0.8.0 and certifi 2026.11.20. Do not change these pins without the verification AGENTS.md requires.

Native executables ship as `lib*.so` with legacy (extracted) JNI packaging because Android blocks execution from writable app directories. Keep that packaging in place.

## Commands (PowerShell, repo root)

Run Gradle with -q --console=plain.

```powershell
.\gradlew.bat :app:testDebugUnitTest                  # JVM tests
.\gradlew.bat :app:assembleDebug :app:lintDebug
.\gradlew.bat :app:assembleRelease                    # no local engine inputs required
.\gradlew.bat :app:testDebugUnitTest --tests me.ditom.downwind.ProgressiveTransferTest   # single test class
.\gradlew.bat --offline -PdownwindInternalDownloader=true :app:assembleDebug            # internal launcher
# Single device test (app + test APKs installed, device awake):
adb shell am instrument -w -r -e class me.ditom.downwind.MultistreamDownloadDeviceTest me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner
```

Configuration cache is on. The primary test device is an Infinix X6837 (API 33, ARM64, 4 KiB pages). The phase docs record restoring the owner's original APKs and settings after device runs; do the same and record it. V8 test runs, live YouTube requests and new reference-player captures each need owner approval (see STATUS "Next step").

## Gotchas

- `.native-work/` holds private captures, fixtures and engine artifacts. Never commit or quote its contents, full media URLs or player bytes.
- `ExampleUnitTest`/`ExampleInstrumentedTest` are template leftovers, not coverage.
