# Downwind Media Downloader

Downwind is an Android app that saves public YouTube videos to your phone, as video or audio. Downloading and processing happen on the device, with no account, ads, analytics or Downwind server. It is free, open source and non-commercial.

> **Downwind is in Alpha.** It works, but expect bugs, rough edges and missing features.

## Download

**[Download the APK](https://github.com/xtditom/Downwind/releases/download/v26.0c.12-alpha.1/Downwind-26.0c.12-alpha.1-arm64-v8a.apk)** (`26.0c.12-alpha.1`, about 19 MB) · [Release notes and all files](https://github.com/xtditom/Downwind/releases/tag/v26.0c.12-alpha.1)

**Already have `26.0c.12-alpha.1`?** It will not tell you about newer versions. You have to install the next one by hand: see [Updates](#updates).

You need:

- Android 10 or later (see [compatibility](#compatibility) for what has been tested)
- A 64-bit ARM phone (`arm64-v8a`)
- An up-to-date Android System WebView

To install, open the downloaded APK and allow your browser or file manager to install apps when Android asks.

If you have an earlier test build of Downwind, uninstall it first. It was signed with a different key, so Android can't update it. You will lose its settings and History, but files in `Download/Downwind` stay.

### Check the file

APK SHA-256:

```
c02ff3dd2414c55a94fcc2bece34121bcb02780917fa058a7e5eece2b8e8b60b
```

It is also listed in [SHA256SUMS.txt](https://github.com/xtditom/Downwind/releases/download/v26.0c.12-alpha.1/SHA256SUMS.txt). To check the signature, run `apksigner verify --print-certs` on the APK. The certificate SHA-256 should be:

```
9c11f56ceb3554d3852d26fa0faf1d5838ae8216d8b48bf6b574acb2fd7f0a42
```

[VirusTotal report for this APK](https://www.virustotal.com/gui/file/c02ff3dd2414c55a94fcc2bece34121bcb02780917fa058a7e5eece2b8e8b60b): 0 of 61 detections when checked on December 18, 2026. A scan is a snapshot and does not guarantee that software is safe.

### Updates

The first Alpha, `26.0c.12-alpha.1`, does not check for new versions and cannot update itself. The second, `26.0c.18-alpha.1`, adds in-app updates, so **install it by hand**: once it is listed on the [releases page](https://github.com/xtditom/Downwind/releases), download its APK and open it to install over the first Alpha. Do not uninstall first, or you lose your settings and History.

From `26.0c.18-alpha.1` on, Downwind checks GitHub once a day when you open it (you can turn this off) and can download and install an update after you approve it, under About, App updates.

Downwind is not registered with Google's [Android developer verification](https://developer.android.com/developer-verification/guides/faq). As Google's rollout reaches your device, from 2027 in most countries, installing or updating it may need Android's advanced flow (a one-time setup with a one-day wait) or ADB.

The download engine can be updated separately from inside the app. YouTube changes often, so try this if lookups or downloads start failing. Updates are signature-checked and never installed without you asking.

## What it does

1. Paste a YouTube link, or share one to Downwind from another app.
2. Choose video (MP4 or WebM, up to 2160p when the video offers it) or audio only (M4A or Opus).
3. Check the size and save location, then confirm.
4. Find the file in `Download/Downwind`, or open and share it from History.

Downloads wait in a queue and can be paused, resumed or cancelled. They continue in the background with a notification, one at a time by default or two if you allow it. You can choose how much format detail to see (Simple, Advanced or Full) and use a light, dark or OLED black theme.

It handles one video per link. Playlists, channels, live videos, and private, age-restricted or sign-in-only videos are not supported. Not every phone can play every format or resolution.

Please download only what you have permission to save.

## Compatibility

Downwind is built for Android 10 and later, but only part of that range has been tested.

| Android version | How it was tested | What ran |
| --- | --- | --- |
| 13 | Real ARM64 phone, the public APK | Install, first launch, information pages, one lookup, download and playback |
| 13 | Real ARM64 phones, earlier development builds | Lookups, downloads, queue and background downloading |
| 17 | Emulator translating ARM64, emulated 16 KB pages, a release candidate | Offline engine and background tests, the background time limit (shortened, debug build), one live lookup and download |
| 10 | Static inspection of native code only | Nothing was run |

Not tested yet: Android 11, 12 and 14 to 16; any real phone on Android 10 or on Android 14 and later; real devices with 16 KB memory pages; TalkBack; very long downloads, expired media links and YouTube's `sig` challenge. Some phone makers also stop background apps that Android itself would allow.

Known problems from testing are listed in the [release notes](https://github.com/xtditom/Downwind/releases/tag/v26.0c.12-alpha.1).

## Privacy

Downwind connects to:

- YouTube and Google's video servers, to look up and download what you ask for
- YouTube's image server, for thumbnails (you can turn these off)
- GitHub, when you check for or install an engine update, or once a day if you turn on the automatic check
- GitHub, for app updates, once a day when you open the app unless you turn that off (not in `26.0c.12-alpha.1`)

Those services can see your IP address and what you requested. Nothing is sent to the project. The [Privacy Policy](PRIVACY.md) has the details, including what stays on your phone.

## Problems and feedback

Open an [issue](https://github.com/xtditom/Downwind/issues). The app's Support page can prepare a diagnostic report for you to review before you share it. Issues are public, so leave out links, video titles and file names you want to keep private.

## For developers

Downwind is written in Kotlin with Jetpack Compose and Material 3, in a single Gradle module.

A fresh clone does not build on its own, because some engine files are not stored in Git. Prepare and verify them first using the [build input inventory](docs/BUILD_INPUTS.md) and the [toolchain and testing guide](docs/TESTING.md). Then, from the repository root in PowerShell:

```powershell
.\gradlew.bat :app:assembleInternal                           # release build signed with your debug key
.\gradlew.bat :app:testDebugUnitTest :app:lintInternal        # JVM tests and Android Lint
```

The ordinary `debug` build shows a placeholder screen for development and engine tests. The `release` build is produced unsigned.

- [Architecture](docs/ARCHITECTURE.md) and [engine updates](docs/ENGINE_UPDATES.md)
- [Requirements](docs/REQUIREMENTS.md), [roadmap](docs/ROADMAP.md) and [current status](docs/STATUS.md)
- [Open issues and verification gaps](docs/BACKLOG.md)
- [Changelog](CHANGELOG.md) and [version naming](docs/RELEASE_ENGINE.md#versioning)
- [All documentation](docs/README.md)

## About and license

I'm **xtditom**, and I make Downwind. I direct development and approve milestones; AI helps with planning, coding and documentation, following the [project instructions](AGENTS.md).

Downwind is licensed under the [GNU General Public License, version 3 or later](LICENSE), with no warranty. Bundled components keep their own licenses; see the [third-party notices and source references](THIRD_PARTY_NOTICES.md).

The Downwind name and logo are project branding. The logo was generated by an AI tool from my own concept and may not be protected by copyright, so no license is claimed for it and it is not covered by the software license. This does not limit your rights to the software: a modified version may replace the logo.
