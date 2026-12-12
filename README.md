# Downwind Media Downloader

**Downwind Media Downloader**, Downwind for short, is a privacy-focused native Android media downloader in early development by **xtditom**. The goal is a lightweight, non-commercial, open-source app that downloads permitted media from YouTube and processes it entirely on the device. The app will have no ads, accounts, backend, analytics or hidden telemetry.

The public name is longer than the app label because an unrelated application already uses the name Downwind. The Android label and in-app wordmark, the repository, the application ID `me.ditom.downwind` and the storage paths stay `Downwind` ([identity decision](docs/REQUIREMENTS.md#product-identity)).

> **Not ready to use.** Downwind is an internal prototype. The ordinary debug build shows only a placeholder screen. The release build contains the downloader, but it is unsigned and there is no release to download.

## Development status

The release build downloads public single YouTube videos as video or audio, with a queue, history, signed engine updates and sharing from other apps. It has been exercised on Android 13 `arm64-v8a` devices only; Android 10 and 16 KB memory pages are unverified. See the [current checkpoint](docs/STATUS.md) for evidence, limitations and what blocks a release.

## Plans

Phase 1.2E.30C gave the app its own visual identity, AeroFlow Fusion: neutral black, white and graphite surfaces with a restrained accent, light, dark and true-black OLED themes ([design system](docs/DESIGN_SYSTEM.md)). It is the completed UI/UX foundation, not a final visual design: later interface work is incremental and led by the owner, alongside feature expansion. Next come reproducible builds from a fresh clone, then a first YouTube release through GitHub Releases with in-app update checks and user-approved installation. Other media platforms follow that release ([vision](docs/REQUIREMENTS.md#product-vision), [roadmap](docs/ROADMAP.md)). The minimum is Android 10 (API 29) and the first release targets `arm64-v8a`.

## Building

Debug builds need pinned engine files that are kept outside this repository, so a fresh clone cannot build them as is. See the [build and testing guide](docs/TESTING.md).

## AI-assisted development

Downwind is built with AI assistance for planning, coding and documentation. The project owner directs development and approves milestones. AI-generated changes go through review and testing, and verification records identify what was actually checked.

## Project documentation

- [Current status](docs/STATUS.md)
- [Documentation map](docs/README.md): requirements, architecture, roadmap, testing and evidence
- [Development instructions for AI agents](AGENTS.md)

**License status.** No license has been chosen yet. GPL-3.0 is proposed, and the decision follows a review of dependency licenses and distribution obligations.
