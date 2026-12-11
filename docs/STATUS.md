# Development status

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

Not committed. [Release engine](RELEASE_ENGINE.md) · [Engine updates](ENGINE_UPDATES.md) · [JavaScript sandbox](JAVASCRIPT_SANDBOX.md)

**Open release blockers** — signing key, license and notice review, no ARM64 run on Android 10, no 16 KB or Android 14+ device, the prototype UI. [Full list](RELEASE_ENGINE.md#open-blockers)

**Next step** — Owner review of the uncommitted changes. Recommended next milestone, which needs approval: release readiness. Decide signing-key custody, review licenses and add in-app notices, and run the release APK on ARM64 Android 10, a 16 KB environment and Android 17.

Earlier checkpoints are in the [status history](STATUS_HISTORY.md).

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
