# Development status

**Current checkpoint** — Phase 1.2E.29, application shell and Android integration, December 11, 2026. The implementation and the follow-up documentation consolidation are approved by the owner; **not committed**.

**The app today** — public single YouTube videos, typed, pasted or shared in; video or audio formats up to 2160p; a sequential queue with pause, resume and recovery, where failed and cancelled jobs stay to be retried or removed; a History of completed downloads; engine updates with rollback; System, Light and Dark themes. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

**Approved scope** — nothing further. Each milestone below needs approval before it starts.

*What changed.*
- Home, Queue, History and Settings. Downloads are confirmed before queuing, and destructive queue and history actions ask first. Engine controls moved to Settings; System, Light and Dark themes are remembered.
- `text/plain` share target and a Paste button. A shared link is only put up for review.
- Notifications open Queue or History; a saved download's notification also has **Open**.
- Backups hold the preferences file only. `MainActivity` is `singleTask`. No new permission, dependency or native change. Six Material Symbols icons added.

*Evidence (Infinix X6837, Android 13).*
- 58 JVM tests passed. `lintDebug` and `lintRelease` each report 21 findings. Release APK check and static 16 KB check passed. Release APK 18,315,021 B (+136,344 B). Installed size was not measured.
- Device tests: 6 passed, 3 skipped (two process-death queue cases and the screen-off case, all opt-in). Recovery, coordinator, publication, multistream and postprocessing tests were not rerun.
- `internal` build, live: theme after restart; Back, rotation, process death; shares cold, running, invalid, ambiguous, empty and from the YouTube app; Paste; stale and cancelled lookups; add during a download; duplicate refusal; both notification taps; notification Pause, Resume, Cancel; History open and share choosers, remove and missing file; update found while downloading but not installable.
- Downloads saved: 720p, 1080p60, 1440p60 VP9 (532,088,304 B, as before) and a queued 240p.

*Not verified.* Engine install and rollback through the new Settings screen (their engine calls are unchanged), **Don't keep activities** recreation (the activity was not destroyed), opening a file in a viewer past the chooser, screen reader use, small screens, a physical backup or restore, and the earlier gaps: screen-off with a queue, 1.2E.27 record upgrade, low storage, Android 15 limit, live `sig` challenge, over 1.5 GB.

*Known limitations.*
- Some code is still YouTube-specific ([list](ARCHITECTURE.md#application-layer-and-platform-boundary)).
- A lookup and a queued job's own listing take turns, so **Pause** can wait for the lookup.
- Kept partial data expires after 7 days; there is no total cap across stopped jobs.
- Opening the app icon again closes a file viewer opened from History, because the activity is `singleTask`.
- The Infinix opens a share from YouTube in a floating window.

*Device state.* The earlier debug and test APKs (hashes matched) and settings were restored, and this run's queue, history and preferences were removed. Earlier files in `Downloads/Downwind` are unchanged. New test exports, about 1.65 GB: `Downwind-aqz-KE-bpKQ-1080p60-aac-lc.mp4` and ` (1)`, `-1440p60-vp9-opus (1).webm` and ` (2)`, `Downwind-jNQXAC9IVRw-240p-aac-lc (1).mp4`. The run's 720p export was deleted to test the missing-file mark.

**Standing limitations** — [downloads](DOWNLOAD_CAPABILITIES.md), [engine updates](ENGINE_UPDATES.md#limitations), [JavaScript sandbox](JAVASCRIPT_SANDBOX.md), [release items](RELEASE_ENGINE.md#open-blockers).

**Open release blockers** — signing key; license and notice review; no ARM64 run on Android 10; no 16 KB or Android 14+ device; unfinished UI design; build inputs only on the owner's machine. [Full list](RELEASE_ENGINE.md#open-blockers) · [Open owner decisions](RELEASE_ENGINE.md#open-decisions-for-the-owner)

**Next step** — Commit decision for the approved work. Then, in the owner's intended order ([roadmap](ROADMAP.md)):
1. **Professional UI/UX design and visual identity**, the next intended milestone.
2. **Fresh-clone build preparation and reproducibility verification**, before public release.
3. **First release readiness** (1.5): signing-key custody, license review and in-app notices, and the release APK on ARM64 Android 10, a 16 KB environment and Android 17.

Other media platforms follow the initial YouTube release.

Earlier checkpoints are in the [status history](STATUS_HISTORY.md). Keep this file to the current one ([how](../AGENTS.md#source-of-truth)).
