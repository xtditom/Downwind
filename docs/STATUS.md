# Development status

**Current checkpoint** — Phase 1.2E.30A, experience architecture and adaptive interface foundation, December 11, 2026. Implemented and checked; **awaiting owner review, not committed**. The baseline is `e402a5b` (1.2E.29).

**The app today** — public single YouTube videos, typed, pasted or shared in; video or audio formats up to 2160p; a sequential queue with pause, resume and recovery; a History of completed downloads; engine updates with rollback; Simple, Advanced and Full experience profiles; System, Light and Dark themes. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

**Approved scope** — nothing further. Each milestone below needs approval before it starts.

*What changed.* Behaviour and its approval state are in the [design system](DESIGN_SYSTEM.md).
- Three profiles with a first-launch welcome; a floating dock Home | Downloads | Extras; Home with a Status Center and local tips; Downloads with Queue and History tabs; an Extras panel leading to categorized Settings and About.
- Presentation rules moved into a Compose-free `presentation` package. `SettingsViewModel` is now `EngineViewModel`. New text is in string resources.
- Owner decisions: add `ACCESS_NETWORK_STATE`; preselect the best playable recommended video up to 1080p; test in place on the owner's installation; keep the selected format across profile switches, obey system motion settings and never hide compatibility warnings.
- No new dependency, engine, native, queue or recovery change. The only engine edit is a read-only accessor for stream IDs.

*Evidence (Infinix X6837, Android 13).*
- 72 JVM tests passed, 14 of them new. `lintDebug`, `lintRelease` and `lintInternal` each report 21 findings, as before. The release APK check and static 16 KB check passed for the `release` and `internal` APKs.
- APK: `release` 18,512,185 B (+197,164 B), `internal` 18,520,445 B, `debug` 62,790,536 B. Installed `internal` code directory 37,035 KiB, of which libraries 18,923 KiB (`du -sk`; `oat` is not readable). Startup and memory were not measured.
- `internal` build, live: welcome once, with a shared link kept through rotation and process death; the three profiles, **More options** and a selected alternative kept across switches; profile switching during a download, which continued in the same process; both Downloads tabs, defaults, badge, strip and both notification taps; History open and share choosers; Extras, shortcuts, Settings and About; Status Center ready, attention, offline and not-yet-checked, and a real update check that found yt-dlp 2026.12.06 (not installed); tips, their controls, and no rotation with motion off or Android animations off; Paste; input and tab restored after process death; Back; rail in landscape; font scale 1.3 and a 720×1280 display.
- Downloads saved: 360p, 240p and a queued 144p.
- Most live checks ran before two small UI fixes: a shape behind the selected dock item, and Settings and About opening complete again. The installed APK is the final build; Paste, state restoration, Back, the profile settings and About were checked on it.

*Not verified.* Instrumented tests were not run, because the debug build would have replaced the owner's installation. Also not exercised: screen reader and keyboard use; queue pause, reorder, cancel and remove and the notification actions; engine install and rollback; the replace-link dialog and cancelling a lookup; a share from the YouTube app; the **Open the repository** button; the Checking and Unknown status states on a device; the panel and screen transitions with motion reduced or off by eye; the Realme C25s. Earlier gaps stand: screen-off with a queue, 1.2E.27 record upgrade, low storage, Android 15 limit, live `sig` challenge, over 1.5 GB.

*Known limitations.*
- Queue and History labels, view-model messages and notifications are still hard-coded in Kotlin.
- The Extras panel does not trap keyboard focus.
- Until the engine status has been read in a run, the status icon treats a newer version found earlier as pending.
- In landscape the running-job strip sits above the Downloads tabs.
- Some code is still YouTube-specific ([list](ARCHITECTURE.md#application-layer-and-platform-boundary)).
- A lookup and a queued job's own listing take turns, so **Pause** can wait for the lookup.
- Kept partial data expires after 7 days; there is no total cap across stopped jobs.
- Opening the app icon again closes a file viewer opened from History, because the activity is `singleTask`.
- The Infinix opens a share from YouTube in a floating window.

*Device state.* The `internal` build of this checkpoint was installed in place on the Infinix and left there. The owner's History entry, empty queue, theme and earlier files are as before; the run's three History entries were removed, and system settings were restored. Different from before: the welcome screen has been used and the profile is Simple; the update check is recorded, so the status icon shows Attention. New test exports, about 16 MB: `Downwind-jNQXAC9IVRw-360p-aac-lc.mp4`, `Downwind-jNQXAC9IVRw-240p-aac-lc.mp4` and `Downwind-aqz-KE-bpKQ-144p-aac-lc.mp4`. Screenshots of the welcome screen are kept locally in `.native-work/phase-1.2E.30A/welcome/`.

*Owner's installation.* Both phones hold an `internal` build for the owner's personal use: this checkpoint on the Infinix, 1.2E.29 on the Realme C25s. Treat their queue, history and settings as the owner's data: save and restore them around any device run, and do not uninstall without asking. The old debug test APK is still on the Infinix.

**Standing limitations** — [downloads](DOWNLOAD_CAPABILITIES.md), [engine updates](ENGINE_UPDATES.md#limitations), [JavaScript sandbox](JAVASCRIPT_SANDBOX.md), [release items](RELEASE_ENGINE.md#open-blockers).

**Open release blockers** — signing key; license and notice review; no ARM64 run on Android 10; no 16 KB or Android 14+ device; unfinished UI design; build inputs only on the owner's machine. [Full list](RELEASE_ENGINE.md#open-blockers) · [Open owner decisions](RELEASE_ENGINE.md#open-decisions-for-the-owner)

**Next step** — Owner review of this milestone, including the welcome screenshots, and the commit decision. Then, in the owner's intended order ([roadmap](ROADMAP.md)):
1. **Professional UI/UX design and visual identity**, the next intended milestone.
2. **Fresh-clone build preparation and reproducibility verification**, before public release.
3. **First release readiness** (1.5): signing-key custody, license review and in-app notices, and the release APK on ARM64 Android 10, a 16 KB environment and Android 17.

Other media platforms follow the initial YouTube release.

Earlier checkpoints are in the [status history](STATUS_HISTORY.md). Keep this file to the current one ([how](../AGENTS.md#source-of-truth)).
