# Downwind Media Downloader

**Downwind** is a native Android app by **xtditom** for saving individual public YouTube videos as video or audio. It processes media on your device and saves the finished files to `Download/Downwind`. The project is non-commercial, with no ads, accounts, Downwind backend, analytics or hidden telemetry.

> **Alpha.** The first public Alpha is being prepared and is **not published yet**. It works, but expect bugs, rough edges and missing features. See the [current checkpoint](docs/STATUS.md), the [known gaps](docs/BACKLOG.md#vg--verification-gaps) and the [release blockers](docs/BACKLOG.md#rb--release-blockers).

## Install (when the Alpha is published)

1. Download the `arm64-v8a` APK and `SHA256SUMS.txt` from the GitHub release marked **Pre-release**. Check the APK against the checksum and compare the signing certificate fingerprint shown in the release notes.
2. Allow your browser or file manager to install apps, open the APK and confirm.
3. **Builds signed with the development key cannot be updated to the release-signed app.** If you installed an earlier test build, Android asks you to uninstall it first, and its settings and History are lost. Files already saved in `Download/Downwind` stay.
4. Updates are installed by hand from the releases page. The app does not check for its own updates; its download-engine updates are a separate, optional feature.

## Using Downwind

1. **Add a link.** Paste a YouTube link on Home or share it to Downwind from another Android app. Only download content you have permission to save.
2. **Choose video or audio.** Compare quality, frame rate, format and estimated size. Simple and Advanced show a shorter list with an option to see every available download. Full shows the complete list from the start.
3. **Review and queue.** Check the selection and save location before confirming. Downwind processes one download at a time by default; Preferences can allow two. You can pause, resume or cancel downloads from the Queue.
4. **Manage saved files.** Open or share a file from History. Removing a history entry keeps the file. Deleting the file lets you keep the entry for a later download.

The three [experience profiles](docs/DESIGN_SYSTEM.md#experience-profile-philosophy) control how much detail you see. Essential actions, warnings and privacy information stay available in every profile. Appearance settings include light, dark and OLED black themes.

## Android support

Downwind targets **Android 10 and later (API 29+)** on **64-bit ARM (`arm64-v8a`)** only. **Verified:** one Android 13 phone with 4 KB memory pages. **Not verified, so not claimed as supported:** Android 10 to 12, Android 14 and later (including the foreground-service limits and Android 17's native-library rule), devices with 16 KB memory pages (the packaging passes the static check only), TalkBack and other vendors' phones. Other known gaps: YouTube's `sig` challenge, very long downloads and expired media links have not been exercised ([list](docs/BACKLOG.md#vg--verification-gaps)).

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

Downwind is licensed under the **GNU General Public License, version 3 or later** ([LICENSE](LICENSE)), which grants the right to modify, build and redistribute the software and its source. Third-party components keep their own licenses ([notices, desk review and source references](THIRD_PARTY_NOTICES.md)). The Downwind name and logo are project branding; the logo is AI-generated from the owner's own concept, the project claims no copyright or license over it, and this never restricts the GPL: a modified version may replace it. See the [Privacy Policy](PRIVACY.md) and the [changelog](CHANGELOG.md). Version names follow `YY.MM.DD-stage.revision` with a hexadecimal month and day ([rules](docs/RELEASE_ENGINE.md#versioning)).
