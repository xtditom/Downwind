# Roadmap

Each milestone needs owner approval before implementation. The acceptance checks below define evidence to collect, with the work kept in small changes that can be tested independently.

| Milestone | Acceptance criteria |
| --- | --- |
| **1.1 · Project foundation** | Inspect the baseline and document requirements, architecture, testing, scope and the current checkpoint. Verify that the workspace changes are documentation only and that Git HEAD stays at `34a7256`. |
| **1.2 · Bundled engine proof of concept** | Review upstream dependencies and identify exact artifacts, compatible versions, licenses and the Android execution path before integration. From the app on the primary `arm64-v8a` device, use short authorized YouTube test media to extract metadata and download video with the bundled Python, yt-dlp, JavaScript runtime and EJS stack. Use FFmpeg to extract an audio-only file from a download and to merge separately downloaded video and audio streams. Use FFprobe to verify the expected streams in each output and confirm that the video and audio outputs play on the device. Exercise one controlled failure and record the exact engine versions, APK file size and installed application size for the build tested. |
| **1.3 · First user-facing downloader** | A user can submit a supported link, start or cancel one real job, follow its status and find the final file in Downloads. Invalid links, duplicate starts, unavailable network, low storage and interruption produce the expected status and cleanup. Validate on the primary device and cover API 29 storage behavior. |
| **1.4 · Interface and reliability** | Light, standard dark and true-black OLED themes pass a readability and accessibility smoke test. Test the agreed lifecycle and background behavior, backup rules and failure recovery. Measure release-candidate startup, APK size, installed size and memory. Verify the app again with release optimizations enabled. |
| **1.5 · First release readiness** | A signed architecture-specific APK passes install, update and download checks and runs on a verified 16 KB `arm64-v8a` environment. Approve dependency licenses, notices and source obligations, the project license and distribution access. Verify that the app checks the intended GitHub Releases source and that Android requires the user to approve installation. Obtain owner approval before publication. |

Within the bundled proof of concept, private staging, cancellation and FFprobe passed with a local fixture. One owner-approved direct HTTPS artifact also passed on the primary device. MediaStore publication passed with the local fixture, including duplicate names and cleanup after cancellation and simulated failures. The YouTube, audio extraction and stream merge acceptance checks remain open. [Controlled HTTPS transfer](CORE_HTTPS_TRANSFER.md) · [Media publication](MEDIA_PUBLICATION.md)

## Later milestones

The proof of concept uses fixed output choices and one job at a time. The following features require approval in later milestones.

| Milestone | Acceptance criteria |
| --- | --- |
| **Format and resolution selection** | Show available formats and resolutions from extracted metadata, and verify that the saved output matches the user's choice. |
| **Queue, history and retry** | Process queued jobs one at a time by default. Show completed and failed jobs in local history, and let users retry a failure without duplicate active jobs. |
| **Android share menu** | Accept a supported link shared from another app and let the user review it before a download starts. |
| **Playlists, subtitles and thumbnails** | Let users select authorized playlist items and optionally save available subtitles and thumbnails. Verify the selected items and associated files are saved, and handle unavailable assets clearly. |
| **Custom presets** | Let users save, edit and reuse format, resolution and other supported output preferences, and report choices unavailable for a given item. |
| **Engine packaging and editions** | Compare bundled and modular packaging using actual sizes, startup and recovery tests. Verify trusted updates and rollback if independent engine updates prove feasible. Use those results and owner approval to define Downwind Lite and Downwind Full. |
