# Instructions for Downwind

## Source of truth

The repository, not any conversation or agent memory, holds the project's state. A new contributor must be able to continue from it alone.

- **The repository is the single source of truth for development.** Conversation history, agent memory and `.native-work/` must never be the only record of an important decision, approved requirement, architecture change, milestone status, verification result, limitation or deferred item. Write it in the matching document in the same change that learns it.
- [STATUS](docs/STATUS.md) is what is true now; [STATUS_HISTORY](docs/STATUS_HISTORY.md) and the phase evidence documents record what was true then and are not rewritten to match later results. The [documentation map](docs/README.md) says which is which. If a document disagrees with the code or STATUS, verify, then correct the stale one.
- [BACKLOG](docs/BACKLOG.md) is the authoritative register of open release blockers, defects, verification gaps, improvements, technical debt and owner decisions. Proactively find unresolved issues, give each a stable ID and priority and propose a target milestone. A closed row needs linked evidence. Specialist documents keep the technical explanation and link to the ID.
- [BUILD_INPUTS](docs/BUILD_INPUTS.md) lists the build inputs that are not in Git, how to verify, archive and restore them, and what must never leave the machine. Update it and its manifest with any pin change. Approved, non-sensitive inputs are backed up with `python tools/build-inputs/build_inputs.py backup` as versioned ZIPs in the owner's synchronized Google Drive folder; run it only when the owner asks, never add restricted material (third-party player code, private replay fixtures, private logs, credentials, cookies, signing keys, sensitive device evidence), and never delete or overwrite a backup version. Encryption is optional.
- After each approved milestone, move the previous checkpoint from STATUS to the history, then update the documents whose facts changed: [requirements](docs/REQUIREMENTS.md) for scope and intentions, [architecture](docs/ARCHITECTURE.md) for decisions and their reasons, [roadmap](docs/ROADMAP.md), [testing](docs/TESTING.md), [release blockers](docs/RELEASE_ENGINE.md#open-blockers) and the BACKLOG rows. State each fact once and link to it.
- Say precisely what a piece of work is: *implemented*, *verified* (with the evidence), *approved*, *provisional*, *deferred* or *unverified*. Never present an unverified item as done.
- Record owner decisions where they apply, in the repository, in the same change that acts on them. Anything learned about the build or the test device that the next contributor needs belongs in the testing guide.
- Keep credentials, private information, sensitive logs, signed URLs and conversation transcripts out of every document.

## Owner approval

Ask before: starting a milestone or widening one; any significant product, architecture, security, dependency, licensing or release decision; adding or upgrading a dependency or changing an engine pin; changing the architecture substantially, the application ID, the minimum SDK or the release target; adding a media platform; creating signing keys; running the native-engine CI workflow; V8 device test runs, live YouTube requests and new reference-player captures; copying private artifacts to external storage, sharing them or configuring cloud access; deleting or moving existing development artifacts, including anything in `.native-work/`; committing, pushing, releasing or publishing. An approval covers the work it names, not later work. Decisions still open are listed in [release engine](docs/RELEASE_ENGINE.md#open-decisions-for-the-owner).

## Scope and project decisions

- Start milestone work with [the current checkpoint](docs/STATUS.md) and Git status. Consult only relevant sections of [requirements](docs/REQUIREMENTS.md), [architecture](docs/ARCHITECTURE.md), [roadmap](docs/ROADMAP.md) and [testing guide](docs/TESTING.md) as needed; reuse current, verified context. Work within the owner-approved milestone and prefer focused, independently testable milestones. Ask before widening scope, integrating unapproved dependencies or publishing anything.
- Keep Kotlin, Jetpack Compose with customized Material 3 and a single Gradle application module initially. Preserve the application ID `me.ditom.downwind`, the Android 10 (API 29) minimum and the initial `arm64-v8a` release target unless the owner approves a change.
- Keep media processing on-device. Downwind is non-commercial and has no ads, accounts, backend, analytics or hidden telemetry. Limit the initial downloader to YouTube and respect content permissions and Android security controls.
- Other media platforms come after the initial YouTube release is ready; each needs owner approval. All platforms share one link input, paste and share flow. Keep platform-specific logic out of the reusable UI, queue and history. [Boundaries](docs/ARCHITECTURE.md#application-layer-and-platform-boundary)
- Experience profiles follow the permanent [profile philosophy](docs/DESIGN_SYSTEM.md#experience-profile-philosophy): Simple, Advanced and Full differ in depth of reading, never in essential functions, warnings, errors or privacy information, and `ExperienceRules.kt` is the one source of that behaviour.
- The current UI is a functional foundation, not the final design. A later redesign must be able to replace screens without substantial changes to the engine or download management.
- The repository is public, so treat every commit and push as publication. The license is GPL-3.0-or-later ([DEC-02](docs/BACKLOG.md#dec--pending-owner-decisions)); the dependency and distribution review is a desk review, and adding or changing a dependency means re-running it.

## Usage and context efficiency

- Treat subscription usage, API tokens, context and owner time as limited resources. Define the concrete outcome and acceptance criteria; use the shortest sufficient path. Act directly on simple tasks; plan briefly for complex ones.
- Use targeted searches, line ranges and diffs. Avoid whole-directory reads, full histories and logs; exclude generated files, dependencies, caches, binaries and large fixtures unless needed. Cap command output and retain detailed diagnostics locally.
- Reuse current context, existing code, scripts, fixtures, verified evidence and compatible build artifacts. Refresh only changed or uncertain facts. Prefer incremental builds and cached dependencies. Do not repeat completed research, tests, scans or builds without a concrete reason.
- Test affected behavior and risks first; expand verification only when required. Skip unnecessary native builds, device runs, benchmarks and profiling. Never omit required correctness or security checks.
- Batch related commands; avoid redundant tool calls, frequent polling, broad research and parallel agents without a clear benefit. Diagnose failures before retrying; do not repeat unchanged failing approaches.
- Prefer medium reasoning for routine work and high for complex debugging, architecture, native ABI, security or consequential uncertainty. Advise the owner when changing effort is worthwhile; do not assume control of model settings.
- Keep context compact. Maintain a concise docs/STATUS.md checkpoint with outcomes, essential evidence, blockers and next action. Near context limits use supported compaction or resume from the checkpoint, not lengthy transcripts. On metered API access, prefer fresh checkpoint-based sessions over unnecessarily large histories. Do not invent usage or cost figures.
- Report outcomes, meaningful changes, tests, gaps and necessary decisions concisely. Link evidence instead of copying long logs; avoid duplicate summaries and verbose progress narration.
- Complete the approved outcome before stopping. Do not create speculative milestones, redundant approval gates, unrelated refactors or additional experiments. Any extra work must address a specific acceptance criterion or material risk. Stop at completion or a genuine blocker. Efficiency never overrides correctness, security, privacy, evidence integrity or existing approval boundaries.

## Engineering

- Prioritize reliability, security, privacy, small size and maintainability. Prefer native Android APIs, existing code and small, independently testable changes. Add abstractions or dependencies only when a concrete need justifies them.
- Keep UI, download coordination, engine code and storage responsibilities separate inside `:app`. Keep engine-specific code and output parsing out of Compose. Run one download at a time by default; the user may allow up to the owner-approved limit (currently 2, [DEC-24](docs/BACKLOG.md#closed)), and no more than that run at once. Initialize the engine only when needed.
- Use engine-reported progress or an indeterminate status when progress is unknown. Report success only after the final file has been saved. Never simulate production progress, suppress failures to pass a build or leave a user with a misleading status.
- Avoid unnecessary re-encoding and background services. Clean up temporary files and partial exports predictably. Preserve working behavior when adding features or changing engine versions.
- Pin engine and dependency versions. Verify compatibility and licenses against trusted upstream sources, and record artifact provenance and required notices. Verify artifact integrity with SHA-256 against authenticated upstream digests where available and record any verification gap. Checksums alone cannot establish authenticity. Require authenticity verification before activating independently downloaded engines. Treat 16 KB page-size support as a release requirement.
- Keep credentials, signing keys, private data, full download URLs and sensitive logs out of source control, reports and diagnostic output. Review manifest permissions and Android backup rules when adding storage or background behavior. Investigate unexpected permissions, unexpected network requests and any third-party telemetry found in the app or its dependencies.

## Verification and handoff

- Inspect Git status and preserve the working baseline before editing. Run the checks appropriate to the change and record what actually ran, the device or variant tested, failures and any gaps.
- Verify user-facing behavior through its normal entry point. Measure the APK file size and installed application size separately for debug and release builds as they become available, and label each result with its build variant and ABI. Measure memory and startup before claiming performance gains. Never invent APIs, compatibility, test results or benchmarks.
- Keep documentation concise and label requirements, proposals, observed behavior and open questions accurately. Explain decisions and tradeoffs in language the project owner can follow.
- Follow explicit approval gates for implementation, commits, pushes and releases. Update [the checkpoint](docs/STATUS.md) when completing each approved milestone. Update other relevant docs when approved behavior or verification status changes.
