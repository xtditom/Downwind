# Roadmap

Each milestone needs owner approval before implementation. The acceptance checks below define evidence to collect, with the work kept in small changes that can be tested independently.

| Milestone | State | Acceptance criteria |
| --- | --- | --- |
| **1.1 · Project foundation** | Done | Inspect the baseline and document requirements, architecture, testing, scope and the current checkpoint. Verify that the workspace changes are documentation only and that Git HEAD stays at `34a7256`. |
| **1.2 · Bundled engine proof of concept** | Done | Review upstream dependencies and identify exact artifacts, compatible versions, licenses and the Android execution path before integration. From the app on the primary `arm64-v8a` device, use short authorized YouTube test media to extract metadata and download video with the bundled Python, yt-dlp, JavaScript runtime and EJS stack. Use FFmpeg to extract an audio-only file from a download and to merge separately downloaded video and audio streams. Use FFprobe to verify the expected streams in each output and confirm that the video and audio outputs play on the device. Exercise one controlled failure and record the exact engine versions, APK file size and installed application size for the build tested. The full license review moved to 1.5. |
| **1.3 · First user-facing downloader** | Done, with gaps | A user can submit a supported link, start or cancel one real job, follow its status and find the final file in Downloads. Invalid links, duplicate starts, unavailable network, low storage and interruption produce the expected status and cleanup. Validate on the primary device and cover API 29 storage behavior. Not run: low storage on a device, API 29 with the real engine. |
| **1.4 · Interface and reliability** | Partly done | Light, standard dark and true-black OLED themes pass a readability and accessibility smoke test. Test the agreed lifecycle and background behavior, backup rules and failure recovery. Measure release-candidate startup, APK size, installed size and memory. Verify the app again with release optimizations enabled. |
| **1.2E.30A · Experience architecture** | Done, with [gaps](STATUS.md) | Simple, Advanced and Full profiles, first-launch choice, three-item dock, restructured Home with Status Center and tips, Downloads center, Extras, categorized Settings and About ([design system](DESIGN_SYSTEM.md)). Engine and download management unchanged. |
| **1.2E.30C · Public branding, AeroFlow Fusion identity and interface refinement** | **In progress**, approved by the owner and staged; Stages 1 to 3 are committed and pushed (`1371342`, `c245ae5`, `7b45504`); Stage 4 (Downloads, Queue, History, About, Privacy and Licenses) is technically approved and committed locally (`40e9d27`); Stage 5A (verification, string migration) is committed locally (`52a1152`); Stage 5B (essential corrections and targeted verification) is done and awaits review; the owner decided to end E30 as a stable UI/UX foundation | A professional interface with the project's own identity replaces the provisional visuals, following the [design intentions](REQUIREMENTS.md#design-intentions): customized Material 3, system, light, dark and true-black OLED themes, accent and appearance settings, thumbnails, text in resources and an accessibility pass. Engine and download management do not change substantially. Stages and evidence are in the [design system](DESIGN_SYSTEM.md#visual-identity-aeroflow-fusion-phase-12e30c) and [status](STATUS.md). |
| **Build preparation and reproducibility** | Scheduled before public release | A documented procedure prepares the pinned build inputs for a fresh clone on a clean machine and verifies their digests. That clone builds the release APK. Two clean release builds are compared and any difference is explained. |
| **1.5 · First release readiness** | Not started; follows the two above | A signed architecture-specific APK passes install, update and download checks and runs on a verified 16 KB `arm64-v8a` environment. Approve dependency licenses, notices and source obligations, the project license and distribution access. Verify that the app checks the intended GitHub Releases source and that Android requires the user to approve installation. Obtain owner approval before publication. |

The owner's intended order after 1.2E.30A is the UI/UX milestone (1.2E.30C), then build preparation and reproducibility, then first release readiness. Other media platforms follow the initial YouTube release. Each milestone still needs approval before it starts.

What each phase delivered is in the [status history](STATUS_HISTORY.md). Open items are the [release blockers](RELEASE_ENGINE.md#open-blockers) and the current [status](STATUS.md).

## Release sequence

| Stage | Approval gate |
| --- | --- |
| **Internal functional prototype** | Demonstrate an authorized YouTube listing and download through the bundled stack, then verify playback, cancellation and cleanup on supported devices. Use opt-in local builds for qualification. |
| **Alpha release (required)** | Obtain separate owner approval for an early test release with a defined audience, known limitations and a feedback path. Qualify the signed build, supported device matrix, licenses, privacy and evaluator security before distributing it. |
| **Beta release (optional)** | Schedule additional external testing only if alpha results justify it. Qualify any changes before wider distribution. |
| **Stable release** | Resolve release blockers and pass the applicable reliability, compatibility, privacy and security checks. Confirm the update path, signing and distribution scope before publication. |

The 1.2E.30A screens fix the structure and behaviour, with provisional visuals. The UI/UX milestone replaces UI code without substantial engine or download-management changes.

## Later milestones

The proof of concept uses fixed output choices and one job at a time. The following features require approval in later milestones.

| Milestone | Acceptance criteria |
| --- | --- |
| **Format and resolution selection** (done, 1.2E.27) | Show available formats and resolutions from extracted metadata, and verify that the saved output matches the user's choice. |
| **Queue, history and retry** (done, 1.2E.28) | Process queued jobs one at a time by default. Show completed downloads in local History. Keep failed jobs manageable in Queue, where users can retry them without duplicate active jobs. |
| **Android share menu** (done, 1.2E.29) | Accept a supported link shared from another app and let the user review it before a download starts. |
| **Additional media platforms** | Only after the initial YouTube release is ready. Each platform uses the shared link input, paste and share flow, keeps its own logic behind the [platform boundary](ARCHITECTURE.md#application-layer-and-platform-boundary), reads existing queue and history records, and has its own license, security and compatibility review. |
| **Playlists, subtitles and thumbnails** | Let users select authorized playlist items and optionally save available subtitles and thumbnails. Verify the selected items and associated files are saved, and handle unavailable assets clearly. |
| **Custom presets** | Let users save, edit and reuse format, resolution and other supported output preferences, and report choices unavailable for a given item. |
| **Engine packaging and editions** | Compare bundled and modular packaging using actual sizes, startup and recovery tests. Independent yt-dlp and EJS updates with verification and rollback exist in the internal build since 1.2E.21. Use those results and owner approval to define Downwind Lite and Downwind Full. |
