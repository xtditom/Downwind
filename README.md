# Downwind

Downwind is a privacy-focused native Android media downloader in early development by **xtditom**. The goal is a lightweight, non-commercial, open-source app that downloads permitted media from YouTube and processes it entirely on the device. The app will have no ads, accounts, backend, analytics or hidden telemetry.

The planned interface uses Kotlin and Jetpack Compose with customized Material 3 and three themes: true-black OLED, standard dark and light. The minimum supported version is Android 10 (API 29). The first engine-enabled build will target `arm64-v8a`.

## Development status

**Phase 1.1 — Project foundation.** The owner previously compiled the starter project at `34a7256` and installed and launched the debug APK on an Infinix Hot 40 Pro (X6837), running Android 13 on `arm64-v8a`. The current app shows a Compose greeting screen. Downloading, the planned engine stack, the custom theme selector and in-app updates are future work.

The first proof of concept will evaluate a bundled stack of yt-dlp, Python, a compatible JavaScript runtime and EJS components, plus FFmpeg and FFprobe for local media processing and inspection. GitHub Releases is the planned distribution channel, with in-app update checks and user-approved installation. The repository is private during initial development. [xtditom/Downwind](https://github.com/xtditom/Downwind)

## AI-assisted development

Downwind is built with AI assistance for planning, coding and documentation. The project owner directs development and approves milestones. AI-generated changes go through review and testing, and verification records identify what was actually checked.

## Project documentation

- [Requirements and scope](docs/REQUIREMENTS.md)
- [Proposed architecture](docs/ARCHITECTURE.md)
- [Roadmap and milestone acceptance criteria](docs/ROADMAP.md)
- [Build and testing guide](docs/TESTING.md)
- [Changelog](CHANGELOG.md)
- [Development instructions for AI agents](AGENTS.md)

**License status.** GPL-3.0 is proposed. The project license will be decided after reviewing dependency licenses and distribution obligations.
