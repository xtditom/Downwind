# Testing guide

## Baseline and toolchain

The primary test device is an Infinix Hot 40 Pro (X6837), Android 13 (API 33), `arm64-v8a`, 4 KB memory pages. A Realme C25s (Android 13) was the second device in 1.2E.27.

Since December 24, 2026 the Infinix holds the **official signed release** for the owner's daily use. A debug-signed `internal` build cannot install over it; test with fixture copies, and uninstalling it needs the owner's approval.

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

From the repository root in PowerShell, with the configured SDK and Gradle daemon JDK available. If Gradle reports a missing `jlink.exe` from a removed JDK, set `$env:JAVA_HOME` to Android Studio's `jbr` and add `--no-daemon --no-configuration-cache`:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:assembleInternal :app:lintInternal   # internal test build
```

Before building on a new machine, restore and check the untracked inputs: `python tools/build-inputs/build_inputs.py verify --scope release` ([build inputs](BUILD_INPUTS.md)). The tool's own tests run from `tools/build-inputs` with `python -m unittest test_build_inputs` (temporary folders only, no `.native-work`; 59 tests, including the restore-loop, disk-space, interruption and unsafe-path regressions and the ZIP backup workflow). The optional `tools/build-inputs/Protect-Archives.ps1` is checked by parsing it and by its Plan mode; its Encrypt and Decrypt modes need the owner's passphrase and are not part of any automated check. To back up the inputs, run `python tools/build-inputs/build_inputs.py backup --dry-run` and then `backup` ([how](BUILD_INPUTS.md#backup-to-google-drive)). Scripts and unit tests here are Python 3.10 or later and standard library only.

The offline transport checks (`downwind_https_checks.py`, including redirects) run on the device through `HttpsTransferDeviceTest#offlineTransportPolicy`. `BackgroundDownloadDeviceTest` exercises the foreground service with paced offline fixtures and keeps its activity visible, because the Infinix freezer can hang a hidden instrumented process; its screen-off case is opt-in with `-e backgroundScreenOff true` because the Infinix freezer hangs instrumented processes with the screen off. Verify background behavior of a real job through the internal build.

**Queue and history.** `DownloadQueueTest` (JVM) covers queue order, the manager's start and stop rules and the speed estimate. `DownloadQueueDeviceTest` runs the real queue, merge, publication and history with offline fixtures from [FixtureQueue](../app/src/androidTest/java/me/ditom/downwind/FixtureQueue.kt). Its process-death case is opt-in: run `#processDeath` with `-e queuePhase kill` (reports "Process crashed"), then `#recoveryAfterProcessDeath` with `-e queuePhase verify`.

**Which sources a listing offers.** `python -I -B tools/diagnostics/check_listing_rules.py` runs the production listing script and the pinned yt-dlp on made-up responses with networking blocked, on any Python 3.11 or later (the development PC has 3.14 under `uv`; its `python` is 3.10). Run it after a change to `youtube_metadata.py` or a yt-dlp pin. It covers the choice of audio track and how each kind of refusal is reported.

**Refusals.** YouTube's refusals cannot be produced on demand and must not be provoked by bursts of requests. `check_listing_rules.py` replays them; `LookupFailureTest` and `ConcurrentDownloadsTest` (JVM) cover the codes, the kept record and the queue hold. On a phone, the latest real one is in Settings, Support & Diagnostics (the code shows in Full and in the report for every profile) and in `listing failure code=… at=…` lines of logcat, which rotate away within about an hour of heavy phone use. Successful look-ups are single observations: they do not show that refusals are gone ([VG-42](BACKLOG.md#vg--verification-gaps)). To get a failure without contacting YouTube, block the fixture copy's network (see *Checking the real UI* below). To count past look-ups after the app's lines are gone, `adb logcat -b events -d` shows one `js_sandboxed_process` start for each one that reached the sandbox.

**Which audio track a saved file holds.** Use a video whose licence allows downloading. On the PC, fetch the original and a few dubs as references with `yt-dlp --no-js-runtimes --extractor-args youtube:player_client=visionos,android_vr -f 234-<n> --fixup never`, remove their ADTS headers (`ffmpeg -c copy -bsf:a aac_adtstoasc`), and compare per-packet hashes with the pulled file (`ffprobe -show_packets -show_data_hash md5`): every packet of the matching track is present, and a dub shares only a few. Delete the downloaded media afterwards.

**Listing choices.** `ListingChoicesTest` (JVM) covers how a listing's sources become choices (frame rates, recommendation, size limit) and that a saved choice is found again only by its own name. It takes sources as plain values; reading the engine's JSON report needs Android and has no JVM test.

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

**Leave the device as it was.** Before installing, save the installed app and test APKs with their SHA-256 and note any setting you will change. Afterwards reinstall them, compare the hashes, restore settings and permissions, remove the app data the run created, leave earlier files in `Download/Downwind` alone and list new test exports in the checkpoint.

