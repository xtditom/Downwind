# Requirements

## Product vision

A lightweight, privacy-focused, non-commercial and open-source Android media downloader that does all its work on the device: no ads, accounts, backend, analytics or hidden telemetry. It starts with YouTube. A professional interface and visual identity of its own come before the first public release. After that release is ready it grows to other media platforms behind the same link, queue and history experience. Downwind Lite and Downwind Full are a possible later split.

## Confirmed scope

Downwind is a native Android app (`me.ditom.downwind`) with a Kotlin and Compose interface. Support starts at Android 10 (API 29) and the initial engine and release APK target is `arm64-v8a`. YouTube is the first supported source and the only one in the initial release. Other media platforms follow once that release is ready. Processing takes place on the user's device, with network requests needed to fetch media and, later, check for or download updates.

## Functional requirements

| Area | Requirement |
| --- | --- |
| Download | Let the user submit a supported YouTube URL and start a download for content they are permitted to save. Give a clear error for invalid, unsupported or unavailable input. |
| Input | One link field, Paste action and Android share target serve every supported platform. Nothing downloads before the user reviews it. The clipboard is read only when the user asks. |
| Progress and control | Run one download at a time by default. Show real progress where available, provide cancellation, and show actionable failure messages. Report success only after the completed output is accessible to the user. |
| Experience | Offer Simple, Advanced and Full profiles that differ in how much they show, never in what the app can do. Ask once, recommend Simple, and let the user change it at any time without affecting downloads or the selected format ([design system](DESIGN_SYSTEM.md#approved-decisions)). |
| Local processing | Use yt-dlp with Python and a compatible JavaScript runtime and EJS components. Use FFmpeg and FFprobe for media processing and inspection. Preserve the original streams where the chosen output format allows it. |
| Storage | Save completed files where the user can access them. Contain temporary data and clean up incomplete work after cancellation, failure or interruption according to the chosen retry policy. |
| Appearance | Provide true-black OLED, standard dark and light themes. See [design intentions](#design-intentions). |
| Updates | Add in-app checks for app updates from GitHub Releases. Let the user approve installation through Android. Signed yt-dlp updates with rollback exist; app updates do not. |

## Quality requirements

- Keep the app lightweight with architecture-specific release APKs, minimal runtime dependencies, lazy engine initialization and no idle background service. Use R8 and resource shrinking where appropriate and verify the optimized release build.
- Measure APK size, installed size, memory usage and startup before setting budgets or making optimization claims. Use the same device, test data and build type for comparisons.
- Request only necessary permissions. Keep URLs, paths and engine output out of routine logs. Decide what the system can back up before persisting download data. Keep the app free of ads, accounts, backend services, analytics and hidden telemetry.
- Handle network loss, cancellation, insufficient storage and engine failure without exposing partial files as completed media. Respect Android security and storage restrictions, third-party licenses and applicable content-download permissions.
- Require 16 KB memory page compatibility before release, including the packaged native dependencies.

## Design intentions

- The application structure and interaction design of 1.2E.30A are approved ([design system](DESIGN_SYSTEM.md)). The visual design is not: default Material 3 styling and generic or provisional icons are placeholders. System, light and standard dark exist; OLED does not.
- The next intended milestone, subject to owner approval, is professional UI/UX design and visual identity: customized Material 3, the project's own identity, true-black OLED, the remaining text moved into resources and an accessibility pass including screen readers and small screens.
- Do not imitate another application's proprietary interface.
- Preserve readability, usable touch targets and accessible labels across themes. Offer only settings that work.
- The redesign replaces screens without substantial changes to the engine or download management ([boundaries](ARCHITECTURE.md#application-layer-and-platform-boundary)).

## Scope limits and open decisions

- The first release covers one public, authorized video per link. Playlists, batch jobs, authenticated downloads, additional platforms and configurable parallelism are deferred. Bypassing DRM or access controls is excluded.
- The engines are bundled with the app. The runtime, output formats, retention and background behavior were settled by later milestones ([decisions](ARCHITECTURE.md#decisions-and-reasons)); modular packaging is still open.
- Downwind Lite and Downwind Full are long-term editions. Their feature split and packaging are open decisions.
- Distribution is planned through GitHub Releases after owner approval. The repository is public, so every push is publication. No license has been chosen; GPL-3.0 remains a proposal pending review.
