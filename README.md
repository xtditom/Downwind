# Downwind

Downwind is a privacy-focused native Android media downloader in early development by **xtditom**. The goal is a lightweight, non-commercial, open-source app that downloads permitted media from YouTube and processes it entirely on the device. The app will have no ads, accounts, backend, analytics or hidden telemetry.

> **Not ready to use.** Downwind is an internal prototype. The normal app build shows only a placeholder screen, and there is no release to download.

## Development status

**Current checkpoint: Phase 1.2E.19, bounded range transfers and recovery.** [Full checkpoint](docs/STATUS.md)

What has been verified, on an Infinix Hot 40 Pro (X6837) running Android 13 on `arm64-v8a` with 4 KB memory pages:

- An opt-in internal debug build listed and downloaded one approved reference video, merged the video and audio on the device and saved a playable 144p MP4 to Downloads (Phase 1.2E.18).
- In a test with local fixtures, a download that was deliberately disconnected resumed from the last accepted byte, then merged and saved correctly (Phase 1.2E.19).

Current limitations:

- The internal build accepts only the approved reference URL.
- The latest live retry stopped at the player or challenge admission check, before any formats or media were fetched. A new reference-player capture and review are needed.
- Live 720p and 1080p downloads, live download speed, resuming after the app is interrupted, signature challenges, Android 10 and 16 KB memory pages are unverified.

## Plans

The app uses Kotlin and Jetpack Compose. Planned work includes a Material 3 interface with true-black OLED, standard dark and light themes, and distribution through GitHub Releases with in-app update checks and user-approved installation. The minimum supported version is Android 10 (API 29), and the first release targets `arm64-v8a`.

The engine stack under evaluation is Python with yt-dlp and its EJS components, a JavaScript runtime, and FFmpeg and FFprobe.

## Building

Debug builds need pinned engine files that are kept outside this repository, so a fresh clone cannot build them as is. See the [build and testing guide](docs/TESTING.md).

## AI-assisted development

Downwind is built with AI assistance for planning, coding and documentation. The project owner directs development and approves milestones. AI-generated changes go through review and testing, and verification records identify what was actually checked.

## Project documentation

- [Current status](docs/STATUS.md)
- [Requirements and scope](docs/REQUIREMENTS.md)
- [Proposed architecture](docs/ARCHITECTURE.md)
- [Roadmap and milestone acceptance criteria](docs/ROADMAP.md)
- [Build and testing guide](docs/TESTING.md)
- [Changelog](CHANGELOG.md)
- [Development instructions for AI agents](AGENTS.md)

**License status.** No license has been chosen yet. GPL-3.0 is proposed, and the decision follows a review of dependency licenses and distribution obligations.