**Device tests beside the owner's installation.** A debug build with its own application ID installs next to the owner's app and has its own data, so instrumented tests can run without replacing anything. Put this in an uncommitted Gradle init script and pass `--init-script <file>` to `assembleDebug assembleDebugAndroidTest`:

```groovy
allprojects { project ->
    project.pluginManager.withPlugin('com.android.application') {
        project.extensions.getByName('androidComponents').finalizeDsl { android ->
            android.buildTypes.getByName('debug').applicationIdSuffix = '.fixture'
        }
    }
}
```

Install both APKs with `adb install -r`, run with the runner `me.ditom.downwind.fixture.test/androidx.test.runner.AndroidJUnitRunner`, then uninstall only the two `.fixture` packages. Fixtures still appear in the shared `Download/Downwind`, so compare its listing before and after. An instrumented run has no activity, so the Infinix freezer stalls it: start the fixture app's `MainActivity` a few seconds after `am instrument`. `SavedFileDeviceTest` makes external changes with shell commands through `UiAutomation` (no shell syntax: one program and its arguments). The recovery kill points are opt-in: `-e recoveryPhase kill-transfer`, `kill-processing` or `kill-publishing` on `#processDeath`, each followed by `-e recoveryPhase verify` on `#recoveryAfterProcessDeath`.

**Automated taps and notification banners.** A heads-up notification from any app lies over the top of the screen, and a UI dump of the app under it does not show it, so `adb shell input tap` there can open that other app (on December 13, 2026 a tap on the History tab opened YouTube). On the owner's phone, tap near the top only in the fixture copy; in the owner's app use the bottom dock and mid-screen swipes. If another app comes to the front, read `adb logcat -d -b events,system,main` for its `START` line before assuming the phone is in use.

**Checking the real UI without the owner's data.** The same script with `android.buildTypes.getByName('internal')` builds an `internal` copy (`assembleInternal`) that installs beside the owner's app with empty History and its own profile. To make its lookups fail without touching the phone's connection: `adb shell cmd connectivity set-chain3-enabled true`, then `cmd connectivity set-package-networking-enabled false me.ditom.downwind.fixture`; restore both afterwards and uninstall the copy.

### Interaction states with a mouse and a keyboard

**Hover needs a real pointer.** `adb shell input` cannot send hover. Mirror the phone with `scrcpy` (borderless, sized to fit the monitor, for example `--window-borderless --window-width=400 --window-height=911`), move the PC's cursor over the mirror with a small PowerShell script (`SetProcessDPIAware` then `SetCursorPos`, two short steps before the target so the window sees motion) and take the phone's own `adb exec-out screencap -p`. Map a phone point (x, y) to the window by the scale 400/1080. scrcpy forwards hover and clicks as a mouse. Stop only the scrcpy you started.

**Press without activating.** `adb shell input motionevent DOWN x y`, wait 0.9 s, screencap, then `motionevent CANCEL x y`: the press layer shows and nothing is chosen (use it on a button that would start a live request). A long `input swipe x y x y 2500` held in the background also shows a press but ends as a tap and activates the control.

