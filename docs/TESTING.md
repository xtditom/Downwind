# Testing guide

## Baseline and toolchain

The owner previously verified that commit `34a7256` compiled and that the debug APK installed and launched on an Infinix Hot 40 Pro (X6837), Android 13 (API 33), `arm64-v8a` with 4 KB memory pages. Phase 1.1 inspected the checkout and existing APK. A fresh build, test run and device launch were outside this documentation checkpoint.

| Item | Baseline |
| --- | --- |
| Android SDK | Compile and target API 37, minimum API 29. Local SDK platform `android-37.0` revision 2, Build Tools 36.0.0 and Platform Tools 37.0.3 were present. |
| Build tools | Gradle Wrapper 9.6.0 and Android Gradle Plugin 9.5.3. Kotlin and the Kotlin Compose plugin are 2.2.10. Foojay toolchain resolver is 1.0.0. |
| Java | JDK 25 for the Gradle daemon. Java 11 source and target compatibility in the app module. The daemon runs Gradle, while the app compile options control its Java code. |
| Compose | BOM 2026.02.01. Its cached version list declares Material 3 at 1.4.0 and the Compose UI libraries and UI test/tooling artifacts used here at 1.10.4. |
| Other direct dependencies | Activity Compose 1.8.0, Core KTX 1.10.1, Lifecycle Runtime KTX 2.6.1, JUnit 4.13.2, AndroidX Test JUnit 1.1.5 and Espresso Core 3.5.1. |

Use the repository's Wrapper and version catalog as the build configuration. The existing tests cover template arithmetic and the application package name. The inspected debug APK includes an AndroidX graphics library for four ABIs, which is expected from the current unfiltered debug configuration. Verify the ABI list independently for release artifacts.

## Build and unit checks

From the repository root in PowerShell, with the configured SDK and Gradle daemon JDK available:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:assembleInternal :app:lintInternal   # internal test build
```

The offline transport checks (`downwind_https_checks.py`, including redirects) run on the device through `HttpsTransferDeviceTest#offlineTransportPolicy`. `BackgroundDownloadDeviceTest` exercises the foreground service with paced offline fixtures and keeps its activity visible, because the Infinix freezer can hang a hidden instrumented process; its screen-off case is opt-in with `-e backgroundScreenOff true` because the Infinix freezer hangs instrumented processes with the screen off. Verify background behavior of a real job through the internal build.

**Queue and history.** `DownloadQueueTest` (JVM) covers queue order, the manager's start and stop rules and the speed estimate. `DownloadQueueDeviceTest` runs the real queue, merge, publication and history with offline fixtures from [FixtureQueue](../app/src/androidTest/java/me/ditom/downwind/FixtureQueue.kt). Its process-death case is opt-in: run `#processDeath` with `-e queuePhase kill` (reports "Process crashed"), then `#recoveryAfterProcessDeath` with `-e queuePhase verify`.

**Download recovery.** `DownloadJournalTest` (JVM) covers the journal, retention rules and publication recovery. The offline transport checks include the resumable writer (`ResumableChecks`). `DownloadRecoveryDeviceTest` runs in the V8 debug build. Its interruption, cancellation, changed-source and seeded publication cases run by default.

Process death is a two-step, opt-in run. The first step kills the instrumented process at a chosen point; the second recovers the job and resumes it:

```powershell
foreach ($p in 'kill-transfer','kill-processing','kill-publishing') {
  adb shell am instrument -w -e recoveryPhase $p -e class me.ditom.downwind.DownloadRecoveryDeviceTest#processDeath me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner        # reports "Process crashed"
  adb shell am instrument -w -e recoveryPhase verify -e class me.ditom.downwind.DownloadRecoveryDeviceTest#recoveryAfterProcessDeath me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner
}
```

**JavaScript runtime.** `SandboxQualificationTest` runs in the V8 debug build and covers the sandbox contract, isolation, timeout, cancellation, heap limit and parity with the former worker. Rerun it after changing the runtime or the library; check a live listing after an EJS change. [Commands and fixtures](JAVASCRIPT_SANDBOX.md#reproduce)

`tools/native-build/Test-ApkAlignment.ps1 <apk>` is a static 16 KB check: zipalign plus ELF LOAD alignment, including extension modules under `assets/`. `tools/diagnostics/check_release_apk.py` checks a release APK for debug-only content, other ABIs and the JNI members that R8 can remove. Run both on release candidates, then exercise the release APK itself on a device: unit and instrumented tests run against debug and do not see R8 failures.

Add focused unit tests as behavior is introduced. Cover supported URLs, state transitions, real and unknown progress, output naming, duplicate starts, cancellation and failures during file publication. Use controlled inputs and test doubles in unit tests. Test engine output parsing with redacted samples from real runs.

## Device verification

Connect an authorized test device and run:

```powershell
adb devices
adb shell getprop ro.build.version.sdk
adb shell getprop ro.product.cpu.abi
adb shell getconf PAGE_SIZE
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n me.ditom.downwind/.MainActivity
.\gradlew.bat :app:connectedDebugAndroidTest
```

Use the primary Infinix for physical-device smoke tests and real engine runs. Use an API 29 device or compatible emulator for minimum-version behavior. For the 16 KB release requirement, inspect packaged native binaries and applicable APK ZIP alignment, confirm a page size of `16384`, then install and run the end-to-end engine flow in an `arm64-v8a` 16 KB environment. [Android 16 KB verification](https://developer.android.com/guide/practices/page-sizes)

**Realme C25s (ColorOS).** The shell cannot grant runtime permissions or write secure settings, so `BackgroundDownloadDeviceTest` and ingress throttling do not work there. The phone has a PIN: turn the screen off only for a job that is already running. [Results](DOWNLOAD_CAPABILITIES.md#realme-c25s-qualification)

## Regression and release checks

- Keep the automated suite independent of YouTube availability. Run real end-to-end smoke tests with authorized test media. After each engine update, verify extraction, stream handling, output playback and cleanup on the device.
- Test failure and recovery cases when the feature exists, including invalid URLs, network loss, cancellation, duplicate starts, low storage, process interruption and an inaccessible export. Check that no partial export appears as a finished download.
- For release candidates, test clean install and upgrade from the preceding signed build where one exists. Check manifest permissions, backup settings, supported ABIs, signer identity and the full flow with release optimizations enabled.
- Record commit, build variant, artifact hash, device model, Android API level, ABI, page size, engine versions and results. Measure APK and installed size separately, time cold startup and record memory at idle and during a representative job. Use repeatable conditions and redact private links, device identifiers and sensitive logs.
