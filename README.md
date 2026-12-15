# Downwind Media Downloader

**Downwind** is a native Android app by **xtditom** for saving individual public YouTube videos as video or audio. It processes media on your device and saves the finished files to `Download/Downwind`. The project is non-commercial, with no ads, accounts, Downwind backend, analytics or hidden telemetry.

> **In development.** There is no public APK yet. The downloader is available in the internal test build. See the [current checkpoint](docs/STATUS.md) for what has been tested and the [release blockers](docs/BACKLOG.md#rb--release-blockers) for what remains.

## Using Downwind

1. **Add a link.** Paste a YouTube link on Home or share it to Downwind from another Android app. Only download content you have permission to save.
2. **Choose video or audio.** Compare quality, frame rate, format and estimated size. Simple and Advanced show a shorter list with an option to see every available download. Full shows the complete list from the start.
3. **Review and queue.** Check the selection and save location before confirming. Downwind processes one download at a time by default; Preferences can allow two. You can pause, resume or cancel downloads from the Queue.
4. **Manage saved files.** Open or share a file from History. Removing a history entry keeps the file. Deleting the file lets you keep the entry for a later download.

The three [experience profiles](docs/DESIGN_SYSTEM.md#experience-profile-philosophy) control how much detail you see. Essential actions, warnings and privacy information stay available in every profile. Appearance settings include light, dark and OLED black themes.

## Android support

Downwind targets **Android 10 and later (API 29+)** on **64-bit ARM (`arm64-v8a`)**. Device testing so far covers Android 13 on 4 KB memory pages. Running the download engine on Android 10 and testing on a device with 16 KB pages remain open.

## Building locally

The app uses Kotlin, Jetpack Compose and Material 3 in a single Gradle module. **A fresh clone is missing required engine files.** Start with the [build input inventory](docs/BUILD_INPUTS.md) and [toolchain and testing guide](docs/TESTING.md) to prepare and verify the local inputs.

| Variant | What it runs |
| --- | --- |
| `internal` | The downloader UI and engine, signed with the local debug key for device testing |
| `debug` | A placeholder screen with development and engine test support |
| `release` | The downloader UI and engine, packaged as an unsigned APK |

Once the inputs are in place, run these commands from the repository root in PowerShell to build the internal APK, run JVM tests and check the internal variant with Android Lint.

```powershell
.\gradlew.bat :app:assembleInternal
.\gradlew.bat :app:testDebugUnitTest :app:lintInternal
```

## Project documentation

- [Requirements](docs/REQUIREMENTS.md) and [roadmap](docs/ROADMAP.md) cover the first YouTube release and longer-term plans.
- [Architecture](docs/ARCHITECTURE.md) and [engine updates](docs/ENGINE_UPDATES.md) explain how downloads work and how Downwind verifies engine updates.
- The [documentation map](docs/README.md) links to design decisions, test evidence and milestone history.

The Android app label is **Downwind**. The [longer public name](docs/REQUIREMENTS.md#product-identity) distinguishes it from an unrelated app.

## Development and licensing

The project owner directs development and approves milestones. AI assists with planning, coding and documentation under the [project instructions](AGENTS.md).

No project license has been selected. GPL-3.0 is proposed pending review of dependency licenses and distribution obligations.
