# Downwind Privacy Policy

Applies to **Downwind Alpha** (the first public Alpha and later Alpha builds), version names that end in `-alpha.N`. The in-app Privacy Policy page summarizes this document. Last updated December 24, 2026. If this text and the app disagree, the app's behaviour is what counts, and that is a bug to report.

## The short version

Downwind downloads and processes videos **on your phone**. It has no account, no advertising, no analytics, no crash reporting and no Downwind server. Nothing about you or your downloads is sent to the project. The only network traffic is to YouTube and Google for the videos you ask for, and to GitHub for app and engine updates.

## What the app connects to

| Destination | When | What for |
| --- | --- | --- |
| `youtube.com` and Google's video servers (`googlevideo.com`) | When you check a link or download a video | To read the video's information, fetch YouTube's player script (it is run on your phone to unlock the stream addresses) and download the media |
| `i.ytimg.com` (YouTube's image server) | When Home, the review sheet, the Queue or History show a video picture | To fetch the picture. The **Show thumbnails** switch (Settings, Experience) turns this off, and then no picture is requested |
| `github.com` and GitHub's release-file servers (`objects.githubusercontent.com`, `release-assets.githubusercontent.com`) | Only when you tap Check or Install for an engine update, or once a day when you open the app **if you turned on** the automatic check in Settings, Engine | To read the list of engine releases and download a release you chose. Downwind verifies the update's signature before using it and never installs one by itself |
| The same GitHub servers, for **app updates** (in builds after `26.0c.12-alpha.1`; that Alpha does not check) | Once a day when you open the app, **unless you turn it off** on About, App updates; and when you tap Check now or Download there | To read Downwind's public list of releases and each release's description file, and to download a new version you chose. The file is checked against the installed app before Android is asked to install it, and nothing is downloaded or installed without your tap |

Each of these services sees what any web client shows: your **IP address**, the time, which video or file you asked for and basic request headers. Their handling of that data is governed by their own policies ([Google](https://policies.google.com/privacy), [GitHub](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement)). Your network and its DNS resolver also see which hosts the phone connects to. No other host is contacted by the app's own code. Downwind uses no account, sign-in or imported cookies, and it does not send your device identifiers, advertising ID or contacts anywhere.

## What stays on your phone

- **Settings:** your choices (profile, theme, preferences, the Alpha acknowledgement). Android may include this file in its backups; it is the only data the app lets Android back up.
- **Queue, History and paused downloads:** the links you queued, titles, sizes and data kept for a paused download. On this device only. They are excluded from backups.
- **Last failed link check:** its category, a short code, the time and whether a later check worked. No link, video ID, title or anything YouTube sent. Only the latest is kept, so that a problem can still be described after the app was closed. Excluded from backups. (In development builds after `26.0c.12-alpha.1`; that Alpha keeps the category in memory only.)
- **Video pictures:** a cache of at most 10 MiB that Android can clear.
- **Engine files:** the download engine's runtime files and any engine update you installed, in the app's private storage.
- **App updates** (builds after `26.0c.12-alpha.1`): the result of the last check, the found version's description and, if you downloaded it, the update file. In the app's private storage and excluded from backups; the file is removed once that version runs. Your on/off choice is part of Settings.
- **Downloaded files:** in `Download/Downwind` on shared storage, where other apps with access to that folder can see them. Removing a History entry does not delete the file. Uninstalling Downwind does not delete the files either.
- **Diagnostic report:** built only when you ask on the Support & Diagnostics page, shown to you in full and sent nowhere unless you copy or share it yourself. It leaves out full media links and file paths.
- **Clipboard:** read only when you press **Paste**.

## Android permissions

`INTERNET` and `ACCESS_NETWORK_STATE` (downloads and connection checks), `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_DATA_SYNC` (keeps a download running when the app is in the background), `POST_NOTIFICATIONS` (download progress and results; you can decline), `WAKE_LOCK` (keeps the phone from sleeping mid-transfer). Builds after `26.0c.12-alpha.1` add `REQUEST_INSTALL_PACKAGES`, so that you can install a Downwind update from the app: Android asks you to allow it, and asks again before every installation. The app asks for no storage, contacts, location, camera or microphone access.

## Your choices and children

You can turn off pictures, decline notifications, turn off the daily app update check, leave engine update checks off, clear the app's storage in Android settings or uninstall the app to remove everything it keeps privately. Downwind is not aimed at children and collects no personal data.

## Changes and contact

Changes are made in this file and listed in the [changelog](CHANGELOG.md). Questions and reports: the [project's issue tracker](https://github.com/xtditom/Downwind/issues). Please do not post private links or logs there.

Download only content you are allowed to save. The project's [license](LICENSE) (GPL-3.0-or-later) comes with no warranty.
