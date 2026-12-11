# Roadmap

Each milestone needs owner approval before implementation. The acceptance checks below define evidence to collect, with the work kept in small changes that can be tested independently.

| Milestone | Acceptance criteria |
| --- | --- |
| **1.1 · Project foundation** | Inspect the baseline and document requirements, architecture, testing, scope and the current checkpoint. Verify that the workspace changes are documentation only and that Git HEAD stays at `34a7256`. |
| **1.2 · Bundled engine proof of concept** | Review upstream dependencies and identify exact artifacts, compatible versions, licenses and the Android execution path before integration. From the app on the primary `arm64-v8a` device, use short authorized YouTube test media to extract metadata and download video with the bundled Python, yt-dlp, JavaScript runtime and EJS stack. Use FFmpeg to extract an audio-only file from a download and to merge separately downloaded video and audio streams. Use FFprobe to verify the expected streams in each output and confirm that the video and audio outputs play on the device. Exercise one controlled failure and record the exact engine versions, APK file size and installed application size for the build tested. |
| **1.3 · First user-facing downloader** | A user can submit a supported link, start or cancel one real job, follow its status and find the final file in Downloads. Invalid links, duplicate starts, unavailable network, low storage and interruption produce the expected status and cleanup. Validate on the primary device and cover API 29 storage behavior. |
| **1.4 · Interface and reliability** | Light, standard dark and true-black OLED themes pass a readability and accessibility smoke test. Test the agreed lifecycle and background behavior, backup rules and failure recovery. Measure release-candidate startup, APK size, installed size and memory. Verify the app again with release optimizations enabled. |
| **1.5 · First release readiness** | A signed architecture-specific APK passes install, update and download checks and runs on a verified 16 KB `arm64-v8a` environment. Approve dependency licenses, notices and source obligations, the project license and distribution access. Verify that the app checks the intended GitHub Releases source and that Android requires the user to approve installation. Obtain owner approval before publication. |

Phase 1.2E.17 qualified live listing and a merged download of the approved reference in the debug probe. Phase 1.2E.18 passed the same flow through the opt-in launcher. Phase 1.2E.19 added bounded ranges and recovery against deterministic interruptions. Phase 1.2E.20 introduced the reviewed player catalog and qualified live 1080p, 720p and 144p MP4 downloads and playback for the reference through the launcher. Phase 1.2E.21 replaced routine player review with bounded dynamic admission and added authenticated yt-dlp updates with rollback to the internal build. [Engine updates](ENGINE_UPDATES.md) Phase 1.2E.22 qualified engine recovery and opened the internal build to single public videos. Phase 1.2E.23 split out a non-debuggable internal build without probes, added bounded media redirects and background downloads through a foreground service. Phase 1.2E.24 added persistent jobs that the user can resume after process death or interruption, and it assessed release-engine readiness. [Release engine](RELEASE_ENGINE.md) Phase 1.2E.25 moved the internal build to [JavaScriptSandbox](JAVASCRIPT_SANDBOX.md) and removed `libnode`. Phase 1.2E.26 gave the release build the engine with app-wide R8, added dependency verification and made engine updates prove they can solve known challenges. Phase 1.2E.27 qualified a second phone and added VP9, AV1, Opus, 60 fps and resolutions up to 2160p with larger downloads. [Capabilities](DOWNLOAD_CAPABILITIES.md) This covers most of the format and resolution milestone below. Phase 1.2E.28 added the persistent queue, history and retry, which covers the queue milestone below. [Queue design](ARCHITECTURE.md#queue-history-and-recovery) Open items:
- release signing and the license and notice review;
- devices without a capable WebView;
- live signature challenges;
- API 29 runtime;
- actual 16 KB device coverage. [Live compatibility](LIVE_YOUTUBE_COMPATIBILITY.md) · [Multi-stream coordination](MULTISTREAM_DOWNLOAD.md)

## Release sequence

| Stage | Approval gate |
| --- | --- |
| **Internal functional prototype** | Demonstrate an authorized YouTube listing and download through the bundled stack, then verify playback, cancellation and cleanup on supported devices. Use opt-in local builds for qualification. |
| **Alpha release (required)** | Obtain separate owner approval for an early test release with a defined audience, known limitations and a feedback path. Qualify the signed build, supported device matrix, licenses, privacy and evaluator security before distributing it. |
| **Beta release (optional)** | Schedule additional external testing only if alpha results justify it. Qualify any changes before wider distribution. |
| **Stable release** | Resolve release blockers and pass the applicable reliability, compatibility, privacy and security checks. Confirm the update path, signing and distribution scope before publication. |

Polished production UI and UX remain a deliberate later milestone after the core downloader flow is functional.

## Later milestones

The proof of concept uses fixed output choices and one job at a time. The following features require approval in later milestones.

| Milestone | Acceptance criteria |
| --- | --- |
| **Format and resolution selection** | Show available formats and resolutions from extracted metadata, and verify that the saved output matches the user's choice. |
| **Queue, history and retry** | Process queued jobs one at a time by default. Show completed and failed jobs in local history, and let users retry a failure without duplicate active jobs. |
| **Android share menu** | Accept a supported link shared from another app and let the user review it before a download starts. |
| **Playlists, subtitles and thumbnails** | Let users select authorized playlist items and optionally save available subtitles and thumbnails. Verify the selected items and associated files are saved, and handle unavailable assets clearly. |
| **Custom presets** | Let users save, edit and reuse format, resolution and other supported output preferences, and report choices unavailable for a given item. |
| **Engine packaging and editions** | Compare bundled and modular packaging using actual sizes, startup and recovery tests. Independent yt-dlp and EJS updates with verification and rollback exist in the internal build since 1.2E.21. Use those results and owner approval to define Downwind Lite and Downwind Full. |
