# Downwind Media Downloader
 
**Downwind** is a native Android app for saving public YouTube videos, one at a time, as video or audio. I'm **xtditom**, and I make it.
 
Everything is processed on your phone, and your files land in `Download/Downwind`. It's a non-commercial project: no ads, no accounts, no Downwind server, no analytics and no hidden telemetry.
 
> **Heads up: this is Alpha software.** The first public Alpha is `26.0c.12-alpha.1`, offered as a GitHub pre-release ([notes](docs/releases/26.0c.12-alpha.1.md)); if the releases page lists none yet, it has not been published. The app works, but expect bugs, rough edges and missing features. You can check the [current checkpoint](docs/STATUS.md), the [known gaps](docs/BACKLOG.md#vg--verification-gaps) and the [release blockers](docs/BACKLOG.md#rb--release-blockers).
 
## Install
 
1. From the GitHub release marked **Pre-release**, download the `arm64-v8a` APK and `SHA256SUMS.txt`. Check the APK against the checksum, and compare the signing certificate fingerprint with the one in the release notes.
2. Let your browser or file manager install apps, then open the APK and confirm.
3. **Used an earlier test build?** Builds signed with the development key can't be updated to the release version, so Android will ask you to uninstall the old one first. You'll lose its settings and History, but your files in `Download/Downwind` stay.
4. Updates are manual. Grab them from the releases page, because the app doesn't check for new versions of itself. Download-engine updates are a separate, optional feature.
 
## Using Downwind
 
1. **Add a link.** Paste a YouTube link on Home, or share it to Downwind from another app. Please only download content you have permission to save.
2. **Pick video or audio.** Compare quality, frame rate, format and estimated size. Simple and Advanced start with a shorter list (you can still see everything), while Full shows every option right away.
3. **Review and queue.** Check your choice and the save location, then confirm. Downloads run one at a time by default, or two if you allow it in Preferences. You can pause, resume or cancel them from the Queue.
4. **Manage your files.** Open or share them from History. Removing a history entry keeps the file. If you delete the file, you can keep the entry and download it again later.
 
There are three [experience profiles](docs/DESIGN_SYSTEM.md#experience-profile-philosophy) that control how much detail you see. Essential actions, warnings and privacy information are there in all of them. You can also choose a light, dark or OLED black theme.
 
## Android support
 
Downwind targets **Android 10 and later (API 29+)**, on **64-bit ARM (`arm64-v8a`)** only.
 
**What's been verified:** one Android 13 phone with 4 KB memory pages.

An emulator has also passed: Android 17, with the app's ARM64 code translated on a PC (offline engine tests, the background time limit, and one live download). That isn't the same as a real phone.

**What hasn't, so I don't claim support for it:**

- Android 10 to 12 (only a static check of the native code for Android 10)
- Android 14 to 16, and any real phone on Android 14 or later
- Real devices with 16 KB memory pages (a static check and an emulated run only)
- TalkBack
- Phones from other vendors

YouTube's `sig` challenge, very long downloads and expired media links haven't been exercised either. See the [full list of gaps](docs/BACKLOG.md#vg--verification-gaps).
 
## Building locally
 
The app is written in Kotlin with Jetpack Compose and Material 3, in a single Gradle module.
 
**A fresh clone won't build yet, because some required engine files are missing.** Start with the [build input inventory](docs/BUILD_INPUTS.md) and the [toolchain and testing guide](docs/TESTING.md) to prepare and verify them.
 
| Variant | What you get |
| --- | --- |
| `internal` | The downloader UI and engine, signed with the local debug key for device testing |
| `debug` | A placeholder screen with development and engine test support |
| `release` | The downloader UI and engine, packaged as an unsigned APK |
 
Once the files are in place, run these from the repository root in PowerShell. The first builds the internal APK, and the second runs the JVM tests and Android Lint.
 
```powershell
.\gradlew.bat :app:assembleInternal
.\gradlew.bat :app:testDebugUnitTest :app:lintInternal
```
 
## Project documentation
 
- [Requirements](docs/REQUIREMENTS.md) and [roadmap](docs/ROADMAP.md): the first YouTube release and longer-term plans
- [Architecture](docs/ARCHITECTURE.md) and [engine updates](docs/ENGINE_UPDATES.md): how downloads work and how engine updates are verified
- [Documentation map](docs/README.md): design decisions, test evidence and milestone history
 
The app shows up on Android as **Downwind**. The [longer public name](docs/REQUIREMENTS.md#product-identity) sets it apart from an unrelated app.
 
## Development and licensing
 
I direct development and approve milestones. AI helps with planning, coding and documentation, following the [project instructions](AGENTS.md).
 
Downwind is licensed under the **GNU General Public License, version 3 or later** ([LICENSE](LICENSE)), so you're free to modify, build and redistribute the software and its source. Third-party components keep their own licenses ([notices, desk review and source references](THIRD_PARTY_NOTICES.md)).
 
The Downwind name and logo are project branding. The logo is AI-generated from my own concept, and the project claims no copyright or license over it. This never restricts the GPL: a modified version is free to replace it.
 
See also the [Privacy Policy](PRIVACY.md) and the [changelog](CHANGELOG.md). Version names follow `YY.MM.DD-stage.revision`, with a hexadecimal month and day ([rules](docs/RELEASE_ENGINE.md#versioning)).
 
