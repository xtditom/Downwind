# Requirements

## Confirmed scope

Downwind is a native Android app (`me.ditom.downwind`) with a Kotlin and Compose interface. Support starts at Android 10 (API 29) and the initial engine and release APK target is `arm64-v8a`. YouTube is the first supported source. Processing takes place on the user's device, with network requests needed to fetch media and, later, check for or download updates.

## Functional requirements

| Area | Requirement |
| --- | --- |
| Download | Let the user submit a supported YouTube URL and start a download for content they are permitted to save. Give a clear error for invalid, unsupported or unavailable input. |
| Progress and control | Run one download at a time by default. Show real progress where available, provide cancellation, and show actionable failure messages. Report success only after the completed output is accessible to the user. |
| Local processing | Use yt-dlp with Python and a compatible JavaScript runtime and EJS components. Use FFmpeg and FFprobe for media processing and inspection. Preserve the original streams where the chosen output format allows it. |
| Storage | Save completed files where the user can access them. Contain temporary data and clean up incomplete work after cancellation, failure or interruption according to the chosen retry policy. |
| Appearance | Provide true-black OLED, standard dark and light themes with customized Material 3 controls. Preserve readability, usable touch targets and accessible labels across themes. |
| Updates | Add in-app checks for app updates from GitHub Releases. Let the user approve installation through Android. Investigate independent engine updates after the bundled proof of concept. |

## Quality requirements

- Keep the app lightweight with architecture-specific release APKs, minimal runtime dependencies, lazy engine initialization and no idle background service. Use R8 and resource shrinking where appropriate and verify the optimized release build.
- Measure APK size, installed size, memory usage and startup before setting budgets or making optimization claims. Use the same device, test data and build type for comparisons.
- Request only necessary permissions. Keep URLs, paths and engine output out of routine logs. Decide what the system can back up before persisting download data. Keep the app free of ads, accounts, backend services, analytics and hidden telemetry.
- Handle network loss, cancellation, insufficient storage and engine failure without exposing partial files as completed media. Respect Android security and storage restrictions, third-party licenses and applicable content-download permissions.
- Require 16 KB memory page compatibility before release, including the packaged native dependencies.

## Scope limits and open decisions

- The proposed first download flow covers one public, authorized video at a time. Playlists, batch jobs, authenticated downloads, additional providers and configurable parallelism are deferred. Bypassing DRM or access controls is excluded.
- Bundle the engines for the proof of concept. Runtime selection, supported output formats, retention, background behavior and modular packaging need evidence from later milestones.
- Downwind Lite and Downwind Full are long-term editions. Their feature split and packaging are open decisions.
- Distribution is planned through GitHub Releases after owner approval. The repository remains private during initial development, and GPL-3.0 remains a proposal pending review.
