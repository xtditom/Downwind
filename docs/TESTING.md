# Testing guide

## Baseline and toolchain

The primary test device is an Infinix Hot 40 Pro (X6837), Android 13 (API 33), `arm64-v8a`, 4 KB memory pages. A Realme C25s (Android 13) was the second device in 1.2E.27.

| Item | Baseline |
| --- | --- |
| Android SDK | Compile and target API 37, minimum API 29. Local SDK platform `android-37.0` revision 2, Build Tools 36.0.0 and Platform Tools 37.0.3 were present. |
| Build tools | Gradle Wrapper 9.6.0 and Android Gradle Plugin 9.5.3. Kotlin and the Kotlin Compose plugin are 2.2.10. Foojay toolchain resolver is 1.0.0. |
| Java | JDK 25 for the Gradle daemon. Java 11 source and target compatibility in the app module. The daemon runs Gradle, while the app compile options control its Java code. |
| Compose | BOM 2026.02.01. Its cached version list declares Material 3 at 1.4.0 and the Compose UI libraries and UI test/tooling artifacts used here at 1.10.4. |
| Other direct dependencies | Activity Compose 1.8.0, Core KTX 1.10.1, Lifecycle Runtime KTX 2.6.1, JUnit 4.13.2, AndroidX Test JUnit 1.1.5, Espresso Core 3.5.1 and AndroidX JavaScriptEngine 1.1.1. |

Use the repository's Wrapper and version catalog as the build configuration. Verify the ABI list independently for release artifacts.