**Keyboard focus** is `input keyevent 61` (Tab); the focus ring appears only in keyboard mode and a following touch tap removes it. **Reading a screenshot:** sample pixels rather than judge by eye (`System.Drawing` `GetPixel`); a 10 % layer of a light content colour over the dark surface is about +20 per channel, a hover layer would be the same size. The images are crops and stacks of crops with the same library; Pillow is not installed on this machine. Result of the first run: [design](DESIGN_SYSTEM.md#interaction-states), [STATUS](STATUS.md).

**Settings and profiles.** The `release` screens are not compiled by the JVM tests (those cover their rules and read their text). After a change to Settings or profile wording, open every category in Simple, Advanced and Full in the `internal` fixture copy, including states that show their own text (dynamic colour, Monochrome, an adjusted custom accent, an available engine update). A crash that needs tip lists of different lengths can be provoked only with a temporary build, because today's lists are the same length.

**Checking an upgrade from an earlier commit.** Export that commit with `git -c core.autocrlf=false -c core.eol=lf archive` (a CRLF export changes the reviewed assets and every look-up fails with `reviewed_profiles_unavailable`), copy the approved public build inputs into the export's own `.native-work/` (copy only; leave the originals), build its fixture copy, set it up, then `adb install -r` the new fixture copy over it.

**Owner's installation.** When the installed build holds the owner's data and cannot be backed up (`internal` is not debuggable), upgrade it in place with `adb install -r` only with approval: record queue, history, settings and the `Download/Downwind` listing first, remove only the entries the run created, through the app, and do not run instrumented tests, which would replace it with the debug build.

**In-place upgrade check (1.2E.30C).** Before `adb install -r`, pull the installed `base.apk` (`adb shell pm path me.ditom.downwind`, `adb pull`) and compare `apksigner verify --print-certs` of it and of the new APK (`<sdk>\build-tools\36.0.0\apksigner.bat`); install only when the signer digests match. Both `internal` builds are signed with the debug key. Never uninstall, clear data or force-stop while a download is active (`adb shell dumpsys activity services me.ditom.downwind` must show nothing). In Git Bash set `MSYS_NO_PATHCONV=1`, or `adb shell` paths such as `/sdcard/...` are rewritten.

**Measurements (1.2E.30C method).** Take them before and after a change under the same conditions: phone unlocked and awake, USB powered, same font scale, density and animation scales (record them), the app idle, no queue. Cold start: `am force-stop`, then `am start -W -n me.ditom.downwind/.MainActivity` ten times, median and range of `TotalTime`. Warm start: Home, then `am start -W` again. Memory: `dumpsys meminfo me.ditom.downwind` total PSS on Home after settling, and during one short download. Frames: `dumpsys gfxinfo me.ditom.downwind reset`, then a fixed Home, Downloads, History scroll and Extras sequence, then `dumpsys gfxinfo` (janky frames, percentiles). Installed size: `du -sk` of the code directory (`oat` is not readable). Measure only after an installed build has settled: the first ten cold starts after `adb install -r` took a median of 407 ms against 252 ms for the same build minutes later, so compare like with like (the same state before and after, or both settled). These are single-device figures without a macrobenchmark and are affected by the vendor freezer and thermal state; state that with every number.

**UI automation on the owner's phone (1.2E.30C).** Drive and read the app with `adb shell uiautomator dump` (tap by text or content description), `input swipe`, `input keyevent` and `adb exec-out screencap -p`. To catch a transition mid-way, set `settings put global animator_duration_scale 8`, capture, then restore it to 1. Check that the app is the top resumed activity (`dumpsys activity activities`) before every tap and capture, because a stray Back leaves it and the screenshots then show the owner's launcher. **Live checks on the owner's phone** use only the approved sample video (`jNQXAC9IVRw`, lowest quality). To watch a download in progress, throttle it with `settings put global ingress_rate_limit_bytes_per_second 20000` and restore it to `-1` afterwards. The first download raises the system notification prompt; decline it, because granting it changes the owner's installation (restore with `pm revoke` and `pm clear-permission-flags`, only when no download runs, since revoking ends the process). Never clear the profile or data to see the Welcome screen: it appears only without a stored profile, so it is covered by JVM tests, or by a separate non-owner installation. Remove the run's History entries through the app afterwards. For frame figures use `dumpsys gfxinfo <package> reset` before one interaction and read it after, one interaction at a time (the screen runs at 120 Hz, so the janky deadline is about 8 ms); a whole-pass total hides a single slow screen. `dumpsys gfxinfo <package> framestats` splits a frame into UI-thread, render and GPU time. Check keyboard focus containment by sending `KEYCODE_TAB` repeatedly and reading the focused node from the dump. With the keyboard open the dock is hidden by design: press Back once to close it before looking for the dock.

**Narrow screen and a second display (December 13, 2026).** The Infinix runs with a density override of 411 (420 dp wide). `adb shell wm density 480` gives 360 dp for width checks; put the override back with `wm density 411`, not `wm density reset`. `dumpsys activity activities` can also list a second display with its own resumed launcher, so read only Display #0 when checking which app is in front.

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

**Download Engine and About additions.** The engine page's states are decided by pure functions ([EnginePageTest](../app/src/test/java/me/ditom/downwind/EnginePageTest.kt)); the Compose drawing has no JVM test. The real states that need a live check (Checking, No newer version, Update available, Check failed) cannot be reached without a network request, and the app is not debuggable, so its stored last check cannot be edited. They were rendered once from simulated inputs with a temporary, uncommitted change that read a file in the app's external files directory (`/sdcard/Android/data/me.ditom.downwind/files/`, written with `adb push`); the change and the file were removed afterwards. In Git Bash set `MSYS_NO_PATHCONV=1` or `adb` rewrites `/sdcard/...` into a Windows path. `uiautomator dump` lists only the nodes on screen, so at font scale 1.5 in landscape the Extras panel needs scrolling before a row can be tapped by name; use 1.0 or less for landscape. A license-text row and the Source code row can be walked on the device without a network request except the browser opening the repository.

**Home and Downloads refinement additions.** The card, progress, notice, placement and removal rules are pure and covered by [HomeDownloadsRefinementTest](../app/src/test/java/me/ditom/downwind/HomeDownloadsRefinementTest.kt); file removal runs against a fake `SavedFiles`, so the consent and failure paths need no device. The Compose drawing is checked on the device. Queue states that need a running job (merging, saving, pausing, no total) were rendered from synthetic records by a temporary, uncommitted composable, and disposable History entries came from an uncommitted seeding helper (rows in `MediaStore.Downloads` written by the app, so it owns them and Android asks for no consent; a file pushed with `adb` is not the app's and is invisible to its queries). Trigger such a helper with files in `/sdcard/Android/data/me.ditom.downwind/files/` (`adb shell touch`), delete the entries and files by their fixed names afterwards, and compare `ls /sdcard/Download/Downwind` with the listing taken first. The owner may change the profile or theme between sessions: note them at the start and restore what you found, not what an earlier note says. A Redownload check is a look-up of the approved sample link (nothing is queued unless **Review download** is confirmed); seed kept entries with that source to exercise it. A cancel check needs only the look-up of the approved sample link, never a download; the cancel notice lasts 5 seconds, so capture within two seconds of the tap.

### Support & Diagnostics

JVM: `SupportTest` covers the readiness mapping (unknown, unavailable and untested never read as verified), every reason code the app writes, hostile and unknown reasons, problem selection and order, troubleshooting order, profile depth, the report's exact field list and order, a golden report, a hostile-input report (links, titles, file names, paths and URIs placed in every field that takes text), the size cap, and that the rule files import nothing that can carry personal content. Screens are not compiled by the JVM tests.

Device, in a fixture copy (`me.ditom.downwind.fixture`, see the build commands above). To place failed jobs without a live request, build the fixture with `debuggable = true` for `internal` in the init script and write hand-made `job.properties` files with `run-as`: `no_backup/jobs/<uuid>/job.properties` in the format of `DownloadJournal` (version 2, `source` a token, `reason` a code such as `TRANSFER_TLS`, `phase` FAILED or INTERRUPTED, `updated` recent), with a recognisable title such as `SECRETTITLE`, then search the page text and the report from `uiautomator dump` for it, for the sample link and for `http`. Use `MSYS_NO_PATHCONV=1` for `adb push` destinations in Git Bash and a Windows-style source path. Induced states (all restored afterwards): `pm revoke … POST_NOTIFICATIONS` (kills the app; reopen), `cmd appops set <pkg> RUN_ANY_IN_BACKGROUND ignore` then `allow` (Android reports the app as background-restricted), `dumpsys deviceidle whitelist +<pkg>` then `-<pkg>` (battery optimisation off), `svc wifi disable` and `svc data disable` then enable (no connection; a link check then fails with the network category without any request leaving the phone), `wm density 480` with `settings put system font_scale 2.0` for 360 dp at the largest text, and `user_rotation 1` for landscape. Rows carry one merged description ("Notifications. No problem found. On"), readable from the dump. Returning from Android's settings re-reads the page on resume.

### Concurrent downloads

JVM: `ConcurrentDownloadsTest` (scheduling, the running and stopped queue, the limit, stale callbacks, recovery of several jobs, the rules the Queue, strip and notifications use, and the DNS-slot constants) and `SpaceLedgerTest` (reservations, volumes, concurrent requests). The Python transport checks (`downwind_https_checks.py`) cover the DNS slots and run on the device with the others. The coordinator's capacity and the new exception path are exercised by the device suite only: `MediaPublisher` cannot be built on the JVM.

Device procedure (fixture copy only, as in the earlier checkpoints; the owner's installed app, its files and settings are not touched, and their SHA-256 values are checked before and after; [VG-36](BACKLOG.md#vg--verification-gaps), first approval):
- Set the limit to 2 and run two equal merge jobs through the real Python transfer, FFprobe, FFmpeg and MediaStore until both **publish together**: two History entries, distinct names, matching output hashes, no pending Downloads row of ours left.
- Put a file with the same name in `Download/Downwind` first and save again: the new one is saved as "name (n)", and only the job's own pending rows are ever removed.
- Pause and resume one job while the other runs; cancel one job: the other's files, journal and progress are unchanged. While both run, read `/proc/<pid>/fd` of each FFmpeg and FFprobe child: no file or socket of the other job.
- Two range transfers from the local TLS fixture beside a video-lookup-style name lookup.
- `am force-stop` with two jobs running, and again with two publishing: committed jobs move to History, the others become Interrupted and resume to verified files.
- `BackgroundDownloadDeviceTest`: two notifications; Pause and Cancel on one reach only that job; a stale action on a finished job does nothing; the foreground notification hands over; the service stops at the end.
- UI at 360 dp and font scale 2.0: Queue header states, the pause notice, two running cards, the strip's "+1", the setting in all three profiles, and Reset.
- Measure PSS peak, CPU and wall time for one job against two. Restore the device settings and uninstall the fixture copy; record all of it in [STATUS](STATUS.md).

Automated device coverage (first approval, December 15, 2026; fixture copy `me.ditom.downwind.fixture`, run with `am instrument -w -r -e class …`):
- `ConcurrentDownloadsDeviceTest` (12 tests; 8 run without arguments): two jobs publish together beside a sampler that reads every child process in `/proc` (no socket, never two jobs' folders); pause, cancel and queue hold with a third job waiting; a refused link check holding the queue while both running jobs finish; an exception inside a job ends as Interrupted (`TRANSFER_ENGINE`) and frees its slot; the coordinator refuses a third job and accepts one when a slot frees; a taken name saved as " (n)" with the existing file untouched; one job against two (wall, CPU, PSS); opt-in process death with two running jobs (`-e concurrentPhase kill`, then `-e concurrentPhase verify`).
- `BackgroundDownloadDeviceTest#twoJobsHaveTheirOwnNotificationsAndActionsReachOnlyTheirJob`: lead notification untagged, the other tagged with its job id; an action reaches only its job; a stale action does nothing; the foreground notification is handed over; the service stops.
- `HttpsTransferDeviceTest#offlineTransportPolicy` runs the Python checks, including the DNS slots.
- Limit-1 regression: `DownloadQueueDeviceTest`, `DownloadCoordinatorDeviceTest`, `MediaPublicationDeviceTest`, `DownloadRecoveryDeviceTest`, `MultistreamDownloadDeviceTest`, `MediaPostprocessingDeviceTest`, `ProgressiveTransferDeviceTest` and the other `BackgroundDownloadDeviceTest` cases all pass.
- `FixtureQueue` builds a **new `MediaPostprocessor` per job**, as `YouTubeEngine` does: a processor runs one stage at a time and answers `BUSY` to a second, so a processor shared by two jobs ends one of them as Interrupted (`PROCESSING_BUSY`). A child seen between fork and exec still carries the app's name and a copy of its descriptors; only children that have executed `libffmpeg.so` or `libffprobe.so` count.
- UI, by hand in a debuggable `internal` copy (init script with `applicationIdSuffix = '.fixture'` and `debuggable = true` for `internal`) with hand-made Queued and Paused job records: the setting and its profile hints in Simple, Advanced and Full, Reset returning it to 1, and the Queue at 360 dp with font scale 2.0. States that need a running job were not reachable without a live request ([VG-36](BACKLOG.md#vg--verification-gaps)).

Live run (second approval, December 15, 2026; the approved sample `jNQXAC9IVRw` at its lowest qualities, a non-debuggable `internal` copy `me.ditom.downwind.fixture` built with only `applicationIdSuffix = '.fixture'`, notifications granted to the copy, limit 2, Full profile):
- To get two jobs running together although a job takes about 2 s and its lookup about 5 s, stop jobs first: with Wi-Fi off (`svc wifi disable`) a job ends Interrupted ("media connection failed") with its data kept. Make two or three of those, turn Wi-Fi on, open the Queue, and tap Resume on each in turn (about 0.4 s apart); the lookups then run one after another, which leaves a window of several seconds with two running and one waiting.
- `ingress_rate_limit_bytes_per_second` at 40,000 made each lookup time out after 10 s (the two resumed jobs ended Interrupted, "Fetching video information timed out"); do not use it with the lookups in the window.
- Tap by coordinates for the review sheet's Download button (about x 637, y 2370; the dump clips the bottom 108 px) and for Resume; matching "Download" by text hits the "Download/Downwind" row.
- Poll the process with `/proc/<pid>/stat` for CPU; `dumpsys meminfo` forces a garbage collection each time, so sample it every second or two only.
- Remove the run's files with `content delete --uri content://media/external_primary/downloads --where "_display_name like 'Downwind-<id>%'"` (shell quoting in PowerShell: backticks around the double quotes), then uninstall the copy.

A further live run with a large video (minutes of transfer) is not part of this checkpoint ([VG-36](BACKLOG.md#vg--verification-gaps)).

### App updates

The updater runs only in `release` and `internal`, and a real update needs a release signed with the permanent key, so it is exercised with **fixture copies signed with a disposable key**. No test hook exists in the app.

**Fixtures.** Build `assembleInternal` with an uncommitted init script and `-PdownwindVersionCode=<n> -PdownwindVersionName=<name>`, once for N and once for N+1. On the phone use a suffix that is not installed (`.fixture` there is the owner's test copy).

```groovy
allprojects { project ->
    project.pluginManager.withPlugin('com.android.application') {
        project.extensions.getByName('androidComponents').finalizeDsl { android ->
            def key = android.signingConfigs.maybeCreate('fixture')
            key.storeFile = new File('<disposable keystore outside the repository>')
            key.storePassword = key.keyPassword = '<its password>'; key.keyAlias = 'fixture'
            def type = android.buildTypes.getByName('internal')
            type.applicationIdSuffix = '.updater'
            type.debuggable = true   // phone, for run-as; leave false on an emulator, where adb root works
            type.signingConfig = key
        }
    }
}
```

An x86_64 Android 10 image has no ARM translation: rewrite the APK without `lib/`, `zipalign` and sign it again (the updater works; the engine does not).

**Placing a found update.** After the first launch, force-stop, then write `shared_prefs/appupdate.xml` (`result`=`NEWER`, `at` and `attemptedAt`=now, so the real check does not overwrite it, `complete`=true, `release`=the manifest JSON) and, for a downloaded file, `no_backup/app-update/update.apk`. The manifest's `signerCertSha256` must be the fixture's, its `abi` one the device lists. A real download and progress can be exercised by naming the public `26.0c.12-alpha.1` asset with a higher code: it downloads, then is refused as another package. `settings put global ingress_rate_limit_bytes_per_second 120000` slows it enough to cancel (restore `-1`); `cmd connectivity set-package-networking-enabled` (after `set-chain3-enabled true`) cuts only the fixture's network (restore both).

**Results, December 24, 2026.** Android 10 emulator (x86_64, copies without native code; AVD `dw_api29` in `D:\Android\avd`), Android 17 emulator (translated ARM64), Infinix X6837 (Android 13).

| Check | Android 10 | Android 17 | Infinix |
| --- | --- | --- | --- |
| Real feed parsed and real check: no newer version; none before the first-launch notice (17) | pass | pass | pass |
| Refused: wrong signer, other package, code not higher, truncated, wrong SHA-256 | all pass | all pass | signer, SHA-256, package |
| Real GitHub download: progress, cancel, network lost, retry | | | pass |
| Permission page and grant; Android's question declined | pass | pass | pass |
| Ready file verified again after a restart | pass | pass | pass |
| Queue held with the question open and after a restart; a resumed job only waits; cancel releases | pass | pass (after the fix below) | pass |
| Leftover session: already gone (17), or recorded as not committed (17) | | pass | |
| Installation through the app, N+1 over N | pass | pass | pass on the third attempt (below) |
| Settings, History, paused job kept; update file removed | pass | pass | pass |

- **Fixed during these runs:** an abandoned session stays listed for a moment and Android 17 sends no result for it. The controller now asks again until it is gone.
- **Play Protect** on the Infinix offered to send the app to Google for a scan before an in-app installation. It was refused, so that installation was not completed.
- **Second attempt on the Infinix, same day** (Play Protect on, the owner to answer any scan request): Android's question was accepted and its integrity check passed, then Play Protect's dialog closed itself before anyone could see it (`Finsky: Failed to read PlayProtectDialogsActivity params: java.lang.NullPointerException … isInterface()` and `PlayProtectDialogsActivity started without readable params; finishing.`). The session stayed committed at 90 %, with no status, rejection or installation, for about 17 minutes. Not completed. The cause is not established; a UI dump by the test script ran at about that moment and cannot be ruled out. Meanwhile the app said "Waiting for your confirmation", and "Cancel installation" did not end it: Android marked the session destroyed but kept listing it, even after the test app was uninstalled, so the queue stayed held ([DEF-18](BACKLOG.md#closed)).
- **Third attempt on the Infinix, same day, passed.** Play Protect on; the owner did every tap, with no screen automation or inspection during the installation, which was followed through the package manager only. Android's question was answered, **no Play Protect prompt appeared**, and version 10 became 11 within about 10 s of Install. First install time, settings, History and the paused job were kept, and the update file and session record were removed. Why the second attempt stalled is not established.
- **Force-stopping the app while Android's question is open** leaves that question in the app's task after the restart. Its session is gone, so answering it installs nothing new.

**Unfinished installation ([DEF-18](BACKLOG.md#closed)), December 24, 2026**, after the wording change. The 22 `AppUpdateTest` cases and release lint pass. Android 10 emulator, fixture copies without native code:

- **Restart with Android's question open:** the session was still listed and not resumed; App updates showed *Installation not finished* with the restart advice; *Cancel installation* ended it, cleared the record and returned to Ready.
- **A session that does not end when cancelled:** stood in for by one the app may not abandon (`adb shell pm install-create`, its ID written into `appupdate_session.xml`; Android 10 lists it to any app). The page said Android had not ended the installation and kept the session record; after `pm install-abandon` the next visit released it. No download was queued, so the queue's own message was not seen; the hold rules did not change.
- **Not reproduced:** a check that really stalls, and a restart during one.
- **Infinix:** the session left by the second attempt, committed at 13:40 and cancelled about 30 minutes later, was still listed at 14:36 and gone at 14:41 with `INSTALL_FAILED_ABORTED`, without a restart.

### Signed release upgrade

Infinix X6837, December 24, 2026, owner-approved. Published `26.0c.12-alpha.1` (SHA-256 `c02ff3dd…`), then the signed `26.0c.18-alpha.1` (`a557f7c5…`) over it with `adb install -r`. Nothing was rebuilt.

- **Start:** `me.ditom.downwind` was not installed; the fixture and test packages were removed. The four files in `Download/Downwind` kept their SHA-256.
- **Test data in the first Alpha:** Advanced profile, OLED black, Emerald accent, notifications allowed, one 144p download of `jNQXAC9IVRw` (505,929 B).
- **Upgrade:** same signer, first install time unchanged, code 2 to 3, installed APK identical to the signed file. Kept: profile, theme, accent, notification permission and the History entry. Open on that entry offered players (playback not checked), and Delete from device removed the file the first Alpha had saved.
- **The new release:** first-launch notice once more, no profile question; About shows `26.0c.18-alpha.1 (3)`, December 24; App updates read the real GitHub releases, on opening and on Check now, and found no newer version; one lookup and 144p download gave a file byte-identical to the first Alpha's; no crash logged.
- **Link checks, five in all:** first Alpha: `network_error`, then a refusal (`player_access_denied`, shown as "not available here", [DEF-15](BACKLOG.md#def--unresolved-defects)), then success about 11 minutes later. New release: `network_error`, then success ([DEF-19](BACKLOG.md#def--unresolved-defects)).
- **Left:** only `me.ditom.downwind` installed; both test downloads deleted through the app, History empty, profile Simple, default appearance, notifications allowed, stay-awake restored; `Download/Downwind` identical to the start.
- **Not checked:** opening the APK by hand (so Android's installer screens and Play Protect), playback and sound.

### Emulator on the development PC (translated ARM64)

The x86_64 host runs the ARM64 app only through the translation layer of a Google APIs x86_64 image (Android 11 or later). Label such results **translated ARM64 emulator**; they are not device evidence ([what was run](RELEASE_ENGINE.md#alpha-compatibility-verification-december-18-2026)). API 29 x86_64 images have no translation.

- **Where it lives** (nothing on C:): SDK root `D:\Android\sdk` (emulator, system image, a copy of `platform-tools`, and an empty `platforms` folder the emulator insists on), AVD `dw_api37_16k` in `D:\Android\avd`. Set `ANDROID_SDK_ROOT`, `ANDROID_HOME` and `ANDROID_AVD_HOME` in the shell that starts it. The image ZIP was downloaded directly and checked against the digest in Google's repository index; `sdkmanager.bat` splits package names at `;` and sends metrics unless given `--no-metrics`.
- **Start**, with a window so the run can be watched: `emulator -avd dw_api37_16k -no-snapshot -no-audio -no-boot-anim -no-metrics -qemu -m 3072`. Without the `-qemu -m` override the emulator raises the guest to 4 GB, which left under 1 GB free on the 14 GB host. One emulator at a time, no Gradle build while a test runs.
- **Target it explicitly** (`adb -s emulator-5554`): the owner's phone may be connected.
- **16 KB:** `adb root`, then `setprop bionic.linker.16kb.app_compat.enabled fatal` and `setprop pm.16kb.app_compat.disabled true`, then install. Neither survives a reboot. The page size the engine gets is `AT_PAGESZ` in `/proc/<pid>/auxv`; `KernelPageSize` in `smaps` shows what the kernel really uses (4 kB on this image).
- **Android 15 time limit:** `device_config set_sync_disabled_for_tests persistent`, `device_config put activity_manager data_sync_fgs_timeout_duration 5000`, then `am instrument … -e backgroundTimeLimit true -e class me.ditom.downwind.BackgroundDownloadDeviceTest#timeLimitInterruptsKeepsDataAndResumesFromTheForeground`. Afterwards `device_config delete` the value and `set_sync_disabled_for_tests none`.
- A first engine start under translation takes about 10 s. Allow for it in any wait.

## Alpha stabilization checks

December 15, 2026, Infinix X6837, fixture copies (`me.ditom.downwind.fixture`) beside the owner's app, which was not touched (SHA-256 of its APK and of the seven files in `Download/Downwind` compared before and after). Method notes for the next contributor:

- **Opt-in two-job publication kill:** `-e concurrentPhase killpub` on `ConcurrentDownloadsDeviceTest#processDeathWithTwoJobsPublishing` (the first job waits inside its publication until the second has its pending entry, then the process is killed), then `-e concurrentPhase verifypub` on `#recoveryOfTwoJobsInterruptedWhilePublishing`. Start the fixture `MainActivity` a few seconds after `am instrument` (freezer).
- **Space refusal:** `ConcurrentDownloadsDeviceTest#jobRefusedForLackOfSpaceWritesNothingAndRunsOnceSpaceFits` uses the real `SpaceLedger` and the device's free-space figures with a demand just above free space. Nothing is filled; never fill `/sdcard`.
- **Orphan clean-up and a lookalike entry:** `DownloadRecoveryDeviceTest#cleaningUpOneJobsUnrecordedEntryLeavesAnotherJobsNumberedLookalike`. JVM: `OrphanRowsTest`.
- **Testing the stripped OpenSSL libraries in the instrumented suite:** the production variants strip them, debug does not, and the suite runs on debug. Replace `lib/arm64-v8a/libcrypto_python.so` and `libssl_python.so` in the fixture debug APK with those from the release APK (a script with Python's `zipfile`), `zipalign -p 4`, `apksigner sign` with the debug keystore, install, run. `tls_probe.py` checks the pinned digests of the unstripped libraries, so it is not meaningful on that copy. A byte comparison of the loaded images (program headers) is stronger: only the ELF header's section-table fields differ.
- **Optimized build, offline engine smoke:** an `internal` fixture copy (init script, `applicationIdSuffix`), then `cmd connectivity set-chain3-enabled true` and `set-package-networking-enabled false <package>`, share a link to it and tap Check URL: the log shows `listing engine=…`, `Sandbox connected`, extension modules loading and `listing failure code=network_error`. Restore both settings. This cannot prove a TLS handshake.
- **Hazards:** `HttpsTransferDeviceTest#controlledHttpsArtifact` contacts `developer.mozilla.org` ([TD-11](BACKLOG.md#td--technical-debt)). In a UI script never send `BACK` from the app's root and check which app is in front before each tap; one run opened the Phone and the GitHub apps. Do not dump the package list or the `Download` folder.
- **Bounded live run** (approved sample, `internal` fixture copy): share a link with `am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT <link> -n <package>/me.ditom.downwind.MainActivity`, then tap Check URL. To keep two jobs alive together with a 19 s video: start one job, Pause it from the Queue, look up a second video with the network unthrottled, start it, then Resume the first. `settings put global ingress_rate_limit_bytes_per_second <B/s>` throttles the whole phone (the lookup downloads about 3 MB, so below about 100 kB/s it times out); restore it to -1 afterwards. A throttle at or below 30 kB/s makes the 30 s transfer allowance of tiny streams expire, which is a test artefact of this method, not a download-speed finding. Remove the run's files with `content delete --uri content://media/external_primary/downloads --where "_display_name LIKE 'Downwind-<id>%'"`, uninstall the fixture and compare the SHA-256 values of the owner's APK and files.
- **Measures** (internal fixture copy, 11 cold starts after `force-stop`, `am start -W`): see [STATUS](STATUS.md).

## Regression and release checks

- Keep the automated suite independent of YouTube availability. Run real end-to-end smoke tests with authorized test media. After each engine update, verify extraction, stream handling, output playback and cleanup on the device.
- Test failure and recovery cases when the feature exists, including invalid URLs, network loss, cancellation, duplicate starts, low storage, process interruption and an inaccessible export. Check that no partial export appears as a finished download.
- For release candidates, test clean install and upgrade from the preceding signed build where one exists. Check manifest permissions, backup settings, supported ABIs, signer identity and the full flow with release optimizations enabled.
- Record commit, build variant, artifact hash, device model, Android API level, ABI, page size, engine versions and results. Measure APK and installed size separately, time cold startup and record memory at idle and during a representative job. Use repeatable conditions and redact private links, device identifiers and sensitive logs.

**Closure run (1.2E.30C Stage 5C).** The final check on a committed tree is one Gradle call (`:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:assembleInternal :app:lintDebug :app:lintRelease :app:lintInternal`, with the Android Studio JBR and `--no-daemon` if the daemon's JDK is stale), then `check_release_apk.py` and `Test-ApkAlignment.ps1` on `release` and `internal`, `aapt2 dump permissions` (seven matches of `uses-permission`), and a scan of `git ls-files` for screenshots, APKs, logs and device records. Parse test counts from `app/build/test-results` and lint counts from `app/build/reports/lint-results-*.xml`.

**Status Center and Extras refinement.** The status rules are pure (`presentation/StatusReport.kt`) and covered by `StatusReportTest`; the Compose and connectivity parts are checked on a device. Drive network changes with `adb shell svc wifi disable` and `enable` over USB (never over Wi-Fi adb) and read the popup with `uiautomator dump` without tapping: rows, the Home icon's description (`Status: …`) and the Review issues button change by themselves. The Infinix has no working mobile data (`dumpsys connectivity` shows only the IMS connection), so turning Wi-Fi off gives No connection, not Mobile data. Check Back and outside-tap dismissal with `KEYCODE_BACK` and a tap outside the popup. Save the installed `base.apk` and its SHA-256 first, set the theme and profile back through Extras, and reinstall the original with `adb install -r -d`.
