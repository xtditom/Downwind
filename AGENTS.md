# Instructions for Downwind

## Scope and project decisions

- Read [the current checkpoint](docs/STATUS.md), [requirements](docs/REQUIREMENTS.md), [architecture](docs/ARCHITECTURE.md), [roadmap](docs/ROADMAP.md) and [testing guide](docs/TESTING.md) before starting milestone work. Work within the owner-approved milestone. Ask before widening scope, integrating unapproved dependencies or publishing anything.
- Keep Kotlin, Jetpack Compose with customized Material 3 and a single Gradle application module initially. Preserve the application ID `me.ditom.downwind`, the Android 10 (API 29) minimum and the initial `arm64-v8a` release target unless the owner approves a change.
- Keep media processing on-device. Downwind is non-commercial and has no ads, accounts, backend, analytics or hidden telemetry. Limit the initial downloader to YouTube and respect content permissions and Android security controls.
- Keep the repository private during initial development. GPL-3.0 is a proposal pending a review of the exact dependencies and distribution method.

## Engineering

- Prioritize reliability, security, privacy, small size and maintainability. Prefer native Android APIs, existing code and small, independently testable changes. Add abstractions or dependencies only when a concrete need justifies them.
- Keep UI, download coordination, engine code and storage responsibilities separate inside `:app`. Keep engine-specific code and output parsing out of Compose. Start with one active download and initialize the engine only when needed.
- Use engine-reported progress or an indeterminate status when progress is unknown. Report success only after the final file has been saved. Never simulate production progress, suppress failures to pass a build or leave a user with a misleading status.
- Avoid unnecessary re-encoding and background services. Clean up temporary files and partial exports predictably. Preserve working behavior when adding features or changing engine versions.
- Pin engine and dependency versions. Verify compatibility and licenses against trusted upstream sources, and record artifact provenance and required notices. Verify artifact integrity with SHA-256 against authenticated upstream digests where available and record any verification gap. Checksums alone cannot establish authenticity. Require authenticity verification before activating independently downloaded engines. Treat 16 KB page-size support as a release requirement.
- Keep credentials, signing keys, private data, full download URLs and sensitive logs out of source control, reports and diagnostic output. Review manifest permissions and Android backup rules when adding storage or background behavior. Investigate unexpected permissions, unexpected network requests and any third-party telemetry found in the app or its dependencies.

## Verification and handoff

- Inspect Git status and preserve the working baseline before editing. Run the checks appropriate to the change and record what actually ran, the device or variant tested, failures and any gaps.
- Verify user-facing behavior through its normal entry point. Measure the APK file size and installed application size separately for debug and release builds as they become available, and label each result with its build variant and ABI. Measure memory and startup before claiming performance gains. Never invent APIs, compatibility, test results or benchmarks.
- Keep documentation concise and label requirements, proposals, observed behavior and open questions accurately. Explain decisions and tradeoffs in language the project owner can follow.
- Follow explicit approval gates for implementation, commits, pushes and releases. Update [the checkpoint](docs/STATUS.md) when completing each approved milestone. Update other relevant docs when approved behavior or verification status changes.