APK builds also need pinned, untracked inputs under `.native-work/` and the NDK Windows toolchain; a fresh clone cannot build them ([blocker](RELEASE_ENGINE.md#open-blockers)). JVM tests run through the debug build type.

- Run Gradle from PowerShell. From Git Bash, probe preparation picks up GNU `tar`, which cannot open drive-letter paths.
- If a build fails because `jlink.exe` is missing from an editor extension's runtime, a daemon holds a stale JDK path. Set `JAVA_HOME` to Android Studio's bundled JDK and add `--no-daemon --no-configuration-cache`.

## Build and unit checks

From the repository root in PowerShell, with the configured SDK and Gradle daemon JDK available:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:assembleInternal :app:lintInternal   # internal test build
```

Before building on a new machine, restore and check the untracked inputs: `python tools/build-inputs/build_inputs.py verify --scope release` ([build inputs](BUILD_INPUTS.md)). The tool's own tests run from `tools/build-inputs` with `python -m unittest test_build_inputs` (temporary folders only, no `.native-work`; 59 tests, including the restore-loop, disk-space, interruption and unsafe-path regressions and the ZIP backup workflow). The optional `tools/build-inputs/Protect-Archives.ps1` is checked by parsing it and by its Plan mode; its Encrypt and Decrypt modes need the owner's passphrase and are not part of any automated check. To back up the inputs, run `python tools/build-inputs/build_inputs.py backup --dry-run` and then `backup` ([how](BUILD_INPUTS.md#backup-to-google-drive)). Scripts and unit tests here are Python 3.10 or later and standard library only.

The offline transport checks (`downwind_https_checks.py`, including redirects) run on the device through `HttpsTransferDeviceTest#offlineTransportPolicy`. `BackgroundDownloadDeviceTest` exercises the foreground service with paced offline fixtures and keeps its activity visible, because the Infinix freezer can hang a hidden instrumented process; its screen-off case is opt-in with `-e backgroundScreenOff true` because the Infinix freezer hangs instrumented processes with the screen off. Verify background behavior of a real job through the internal build.

**Queue and history.** `DownloadQueueTest` (JVM) covers queue order, the manager's start and stop rules and the speed estimate. `DownloadQueueDeviceTest` runs the real queue, merge, publication and history with offline fixtures from [FixtureQueue](../app/src/androidTest/java/me/ditom/downwind/FixtureQueue.kt). Its process-death case is opt-in: run `#processDeath` with `-e queuePhase kill` (reports "Process crashed"), then `#recoveryAfterProcessDeath` with `-e queuePhase verify`.

**Intake and shell.** `IntakeTest` (JVM) covers link extraction, the replace rule, stale lookups, the engine-generation guard and theme parsing. `ExperienceTest` (JVM) covers the [presentation rules](DESIGN_SYSTEM.md): profile visibility, quality names, grouping, preselection, status states, the default tab, tips and motion. `IntakeDeviceTest` covers real share intents and the stored theme. The release screens have no automated UI test, because instrumented tests run against debug. Check them through the `internal` build: the welcome screen, dock, Extras, Settings, About, both Downloads tabs, a profile switch during a download, Back, rotation, process death, shares cold and running (`am start -a android.intent.action.SEND -t text/plain -p me.ditom.downwind --es android.intent.extra.TEXT ...`), a share from the YouTube app, Paste and both notification taps. `uiautomator` clips bounds at the Infinix's bottom gesture inset, so dock items look shorter in a dump than on screen.

The welcome screen appears only while no profile is stored, and clearing app data is the only way back to it. Take any screenshots of it before choosing.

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

**Leave the device as it was.** Before installing, save the installed app and test APKs with their SHA-256 and note any setting you will change. Afterwards reinstall them, compare the hashes, restore settings and permissions, remove the app data the run created, leave earlier files in `Downloads/Downwind` alone and list new test exports in the checkpoint.

**Owner's installation.** When the installed build holds the owner's data and cannot be backed up (`internal` is not debuggable), upgrade it in place with `adb install -r` only with approval: record queue, history, settings and the `Downloads/Downwind` listing first, remove only the entries the run created, through the app, and do not run instrumented tests, which would replace it with the debug build.

**In-place upgrade check (1.2E.30C).** Before `adb install -r`, pull the installed `base.apk` (`adb shell pm path me.ditom.downwind`, `adb pull`) and compare `apksigner verify --print-certs` of it and of the new APK (`<sdk>\build-tools\36.0.0\apksigner.bat`); install only when the signer digests match. Both `internal` builds are signed with the debug key. Never uninstall, clear data or force-stop while a download is active (`adb shell dumpsys activity services me.ditom.downwind` must show nothing). In Git Bash set `MSYS_NO_PATHCONV=1`, or `adb shell` paths such as `/sdcard/...` are rewritten.

**Measurements (1.2E.30C method).** Take them before and after a change under the same conditions: phone unlocked and awake, USB powered, same font scale, density and animation scales (record them), the app idle, no queue. Cold start: `am force-stop`, then `am start -W -n me.ditom.downwind/.MainActivity` ten times, median and range of `TotalTime`. Warm start: Home, then `am start -W` again. Memory: `dumpsys meminfo me.ditom.downwind` total PSS on Home after settling, and during one short download. Frames: `dumpsys gfxinfo me.ditom.downwind reset`, then a fixed Home, Downloads, History scroll and Extras sequence, then `dumpsys gfxinfo` (janky frames, percentiles). Installed size: `du -sk` of the code directory (`oat` is not readable). Measure only after an installed build has settled: the first ten cold starts after `adb install -r` took a median of 407 ms against 252 ms for the same build minutes later, so compare like with like (the same state before and after, or both settled). These are single-device figures without a macrobenchmark and are affected by the vendor freezer and thermal state; state that with every number.

**UI automation on the owner's phone (1.2E.30C).** Drive and read the app with `adb shell uiautomator dump` (tap by text or content description), `input swipe`, `input keyevent` and `adb exec-out screencap -p`. To catch a transition mid-way, set `settings put global animator_duration_scale 8`, capture, then restore it to 1. Check that the app is the top resumed activity (`dumpsys activity activities`) before every tap and capture, because a stray Back leaves it and the screenshots then show the owner's launcher. **Live checks on the owner's phone** use only the approved sample video (`jNQXAC9IVRw`, lowest quality). To watch a download in progress, throttle it with `settings put global ingress_rate_limit_bytes_per_second 20000` and restore it to `-1` afterwards. The first download raises the system notification prompt; decline it, because granting it changes the owner's installation (restore with `pm revoke` and `pm clear-permission-flags`, only when no download runs, since revoking ends the process). Never clear the profile or data to see the Welcome screen: it appears only without a stored profile, so it is covered by JVM tests, or by a separate non-owner installation. Remove the run's History entries through the app afterwards. For frame figures use `dumpsys gfxinfo <package> reset` before one interaction and read it after, one interaction at a time (the screen runs at 120 Hz, so the janky deadline is about 8 ms); a whole-pass total hides a single slow screen. `dumpsys gfxinfo <package> framestats` splits a frame into UI-thread, render and GPU time. Check keyboard focus containment by sending `KEYCODE_TAB` repeatedly and reading the focused node from the dump. With the keyboard open the dock is hidden by design: press Back once to close it before looking for the dock.

**Stage 4 additions (1.2E.30C).** Check the theme with `adb shell cmd uimode night no` and restore `yes` (read the original with `cmd uimode night` first). The File missing state can be produced by deleting the run's own export with `adb shell rm` (the History row then shows the chip and disables Open and Share; remove only that run's entries afterwards). `uiautomator dump` shows the middle dot of a label as a replacement character, so tap such rows by coordinates or by another text. The owner may use the app between sessions: list History before the run and remove only entries the run created. A throttle of 40,000 B/s or less still made the metadata lookup time out and the job end as Interrupted (Resume works); about 100,000 B/s slows the lookup a lot too.

**Stage 5A additions (1.2E.30C).** *Memory:* compare builds only after `cmd package compile -m speed -f me.ditom.downwind` on each, alternating A, B, A, B, five runs each (force-stop only with no download, start, wait 20 s, `dumpsys meminfo`); the first run after an install reads 3 to 4 MB high, and an uncompiled install reads higher still. *First-open frames:* Android's dexopt state dominates; `cmd package compile -m speed -f` makes runs comparable (without it, the first Extras open is about 5 % janky, with it under 1 %), and it cannot be undone from `adb shell` (`compile --reset` needs the system user; a fresh install does). *Frame counts:* use raw `input tap` after `dumpsys gfxinfo <package> reset` and read `framestats`; every `uiautomator dump` between taps adds frames, so counts taken through the dump-based helper are inflated. *Waiting and reorder:* pause does not block the queue, so a Waiting row needs one running job plus a queued one; a throttle at or below 40,000 B/s ends the running job as Interrupted ("Queue stopped") and Start queue resumes it. *Appearance screens:* the Settings preview contains a mini dock with the same labels, so tap the real dock only from a screen without the preview. A leftover single space in the link field shows a Clear link button. *Notification prompt:* if it was declined during a run, `pm clear-permission-flags <package> android.permission.POST_NOTIFICATIONS user-set user-fixed` (with no download running) returns it to not asked. *Not available here:* an emulator (the APK is arm64-only and the host is x86) and the Realme.

**Stage 5B additions (1.2E.30C).** *Bounds from `uiautomator`:* it clips every node of every window 108 px short of the screen edge (also horizontally in landscape), so a bottom element looks about 108 px too short; check real touch areas by tapping and sizes in screenshots. *Welcome:* with the owner's authorization, `pm clear me.ditom.downwind` (no download running) shows it on a real first launch; afterwards restore profile, theme and tips through Extras and Settings. Clearing resets the notification permission flags. *Offline thumbnails:* clear only the cache from Settings, Apps, Downwind, Storage & cache, Clear cache (the right-hand button; the left one clears data), force-stop (no download), `cmd connectivity airplane-mode enable`, open History for the placeholder, `airplane-mode disable`, wait until the network is validated, then recompose the row after the per-item wait (30 s, then 2 and 10 minutes); repeated failures also pause the store until the app returns to the foreground. After several attempts in a short time the thumbnail stayed a placeholder for minutes and loaded after leaving and re-entering the app, so allow for that. `ping` is not a reliable connectivity test on this network. *Persistence repro:* an entry survived ten force-stop cycles and `adb install -r -d` of the Stage 3, 4, 5A and 5B builds in turn; a count of `Open:` nodes on the History tab is enough. Auto-rotate: set `accelerometer_rotation 0` and `user_rotation 1` for landscape, then `user_rotation 0` and `accelerometer_rotation 1`; read `mCurrentRotation` in `dumpsys window` to confirm the screen is upright again.

**Branding assets.** The launcher icon and Extras logo are generated, not drawn: see [tools/branding](../tools/branding/README.md). After regenerating, compare the digests with `outputs.sha256` and view the launcher icon under circle, squircle, rounded-square and teardrop masks.

**Infinix pitfalls.**
- The vendor freezer freezes an app with no visible activity within seconds, so an instrumented run hangs without an error. Keep an activity in front and put a time limit on the command.
- It also freezes an instrumented process with the screen off. Check screen-off behavior with the `internal` build through the app.
- Turning the screen off locks the phone with the owner's passcode and stops UI automation. Start the job first and ask the owner to unlock.
- Revoking a runtime permission kills the app process, so restore permissions after `am instrument`, not inside a test.
- To slow a transfer for a test, set the global setting `ingress_rate_limit_bytes_per_second` after the listing and restore it to `-1`. Too low a value makes a lookup time out or a transfer miss its deadline; the job is then Interrupted with its data kept, and Resume continues it.

Live runs need [approval](../AGENTS.md#owner-approval) and authorized media; the videos used so far are named in the evidence documents.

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

`connectedDebugAndroidTest` uninstalls the app when it finishes, which deletes its data. On a device whose data matters, install both APKs and run `am instrument` instead.

Use the primary Infinix for physical-device smoke tests and real engine runs. Use an API 29 device or compatible emulator for minimum-version behavior. For the 16 KB release requirement, inspect packaged native binaries and applicable APK ZIP alignment, confirm a page size of `16384`, then install and run the end-to-end engine flow in an `arm64-v8a` 16 KB environment. [Android 16 KB verification](https://developer.android.com/guide/practices/page-sizes)

**Realme C25s (ColorOS).** The shell cannot grant runtime permissions or write secure settings, so `BackgroundDownloadDeviceTest` and ingress throttling do not work there. The phone has a PIN: turn the screen off only for a job that is already running. [Results](DOWNLOAD_CAPABILITIES.md#realme-c25s-qualification)

**Settings redesign additions.** A locked Infinix (the owner's password; never entered) cannot be driven: unlock it, keep it awake (`svc power stayon true`, restored to `false` afterwards) and run the walk-through in one sitting. In the Custom accent dialog the hex field takes focus and opens the keyboard, so arrow keys move its cursor; send Tab (`keyevent 61`) to reach the hue strip, then Left and Right (21, 22) move the hue. A page opened from the directory needs one Back to reach the directory; count presses, or the app closes. *Unit tests* of the preference resets use an in-memory `SharedPreferences` (a ten-line fake in [SettingsRedesignTest](../app/src/test/java/me/ditom/downwind/SettingsRedesignTest.kt)) seeded with a non-default value in every key, so isolation is proven rather than assumed; navigation (`SettingsNav`) and the density tokens are pure and tested the same way. The release-only Compose code has no JVM test, so its behaviour is checked on the device. *On the Infinix* (gestures): a swipe that starts in the bottom 80 px (landscape) or the bottom edge is the Home gesture and leaves the app, so scroll from the middle; `input keyevent 4` is the system Back and goes through the app's `BackHandler`, and one press too many leaves the app (tapping "Settings" on the launcher then opens Android's own Settings, which is harmless but easy to do). Rotate with `settings put system user_rotation 1` and restore `0` (the launcher is portrait-only, so a launch from it returns to portrait; set the rotation again after relaunching). Font scale is `settings put system font_scale 1.5`; read the owner's value first (0.85 on the owner's phone). `uiautomator dump` reports the merged node of a selectable tile (not its label) as `selected`, so read the selected state from a screenshot or from the node bounds. Pull the owner's `base.apk` before `adb install -r`, and set the owner's theme and density back through the UI afterwards (the app is not debuggable, so `run-as` cannot read or restore its preferences).

## Regression and release checks

- Keep the automated suite independent of YouTube availability. Run real end-to-end smoke tests with authorized test media. After each engine update, verify extraction, stream handling, output playback and cleanup on the device.
- Test failure and recovery cases when the feature exists, including invalid URLs, network loss, cancellation, duplicate starts, low storage, process interruption and an inaccessible export. Check that no partial export appears as a finished download.
- For release candidates, test clean install and upgrade from the preceding signed build where one exists. Check manifest permissions, backup settings, supported ABIs, signer identity and the full flow with release optimizations enabled.
- Record commit, build variant, artifact hash, device model, Android API level, ABI, page size, engine versions and results. Measure APK and installed size separately, time cold startup and record memory at idle and during a representative job. Use repeatable conditions and redact private links, device identifiers and sensitive logs.

**Closure run (1.2E.30C Stage 5C).** The final check on a committed tree is one Gradle call (`:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:assembleInternal :app:lintDebug :app:lintRelease :app:lintInternal`, with the Android Studio JBR and `--no-daemon` if the daemon's JDK is stale), then `check_release_apk.py` and `Test-ApkAlignment.ps1` on `release` and `internal`, `aapt2 dump permissions` (seven matches of `uses-permission`), and a scan of `git ls-files` for screenshots, APKs, logs and device records. Parse test counts from `app/build/test-results` and lint counts from `app/build/reports/lint-results-*.xml`.

**Status Center and Extras refinement.** The status rules are pure (`presentation/StatusReport.kt`) and covered by `StatusReportTest`; the Compose and connectivity parts are checked on a device. Drive network changes with `adb shell svc wifi disable` and `enable` over USB (never over Wi-Fi adb) and read the popup with `uiautomator dump` without tapping: rows, the Home icon's description (`Status: …`) and the Review issues button change by themselves. The Infinix has no working mobile data (`dumpsys connectivity` shows only the IMS connection), so turning Wi-Fi off gives No connection, not Mobile data. Check Back and outside-tap dismissal with `KEYCODE_BACK` and a tap outside the popup. Save the installed `base.apk` and its SHA-256 first, set the theme and profile back through Extras, and reinstall the original with `adb install -r -d`.
