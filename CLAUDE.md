# CLAUDE.md

Project rules, approval gates and efficiency expectations live in AGENTS.md and apply in full:

@AGENTS.md

This file adds codebase orientation only. Start milestone work from [docs/STATUS.md](docs/STATUS.md) (it holds only the current checkpoint; earlier ones are in [docs/STATUS_HISTORY.md](docs/STATUS_HISTORY.md)) and the open items in [docs/BACKLOG.md](docs/BACKLOG.md), the authoritative register of issues. The repository is the single source of truth ([rules](AGENTS.md#source-of-truth)). The [documentation map](docs/README.md) lists the rest.

## What the app is right now

Downwind is now a public, on-device YouTube downloader for Android (Kotlin, Compose, single `:app` module, `me.ditom.downwind`, minSdk 29, compile/target 37, `arm64-v8a`). Its second public Alpha, `26.0c.18-alpha.1` (the first with in-app updates), was published as a GitHub pre-release on December 24, 2026; it is still early software: the `release` build (unsigned, app-wide R8) holds the download flow, a Compose shell with Home, a Downloads center (Queue and History), an Extras panel with Settings (six categories) and About, and Simple, Advanced and Full experience profiles ([design system](docs/DESIGN_SYSTEM.md)). It accepts single public video links typed, pasted or shared from another app, queues them (one at a time by default, two by preference) with a download history and keeps them running in a foreground service. The UI is the completed E30 UI/UX foundation (AeroFlow identity), not a final design; further refinement is incremental and owner-led, and other platforms are later work ([project decisions](AGENTS.md#scope-and-project-decisions)). `internal` is the same build signed with the debug key for test devices. The ordinary debug launcher shows a placeholder greeting. Open release blockers are in [docs/RELEASE_ENGINE.md](docs/RELEASE_ENGINE.md#open-blockers).

## Source layout

Source sets are swapped by Gradle properties in [app/build.gradle.kts](app/build.gradle.kts):

| Path | Contents |
| --- | --- |
| `app/src/main/java/.../download/` | `DownloadManager` (queue owner, up to the limit of running jobs, start and stop rules), `DownloadQueue`, `DownloadHistory`, `DownloadJournal` (persisted jobs, retention rules, publication recovery), `RetainedJob` (wires a journaled job into the coordinator), `DownloadCoordinator` (one job's stages, outcomes, cancellation), `DownloadPlan` (Progressive / Merge / SaveAudio / ExtractAudio) and `TransferRate`. |
| `app/src/main/java/.../` | `MainActivity` (applies the app text size), `LaunchRequests` (share and notification intents, taken once), `AppPreferences` (the only backed-up data) and its value types `Appearance` and `Preferences`. |
| `.../transfer/` | `ProgressiveTransfer` (staged HTTP writes, progress, validation), `OperationDeadline`, `ReleaseFetch` (guarded GitHub release download, used by both updaters). |
| `.../media/` | `MediaPostprocessor` (FFmpeg merge/extract plus FFprobe checks), `NativeMediaTools` (runs `libffmpeg.so`/`libffprobe.so` from `nativeLibraryDir` as child processes). |
| `.../storage/` | `MediaStaging` (private job dirs), `MediaPublisher` (pending MediaStore.Downloads entry, then verify and commit), `PublicationName`, `MediaStorePublications` (checks and removes only a job's own entries), `SpaceLedger` (free space promised to the running jobs). |
| `.../thumbnails/` | Generic bounded thumbnail store (`ThumbnailStore`, policy, failure tracker, disk cache, Android fetch and decode). Shown on Home and in the review sheet. |
| `.../ui/theme/` | AeroFlow design tokens and theme: `Palette` (Light, Dark, OLED, status colours), `Accent` (seeds, precedence, derived roles), `ColorMath` (pure contrast maths), `Tokens`, `Motion`, `Typography`, `DownwindTheme`. `Appearance.kt` holds the appearance preferences. `Typography.kt` loads the bundled Manrope font (`res/font`). |
| `app/src/standard/kotlin/` | `DownwindContent` for ordinary debug (placeholder UI). |
| `app/src/engine/` | Shared by every build type: `engine/PythonRuntime` (JNI holder) and `PythonEngine` (embedded CPython + yt-dlp), `ChallengeRuntime` with `SandboxRuntime` (AndroidX JavaScriptSandbox, [docs/JAVASCRIPT_SANDBOX.md](docs/JAVASCRIPT_SANDBOX.md)), `YouTubeEngine` (listing, download, engine updates), `SharedLink` (the one link recognizer for paste and share), `LookupGate`, `EngineGeneration`, `presentation/` (profile, format preference, status, tab, start screen, update-check timing, tip, motion, queue-action, History-group, license-notice, support and diagnostic-report rules, no Compose), engine release download, signature check and storage ([docs/ENGINE_UPDATES.md](docs/ENGINE_UPDATES.md)), `background/` (`Downloads` holder, `EngineJobRunner`, `DownloadService` foreground service, status text), player admission and the result protocol (package `probe`), and the extraction scripts, pinned yt-dlp key and reviewed reference-player catalog in `assets/`. |
| `app/src/engine/.../appupdate/`, `app/src/release/.../appupdate/` | [App updates](docs/ARCHITECTURE.md#app-updates): the pure rules (feed, manifest, discovery, APK checks, session recovery) in `engine`; controller, verifier, `PackageInstaller` session and receiver in `release`. |
| `app/src/release/` | The `release` and `internal` build types: shell (`DownwindContent`), `Shell`/`Home`/`Library`/`Engine` view models, screens in `ui/` (Queue, History, About, Privacy, Licenses and the Support & Diagnostics page among them; `SupportSources.kt` holds the only Android reads and the one reduction of stored jobs for support; `DocumentLinks` holds the only external document links), reusable parts in `ui/components/` (dock pieces, segmented control, branch tree, accent picker, surfaces, haptics, `Appear`, `Selection`, `Thumbnail`, `ListParts` for row chips, buttons and menus) and the `ReviewSheet`, strings, icons and manifest (INTERNET, network state, foreground service, notifications, wake lock, one service, `text/plain` share target). |
| `app/src/debug/` | Probes and the former runtime: `probe/*` (`PythonProbe`, isolation probe, `PythonProbeActivity` launcher, `IsolatedEvaluator` and V8 bridge bound by native symbols, `IsolatedRuntime`), `metadata_preflight.py`. Debug manifest adds the probe launcher, the isolation and evaluator services and the same permissions as release. |
| `app/src/test/` | JVM unit tests. `app/src/androidTest/` holds device tests (transfer, coordinator, postprocessing, publication, multistream, sandbox and V8 qualification). |
| `tools/native-probe/` | `Prepare-Probe.ps1` (called by Gradle to stage native libs and assets; `-Production` omits probes and fixtures), Python engine scripts (`downwind_media.py` is the production transfer entry, `downwind_transfer_fixture.py` debug-only), JNI and C bridges, fixture generators. |
| `branding/source/`, `tools/branding/` | The untouched original logos (never packaged in the APK) and the Pillow script that derives the launcher and Extras resources ([how](tools/branding/README.md)). |
| `tools/native-build/` | Native engine build scripts (FFmpeg, QuickJS, OpenSSL, Node/V8 for Android), patches, ELF/ABI checks. CI ([build-native-engines.yml](.github/workflows/build-native-engines.yml)) runs these only by manual `workflow_dispatch`. |
| `tools/diagnostics/` | Python fixture and assessment scripts, `check_release_apk.py`, `check_dependency_checksums.py`, `check_native_api_level.py` and `check_listing_rules.py` (offline listing rules; Python 3.11+). |
| `tools/build-inputs/` | `manifest.json` (every build input outside Git, with SHA-256 and provenance) and `build_inputs.py` (verify, scan, sanitize, backup, pack, check and restore; tests beside it; `backup` writes new or changed approved inputs as ZIPs to the synchronized Drive folder, only on the owner's request) and the optional `Protect-Archives.ps1` (GnuPG; the owner types the passphrase, never you). Explained in [docs/BUILD_INPUTS.md](docs/BUILD_INPUTS.md). |
| `docs/` | Core docs (REQUIREMENTS, ARCHITECTURE, ROADMAP, TESTING, STATUS, BACKLOG, BUILD_INPUTS) plus one evidence document per phase. Read only the section you need. |

Profile behaviour (Simple, Advanced, Full) comes only from `presentation/ExperienceRules.kt` and follows the [profile philosophy](docs/DESIGN_SYSTEM.md#experience-profile-philosophy); screens do not branch on the profile.

Keep this separation: engine code and output parsing stay out of Compose, and Android storage APIs stay out of engine code.

## Build variants and flags

| Gradle property | Effect |
| --- | --- |
| (none) | Ordinary debug: the standard UI plus the engine and the debug probe stack (Python, FFmpeg, QuickJS-NG evaluator, OpenSSL). `release` and `internal` package the engine with no JavaScript engine of its own, probes or fixtures; challenges run in JavaScriptSandbox. |
| `-PdownwindV8DeviceProbe=true` | Adds experimental XT-VM build #10 `libnode.so` and the V8 fixtures to debug (needed for engine, recovery and V8 device tests). Builds into `app/build/v8-device/` so ordinary APKs never retain V8 bytes. |
| `-PdownwindEvaluatorDiagnostics=true` | Allocation diagnostics build in `app/build/ejs-diagnostics/`. |
| `-PdownwindActualPlayerReplay=true`, `-PdownwindReviewedPlayerReplay=<path>` | Adds private replay fixtures under `.native-work` to androidTest assets. The path must stay inside `.native-work`. |

**Every APK build depends on local, untracked inputs.** The `prepare*PythonProbe` tasks (and `prepareDebugV8DeviceProbe`) read pinned archives, wheels and fixtures from `.native-work/` (gitignored), the NDK `28.2.13676358` Windows toolchain, and `pwsh.exe`. A fresh clone cannot build an APK without them. [docs/BUILD_INPUTS.md](docs/BUILD_INPUTS.md) lists them, and `python tools/build-inputs/build_inputs.py verify --scope release` checks them. Pinned versions are named in `app/build.gradle.kts`: Python 3.14.10, FFmpeg 8.1.4, QuickJS-NG 0.18.0, OpenSSL 3.5.10, yt-dlp 2026.11.23, yt_dlp_ejs 0.8.0 and certifi 2026.11.20. Do not change these pins without the verification AGENTS.md requires.

Native executables ship as `lib*.so` with legacy (extracted) JNI packaging because Android blocks execution from writable app directories. Keep that packaging in place.

Gradle verifies every dependency ([gradle/verification-metadata.xml](gradle/verification-metadata.xml)). A new or changed dependency fails the build until the metadata is regenerated and reviewed ([procedure](docs/RELEASE_ENGINE.md#dependency-verification)).

## Commands (PowerShell, repo root)

Run Gradle with -q --console=plain.

```powershell
.\gradlew.bat :app:testDebugUnitTest                  # JVM tests
.\gradlew.bat :app:assembleDebug :app:lintDebug
.\gradlew.bat :app:assembleRelease :app:lintRelease   # unsigned; needs the local engine inputs
.\gradlew.bat :app:testDebugUnitTest --tests me.ditom.downwind.ProgressiveTransferTest   # single test class
.\gradlew.bat :app:assembleInternal                                                   # release signed with the debug key
# Single device test (app + test APKs installed, device awake):
adb shell am instrument -w -r -e class me.ditom.downwind.MultistreamDownloadDeviceTest me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner
```

Configuration cache is on. The primary test device is an Infinix X6837 (API 33, ARM64, 4 KiB pages). The phase docs record restoring the owner's original APKs and settings after device runs; do the same and record it. Some runs need [owner approval](AGENTS.md#owner-approval) first.

## Gotchas

- `.native-work/` holds private captures, fixtures and engine artifacts. Never commit or quote its contents, full media URLs or player bytes. It is a working folder, never the only record of anything important. Do not move, delete or upload anything in it without approval; third-party player code and private replay fixtures never leave the machine ([restricted material](docs/BUILD_INPUTS.md#restricted-material)).
- `ExampleUnitTest`/`ExampleInstrumentedTest` are template leftovers, not coverage.
- Native code calls `evaluate` and `poll` by name. R8 once removed both without failing the build; run [check_release_apk.py](tools/diagnostics/check_release_apk.py) after changing keep rules, the JNI bridge or R8 settings. Tests run on debug and do not see R8 failures.
- Revoking a runtime permission kills the app process, including an instrumented one. Restore permissions after `am instrument`, not inside a test.
- The Infinix vendor freezer freezes an instrumented process with the screen off even while `DownloadService` is in the foreground. `BackgroundDownloadDeviceTest`'s screen-off case is opt-in (`-e backgroundScreenOff true`). Turning the screen off locks the device with the owner's password.
