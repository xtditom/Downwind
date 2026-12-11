# Development status

**Current milestone** — Phase 1.2E.28 replaced the single kept job with a persistent download queue and added a download history. [Design](ARCHITECTURE.md#queue-history-and-recovery)

*What changed.*
- Up to 50 jobs, run one at a time, with add, remove, reorder, pause, resume, retry and cancel. Nothing starts by itself after a restart.
- Progress shows size, smoothed speed and time left.
- History keeps up to 500 completed downloads with open, share and **Remove from history**, which leaves the file. A deleted file is marked as missing.
- Video information is now read on a second thread of the same Python interpreter, so a job can be added while another downloads. Engine updates are refused while a job runs.
- No new dependency and no native change.

*Evidence (Infinix X6837, Android 13).*
- 51 JVM tests passed. `lintDebug` and `lintRelease` each report 21 findings. The release APK check and the static 16 KB check passed. Release APK 18,178,677 B (+156,924 B).
- Device tests passed: queue, recovery (including process death during transfer, processing, publication and with a queue), background service (screen-off case skipped), coordinator, multistream, publication, postprocessing and both transfer fixtures. Queue and recovery tests were rerun after the last code fix.
- `internal` build, live: jobs added and reordered during a download; pause, force-stop, network loss and app update kept the queue; two jobs finished in turn with the app hidden; cancel, retry, duplicate refusal, open, share and a missing file behaved as above.
- Regression: 1440p60 VP9 resumed from about 260 MB and saved 532,088,304 B, the Realme size; 720p60 AV1 saved and played; Opus saved.
- A job paused before the signed update to yt-dlp 2026.12.06 resumed and saved on it. Rollback to the bundled engine passed.
- Fixed during the phase: a paused job said Android had stopped it.

*Not verified.* Screen-off with a queue, upgrading a 1.2E.27 kept job on a device (the old record format is unit-tested), low storage on a device, the Android 15 time limit, a live `sig` challenge and downloads over 1.5 GB.

*Known limitations.*
- A lookup and a queued job's own listing take turns, so **Pause** can wait for the lookup.
- The last job's message stays on screen until the next action.
- Kept partial data expires after 7 days, checked at app start. There is no total cap across paused jobs; the queue shows what they hold.

*Device state.* The earlier debug and test APKs and the settings were restored and the app data from this run was removed. Earlier files in `Downloads/Downwind` are unchanged; nine test exports (about 1.15 GB) remain there. The restored app's Python files come from the test builds.

Not committed.

**Open release blockers** — signing key, license and notice review, no ARM64 run on Android 10, no 16 KB or Android 14+ device, the prototype UI. [Full list](RELEASE_ENGINE.md#open-blockers)

**Next step** — Owner review of the uncommitted changes. Recommended next milestone, which needs approval: release readiness. Decide signing-key custody, review licenses and add in-app notices, and run the release APK on ARM64 Android 10, a 16 KB environment and Android 17.

Earlier checkpoints are in the [status history](STATUS_HISTORY.md).

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
