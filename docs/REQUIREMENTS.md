# Requirements

## Product vision

A lightweight, privacy-focused, non-commercial and open-source Android media downloader that does all its work on the device: no ads, accounts, backend, analytics or hidden telemetry. It starts with YouTube. A professional interface and visual identity of its own come before the first public release. After that release is ready it grows to other media platforms behind the same link, queue and history experience. Downwind Lite and Downwind Full are a possible later split.

## Product identity

- The public product name is **Downwind Media Downloader**, chosen because an unrelated application already uses the name Downwind. The README heading, a future website, release announcements and distribution use it.
- The Android application label, the in-app wordmark and the GitHub repository name stay **Downwind**.
- Unchanged: the application ID `me.ditom.downwind`, repository URLs, namespaces, technical identifiers and storage paths (for example `Download/Downwind` and export file names).
- This is a branding decision by the owner, not a verified legal or trademark conclusion.

## Confirmed scope

Downwind is a native Android app (`me.ditom.downwind`) with a Kotlin and Compose interface. Support starts at Android 10 (API 29) and the initial engine and release APK target is `arm64-v8a`. YouTube is the first supported source and the only one in the initial release. Other media platforms follow once that release is ready. Processing takes place on the user's device, with network requests needed to fetch media and, later, check for or download updates.

## Functional requirements

| Area | Requirement |
| --- | --- |
| Download | Let the user submit a supported YouTube URL and start a download for content they are permitted to save. Give a clear error for invalid, unsupported or unavailable input. |
| Input | One link field, Paste action and Android share target serve every supported platform. Nothing downloads before the user reviews it. The clipboard is read only when the user asks. |
| Progress and control | Run one download at a time by default; Preferences offers "Downloads at the same time", 1 or 2 ([DEC-24](BACKLOG.md#closed)). Show real progress where available, provide cancellation, and show actionable failure messages. Report success only after the completed output is accessible to the user. |
| Experience | Offer Simple, Advanced and Full profiles that differ in how much they show, never in what the app can do. Ask once, recommend Simple, and let the user change it at any time without affecting downloads or the selected format ([design system](DESIGN_SYSTEM.md#approved-decisions)). |
| Local processing | Use yt-dlp with Python and a compatible JavaScript runtime and EJS components. Use FFmpeg and FFprobe for media processing and inspection. Preserve the original streams where the chosen output format allows it. |
| Storage | Save completed files where the user can access them. Contain temporary data and clean up incomplete work after cancellation, failure or interruption according to the chosen retry policy. |
| Preferences | Let the user choose what is selected first (media type, quality, frame rate, file format) and where the app opens. A preference never removes a choice, changes a confirmed download or starts one. |
| Appearance | Provide true-black OLED, standard dark and light themes. See [design intentions](#design-intentions). |
| Support | Settings > Support & Diagnostics shows what can be checked on the phone, recent failures and what to try, builds a diagnostic report only on request from a closed list of non-personal fields, and points to the public GitHub issue tracker. It collects, uploads and changes nothing on its own, and says what it cannot know ([design](DESIGN_SYSTEM.md#support--diagnostics)). |
| Updates | The app checks GitHub Releases for a newer version of itself once a day on opening (on by default, can be turned off) and on request. It offers only the installed release stage or a more mature one, downloads and installs only after the user approves each, and Android asks again ([design](ARCHITECTURE.md#app-updates); built, not yet in a release). Signed yt-dlp updates with rollback exist; looking for one on opening the app is opt-in and never installs. |

## Quality requirements

- Keep the app lightweight with architecture-specific release APKs, minimal runtime dependencies, lazy engine initialization and no idle background service. Use R8 and resource shrinking where appropriate and verify the optimized release build.
- Measure APK size, installed size, memory usage and startup before setting budgets or making optimization claims. Use the same device, test data and build type for comparisons.
- Network destinations (stated in the in-app Privacy Policy summary since 1.2E.30C Stage 4): YouTube for lookup and media, `i.ytimg.com` for video pictures (the **Show thumbnails** switch turns this off; on by default, since 1.2E.30C Stage 3), and GitHub only when the user checks for engine updates. Request only necessary permissions. Keep URLs, paths and engine output out of routine logs. Decide what the system can back up before persisting download data. Keep the app free of ads, accounts, backend services, analytics and hidden telemetry.
- Handle network loss, cancellation, insufficient storage and engine failure without exposing partial files as completed media. Respect Android security and storage restrictions, third-party licenses and applicable content-download permissions.
- Require 16 KB memory page compatibility before release, including the packaged native dependencies.

## Design intentions

- The application structure and interaction design of 1.2E.30A are approved ([design system](DESIGN_SYSTEM.md)). The owner approved the AeroFlow Fusion visual identity for Phase 1.2E.30C, which is built and closed as the UI/UX foundation; exact colours, spacing and timings stay provisional and are refined incrementally under owner direction ([status](DESIGN_SYSTEM.md#visual-identity-aeroflow-fusion-phase-12e30c)).
- 1.2E.30C covered customized Material 3, the project's own identity, true-black OLED and the user-visible text moved into resources. Its accessibility pass covered semantics, target sizes, keyboard order and small screens; a screen-reader (TalkBack) pass was deferred by the owner and remains open.
- Do not imitate another application's proprietary interface.
- Preserve readability, usable touch targets and accessible labels across themes. Offer only settings that work.
- The redesign replaces screens without substantial changes to the engine or download management ([boundaries](ARCHITECTURE.md#application-layer-and-platform-boundary)).

## Scope limits and open decisions

- The first release covers one public, authorized video per link. Playlists, batch jobs, authenticated downloads and additional platforms are deferred. Parallelism is limited to the one preference above (at most 2); higher limits are deferred until evidence supports them ([IMP-30](BACKLOG.md#imp--improvements-and-deferred-features)). Bypassing DRM or access controls is excluded.
- The engines are bundled with the app. The runtime, output formats, retention and background behavior were settled by later milestones ([decisions](ARCHITECTURE.md#decisions-and-reasons)); modular packaging is still open.
- Downwind Lite and Downwind Full are long-term editions. Their feature split and packaging are open decisions.
- Distribution is through GitHub Releases, each release after owner approval. The repository is public, so every push is publication. The license is GPL-3.0-or-later ([DEC-02](BACKLOG.md#dec--pending-owner-decisions)). The app is not registered with Android developer verification ([limitation and decision](RELEASE_ENGINE.md#android-developer-verification)).
