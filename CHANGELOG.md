# Changelog

Version names follow `YY.MM.DD-stage.revision` (month and day in hexadecimal; [rules](docs/RELEASE_ENGINE.md#versioning)). Android orders releases by version code, not by name. Earlier development history is in the [status history](docs/STATUS_HISTORY.md).

## 26.0c.18-alpha.1 (December 24, 2026): second public Alpha, version code 3

**Coming from `26.0c.12-alpha.1`? Install this version by hand, once.** That release does not check for new versions and cannot update itself. Open the new APK and install it over the old one; do not uninstall first. From this version on, Downwind can update itself. Offered as a [GitHub pre-release](https://github.com/xtditom/Downwind/releases/tag/v26.0c.18-alpha.1) ([release notes](docs/releases/26.0c.18-alpha.1.md)).

### Added

- In-app updates. Downwind checks GitHub for a newer version once a day when you open it (you can turn this off) and when you ask, and shows its release notes. It downloads and installs one only after you approve, checks the file against the installed app, and keeps your settings, History and files. Under About, App updates.

### Fixed

- Videos with several audio tracks, such as an original with dubs, showed "This video has no formats supported by this build." They now offer their choices with the original audio (or YouTube's default when no track is marked original). Choosing another language is not possible yet.
- When YouTube refused a link check, the app said the video was private, age-restricted or live, or blamed the connection or the engine. It now says that YouTube refused the request and to wait before trying again.
- After YouTube refuses a link check or a download, the queue no longer starts waiting downloads until you start or resume it. Downloads already running carry on, and a refused download stays resumable.
- Support & Diagnostics still called Downwind unpublished.

### Changed

- The first-launch notice is shown once more, because the app now contacts GitHub for update checks. A new permission, to request installing packages, is used only for Downwind's own updates.
- Support & Diagnostics keeps the latest failed link check after the app closes: its category, a short code, the time and whether a later check worked. No link or title is stored.

### Alpha notes

- Downwind is not registered with Google's Android developer verification. As Google's rollout reaches a device, installing or updating it may need Android's advanced flow or ADB ([record](docs/RELEASE_ENGINE.md#android-developer-verification)).
- The app cannot end an installation that Android is still checking; restarting the phone is the advised recovery, and it has not been tried during a stalled check.
- The first link check after installing or updating can fail with "Could not reach YouTube securely"; trying again worked ([DEF-19](docs/BACKLOG.md#def--unresolved-defects)).

## 26.0c.12-alpha.1 (December 18, 2026): first public Alpha, version code 2

Offered as a GitHub pre-release ([release notes](docs/releases/26.0c.12-alpha.1.md)).

### What the app does

- Saves a single public YouTube video as video or audio on your phone, from a pasted or shared link, to `Download/Downwind`. Everything is processed on the device; there is no account, advertising, analytics or Downwind server.
- A download queue with pause, resume and cancel, one download at a time or two by preference, a History, and notifications that keep downloads running in the background.
- Quality, frame rate and format choices, with three experience profiles (Simple, Advanced, Full), light, dark and OLED themes, accent colours and an optional daily engine update check.
- Support & Diagnostics with a report you review before sharing; in-app Privacy Policy and Licenses.

### Alpha notes

- A one-time Alpha acknowledgement appears before first use.
- The Licenses page now includes the notices for the libraries built into Python (libffi, bzip2, XZ Utils, Zstandard, HACL*, SQLite and the code CPython incorporates), and the full GPL-3.0 text.
- Licensed under GPL-3.0-or-later; see [PRIVACY.md](PRIVACY.md) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
- Stabilization: another job's pending file can no longer be removed by a clean-up after a restart; smaller packaging (about 2.5 %).
- **Known limits:** verified on one Android 13 phone only. Android 17 passed on an emulator with translated ARM64 code, not on a real phone. Android 10 to 12 (static check only for 10), 14 to 16, real 16 KB-page devices, TalkBack and other vendors are unverified; YouTube's `sig` challenge, very long downloads and expired media links were not exercised. The first release-signed build cannot update a development-signed install (uninstall first).

## 2026-12-03 · Phase 1.1 project foundation

- Added project documentation covering phase boundaries, requirements, proposed architecture, acceptance criteria, verification and development instructions.
- Engine integration, downloader functionality, custom themes, app updates and licensing decisions were tracked as future work.
