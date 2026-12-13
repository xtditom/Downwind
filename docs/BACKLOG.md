# Backlog

The authoritative register of what is still open: release blockers, defects, verification gaps, improvements, technical debt and pending owner decisions. It records **status, priority, target and the link to the evidence**. Technical explanations stay in the specialist documents linked from each row, and each fact is stated here once.

Created in Phase 1.2E.31.0 (December 12, 2026) from a review of the current documents and the phase records. Historical records in [STATUS_HISTORY](STATUS_HISTORY.md) and the phase documents are **not** rewritten when an item closes. This register carries the later result.

## How to use it

- **IDs are stable.** `RB` release blocker, `DEF` unresolved defect, `VG` verification gap, `IMP` improvement or deferred feature, `TD` technical debt, `DEC` pending owner decision. Never reuse an ID. A closed row keeps its ID.
- **Priority.** `P0` blocks any release. `P1` high: real risk to data, the core download path or an approved milestone. `P2` medium. `P3` low or cosmetic.
- **State.** `Open`, `Partly addressed`, `Deferred` (the owner chose to postpone it), `Proposed` (waits for a decision), `Closed`.
- **Closing a row needs evidence.** Move it to [Closed](#closed) with the commit or phase and a link to the record that shows the result (a test, a measurement, a decision in the repository). A gap that turns out to be moot is closed by the owner, with the reason.
- **New findings** get an ID in the change that finds them. A fact that exists only in conversation or only in `.native-work/` is not recorded ([AGENTS](../AGENTS.md#source-of-truth)).
- **Targets are provisional** except E31.0, until the owner approves that milestone's scope. A target says where the item is proposed to be handled, not that the work is approved.

### Milestone key

| Target | Scope (provisional) |
| --- | --- |
| **E31.0** | Knowledge management and artifact preservation (approved) |
| **Early technical assessment** | A short desk assessment before E31.1 (RB-07, Android 17 and native libraries). Findings go in this register and the architecture document. A device run needs its own approval |
| **E31.1** | Home, media preview, format selection and thumbnail recovery |
| **E31.2** | Navigation, Extras and the related accessibility and adaptive-layout work |
| **E31.3** | Queue, History and the unexplained History-entry disappearance |
| **E31.4** | Settings, experience and appearance refinements, including the Custom accent picker (its hue strip is done, [IMP-01](#closed)) |
| **E31.5** | Relevant regression testing and milestone closure |
| **Build prep** | Fresh-clone reproducibility, external build inputs, relevant packaging debt |
| **Performance** | Baseline Profiles and further evidence-based optimisation |
| **Release prep** | Signing, licensing, notices, Android compatibility, distribution ([roadmap 1.5](ROADMAP.md)) |
| **Future** | Cookies, presets, playlists, subtitles, backup and restore, command configuration, other platforms |

## Totals

Priority columns count the rows still in the register (not the closed ones). A "Partly addressed" or "Partly decided" row counts as open.

| Category | Registered | Closed | Open or partly addressed | Proposed | Deferred | P0 | P1 | P2 | P3 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| RB release blockers | 10 | 0 | 10 | 0 | 0 | 6 | 3 | 1 | 0 |
| DEF unresolved defects | 3 | 0 | 3 | 0 | 0 | 0 | 1 | 2 | 0 |
| VG verification gaps | 30 | 2 | 28 | 0 | 0 | 0 | 3 | 12 | 13 |
| IMP improvements and deferred features | 19 | 1 | 0 | 0 | 18 | 0 | 0 | 3 | 15 |
| TD technical debt | 10 | 0 | 10 | 0 | 0 | 0 | 0 | 4 | 6 |
| DEC pending owner decisions | 15 | 5 | 0 | 10 | 0 | 0 | 4 | 4 | 2 |
| **All** | **87** | **8** | **51** | **10** | **18** | **6** | **11** | **26** | **36** |

## Important items that deserve earlier attention

1. **RB-07, Android 17 and CPython's `dlopen`** (assigned to the early technical assessment, before E31.1). The app targets SDK 37 and CPython loads extension modules from private writable storage. If Android 17 forbids that, the engine's packaging changes. That would be an architecture decision, so find out before more UI work depends on the current layout. A research pass is cheap; a device test needs Android 17.
2. **RB-03 and DEC-03, the logo licence.** The repository is public and already contains the logo. An unconfirmed licence is a publication risk today, not only a release-day task.
3. **DEC-01, the signing key.** `internal` is signed with the debug key. Any build signed with a real key later cannot update it in place, so testers would have to uninstall and lose data. Decide before the first external test build.
4. **RB-09 and VG-25, preservation of the build inputs.** The four CI archives exist nowhere else (the CI artifacts expired after 3 days). The owner reports that the three archives are synchronized to Google Drive ([BUILD_INPUTS](BUILD_INPUTS.md#backup-to-google-drive)). Until one of them has been restored from Drive on a clean location (VG-25), the cloud copy is unproven, and the fresh-clone build is still not run.
5. **DEF-01, the vanished History entry.** It is possible data loss with no cause found. Start E31.3 by adding a local, private record of removals (no telemetry), so a recurrence can be explained.
6. **VG-09, the instrumented device suite.** It has not run since 1.2E.28, and the Queue, History and Home code has changed since. Run it once on the Infinix before E31.3 touches the queue and History code, so later failures are attributable. It needs approval and the usual restore of the owner's installation.
7. **VG-13, a live `sig` challenge.** All admitted players so far carried `n` only. YouTube changes without notice, so check once with a live request (needs approval) before relying on the engine for anything public.
8. **TD-01.** The release build asks for three inputs it never packages. Removing that shrinks what a fresh clone must obtain. Small, and best done with Build prep.

## RB · Release blockers

Detail and wording of each blocker: [release engine](RELEASE_ENGINE.md#open-blockers).

| ID | Title | Pri | State | Target | Dependencies and approvals | Evidence | Closure |
| --- | --- | --- | --- | --- | --- | --- | --- |
| RB-01 | No release signing key or signing configuration | P0 | Open | Release prep | DEC-01. Creating keys needs owner approval | [RELEASE_ENGINE](RELEASE_ENGINE.md#open-blockers) | |
| RB-02 | Licence and notice review not done: AndroidX, Compose and Guava notices unchecked, FFmpeg, OpenSSL and wheel texts not re-compared with upstream, four icons need their notice | P0 | Open | Release prep | DEC-02 | [RELEASE_ENGINE](RELEASE_ENGINE.md#open-blockers), [icons](RELEASE_ENGINE.md#bundled-icons) | |
| RB-03 | Logo authorship and licence unconfirmed | P0 | Open | Release prep, **earlier** (see above) | DEC-03, owner confirmation | [RELEASE_ENGINE](RELEASE_ENGINE.md#bundled-icons) | |
| RB-04 | Real engine never run on Android 10 (API 29); only the refusal path ran, on x86_64 | P0 | Open | Release prep | An ARM64 Android 10 device or image (DEC-13) | [RELEASE_ENGINE](RELEASE_ENGINE.md#android-compatibility-phase-12e26) | |
| RB-05 | 16 KB page size: static check only, no 16 KB device or emulator run | P0 | Open | Release prep | A 16 KB environment (DEC-13). Required for release ([AGENTS](../AGENTS.md#engineering)) | [RELEASE_ENGINE](RELEASE_ENGINE.md#open-blockers) | |
| RB-06 | Android 14 and later: foreground-service time limits untested (test device is API 33); includes the Android 15 limit | P1 | Open | Release prep | An Android 14+ device (DEC-13) | [RELEASE_ENGINE](RELEASE_ENGINE.md#open-blockers), [downloads](DOWNLOAD_CAPABILITIES.md#not-verified) | |
| RB-07 | Android 17 (target SDK) read-only rule for native libraries versus CPython's `dlopen` from private writable storage: untested | P0 | Open | **Early technical assessment** (before E31.1); device test in Release prep | May change engine packaging, an architecture decision | [RELEASE_ENGINE](RELEASE_ENGINE.md#open-blockers) | |
| RB-08 | Two clean release builds never compared; no reproducibility statement | P1 | Open | Build prep | Needs RB-09 and TD-01 first | [RELEASE_ENGINE](RELEASE_ENGINE.md#open-blockers), [roadmap](ROADMAP.md) | |
| RB-09 | Build inputs: no fresh-clone build has used the restore procedure | P1 | **Partly addressed in E31.0**: manifest, verification, restore and ZIP backup tools, three archives, an owner-reported copy in Google Drive. Still open: restoring from that copy (VG-25) and a fresh-clone build | Build prep | DEC-14. The public build must not depend on the private Drive ([BUILD_INPUTS](BUILD_INPUTS.md)) | [BUILD_INPUTS](BUILD_INPUTS.md), [RELEASE_ENGINE](RELEASE_ENGINE.md#open-blockers) | |
| RB-10 | Visual design is a foundation, not final (E30): owner-led refinement, accessibility pass and Realme run remain | P2 | Open | E31.1 to E31.4 | Owner-led. Linked rows: IMP-01 to IMP-04, VG-01 to VG-03 | [STATUS](STATUS.md), [design system](DESIGN_SYSTEM.md) | |

## DEF · Unresolved defects

| ID | Title | Pri | State | Target | Dependencies and approvals | Evidence | Closure |
| --- | --- | --- | --- | --- | --- | --- | --- |
| DEF-01 | The owner's History entry (a 1080p60 download) vanished during Stage 5A. No cause established, not reproduced in ten force-stop and in-place install cycles; it is unknown whether it was removed by hand | P1 | Open | E31.3 | Start with a local removal record (DEC not needed; no telemetry). Device runs need approval. *Inspected December 12, 2026 (Home and Downloads refinement; no cause found, not resolved):* the only code that removes an entry is `removeHistory` (the user's confirmed Remove, now a visible button) and the 500-entry limit trim in `DownloadHistory.add`; `list()` also skips, without deleting, any entry file that fails validation, which would hide it. Delete from device keeps the entry. Evidence is still needed | [STATUS](STATUS.md), [Stage 5B](STATUS_HISTORY.md#historical-phase-12e30c-stage-5b-checkpoint) item 7 | |
| DEF-02 | A thumbnail placeholder stayed about five minutes while the phone was online, until the app was left and re-entered; cause not established | P2 | Open | E31.1 | See VG-04 | [STATUS](STATUS.md), [Stage 5B](STATUS_HISTORY.md#historical-phase-12e30c-stage-5b-checkpoint) | |
| DEF-03 | Owner-observed problems with file deletion and externally moved files, not yet investigated. The 348 MB 1440p60 WebM that was missing on December 13, 2026 is **not** part of this: the owner confirmed they deleted it intentionally through Downwind (its entry correctly reads File unavailable) | P2 | Open | E31.3 | A separate focused investigation, approved first; no storage redesign in the meantime. Related: DEF-01 | [STATUS](STATUS.md), [design system](DESIGN_SYSTEM.md#home-and-downloads-refinement) | |

## VG · Verification gaps

Reconciled against later results ([notes](#reconciliation-notes)). A gap listed in an earlier checkpoint that a later one closed is not repeated here.

| ID | Title | Pri | State | Target | Dependencies and approvals | Evidence | Closure |
| --- | --- | --- | --- | --- | --- | --- | --- |
| VG-01 | TalkBack and screen-reader pass (deferred by the owner), including keyboard order of the review sheet and format rows | P1 | Open | E31.2 | Owner time on a device | [design system](DESIGN_SYSTEM.md), [Stage 5B](STATUS_HISTORY.md#historical-phase-12e30c-stage-5b-checkpoint) | |
| VG-02 | Real accessibility bounds of the dock cannot be measured with `uiautomator` (it clips 108 px short of the edge). Visual size and taps were checked | P3 | Open | E31.2 | A TalkBack or Accessibility Scanner pass; part of VG-01 | [TESTING](TESTING.md), [Stage 5B](STATUS_HISTORY.md#historical-phase-12e30c-stage-5b-checkpoint) | |
| VG-03 | Realme C25s (second device) not run for E30; includes the Welcome screen on any device but the Infinix | P2 | Open | E31.5 | The phone, owner approval to install | [STATUS](STATUS.md) | |
| VG-04 | Thumbnail retry counts (30 s, 2 min, 10 min; pause after five failures) proven by JVM tests only, never counted on a device; offline 404 case | P2 | Open | E31.1 | With DEF-02 | [STATUS](STATUS.md) | |
| VG-05 | Haptics never felt or measured | P3 | Open | E31.4 | A device | [STATUS](STATUS.md) | |
| VG-06 | Reduced and Off motion seen only on Home, Downloads and Extras; dock and segmented-marker fades implemented but not seen | P3 | Open | E31.2 | | [STATUS](STATUS.md) | |
| VG-07 | Residual screen checks: density on About, Privacy and Licenses; Show thumbnails off in Queue and History; the Source code entry scroll; Back from Privacy or Licenses opened straight from Extras. Stage 5A's representative appearance sweep covered the rest | P3 | Open | E31.4 | | [Stage 4](STATUS_HISTORY.md#historical-phase-12e30c-stage-4-checkpoint) | |
| VG-09 | Instrumented device suite not run since 1.2E.28; E29, E30A and E30C did not run it to protect the owner's installation | P1 | Open | **Earlier**: before E31.3; again in E31.5 | Owner approval, device restore procedure ([TESTING](TESTING.md)). *Reviewed again for the Home and Downloads refinement: not run, because it replaces the owner's installation with the debug build and its data cannot be backed up.* | [E30A](STATUS_HISTORY.md#historical-phase-12e30a-checkpoint), [CLAUDE.md](../CLAUDE.md#gotchas) | |
| VG-10 | A running download with the screen off, unplugged, across network changes and natural deep Doze; vendors other than the test phone. The screen-off test is opt-in because of the vendor freezer | P2 | Open | Release prep | A device; owner's lock-screen password risk ([CLAUDE.md](../CLAUDE.md#gotchas)) | [live compatibility](LIVE_YOUTUBE_COMPATIBILITY.md), [downloads](DOWNLOAD_CAPABILITIES.md#not-verified) | |
| VG-11 | Backup and restore of preferences on a physical device (backup rules back up preferences only) | P2 | Open | Release prep | A device and owner approval | [E29](STATUS_HISTORY.md#historical-phase-12e29-checkpoint) | |
| VG-13 | A live `sig` challenge never exercised; every admitted player carried `n` only | P1 | Open | **Earlier**: one live check before Release prep | Live YouTube request needs owner approval | [downloads](DOWNLOAD_CAPABILITIES.md#not-verified), [sandbox](JAVASCRIPT_SANDBOX.md#limitations) | |
| VG-14 | Downloads over 1.5 GB or longer than about 8 minutes; an expired media URL during a long job | P2 | Open | Release prep | Live downloads, approval | [downloads](DOWNLOAD_CAPABILITIES.md#not-verified) | |
| VG-15 | Low-storage refusal on a device | P2 | Open | Release prep | A device with controllable free space | [downloads](DOWNLOAD_CAPABILITIES.md#not-verified), [roadmap 1.3](ROADMAP.md) | |
| VG-16 | Format checks: playback of 2160p and Opus files and AV1 above 720p; downloading AV1 above 720p; offline Resume of an Opus job; a 2160p download on the Infinix | P3 | Open | E31.1 | Live downloads, approval | [downloads](DOWNLOAD_CAPABILITIES.md#not-verified) | |
| VG-17 | Engine install and rollback through the Settings screen on a device; rollback after a failed import in the running app (needs a validly signed release that cannot import) | P2 | Open | E31.4 | A signed test release; approval | [engine updates](ENGINE_UPDATES.md#limitations), [E29](STATUS_HISTORY.md#historical-phase-12e29-checkpoint) | |
| VG-18 | A real WebView update; a capable WebView on API 29; a non-Google WebView; strict-mode behaviour differences between hosts | P2 | Open | Release prep | Needs RB-04's device | [sandbox](JAVASCRIPT_SANDBOX.md#limitations), [engine updates](ENGINE_UPDATES.md#limitations) | |
| VG-19 | Home flows still unseen on the E30 UI: replace-link dialog, cancelling a lookup, a share from the YouTube app, the Open the repository button, the Checking and Unknown status states, the Downloads-icon nudge as motion. (Narrowed in E31.0: Stage 3 ran the lookup, formats, selection bar, review sheet, Start, "Added to queue", progress strip and badge live; E29 saw shares and stale and cancelled lookups on the older UI) | P3 | Partly addressed | E31.1 | Some need a live lookup, approval | [Stage 3](STATUS_HISTORY.md#historical-phase-12e30c-stage-3-checkpoint), [E29](STATUS_HISTORY.md#historical-phase-12e29-checkpoint) | |
| VG-20 | Activity recreation (Don't keep activities), small screens, themed launcher icon in a launcher, a download during a theme change, opening a file in a viewer past the chooser | P3 | Open | E31.2 | | [E29](STATUS_HISTORY.md#historical-phase-12e29-checkpoint), [Stage 1](STATUS_HISTORY.md#historical-phase-12e30c-stage-1-checkpoint) | |
| VG-21 | Notification actions and the notification permission flow on the E30 build. (Narrowed in E31.0: Pause, Resume and Cancel from the notification were verified in E29 and E30 changed no notification code; only a re-check after the E31 queue work is outstanding) | P3 | Partly addressed | E31.3 | A device | [E29](STATUS_HISTORY.md#historical-phase-12e29-checkpoint), [E30A](STATUS_HISTORY.md#historical-phase-12e30a-checkpoint) | |
| VG-22 | Performance evidence is one device, no Macrobenchmark, USB powered; active-download memory not measured; cold start varies by more than 100 ms with the optimisation state | P3 | Open | Performance | With IMP-05 | [STATUS](STATUS.md), [TESTING](TESTING.md) | |
| VG-23 | Rebuilding the four CI archives and the V8 library is not proven byte-identical (two V8 builds of one source differed) | P2 | Open | Build prep | Part of RB-08 | [BUILD_INPUTS](BUILD_INPUTS.md), [Node build](NODE_ANDROID_BUILD.md) | |
| VG-24 | Redirect following is verified offline only; no live run has met a redirect since the fix | P3 | Open | Release prep | A live run happens to meet one, or a controlled test | [live compatibility](LIVE_YOUTUBE_COMPATIBILITY.md) | |
| VG-25 | A restore from the Google Drive copy has not been checked independently: download one version on a clean location, compare its digest, run `check` and `restore` (decrypt first for the v1 files) | P2 | Open | Build prep, **before any DEC-09 clean-up** | Owner's Drive access. Opening or downloading the cloud copy is the owner's action | [BUILD_INPUTS](BUILD_INPUTS.md#backup-to-google-drive) | |
| VG-26 | Status Center states not yet seen on a device: Mobile data, Ethernet or VPN rows, Limited internet, Checking, Engine update available and Engine changing, and the Review issues dialog with an engine issue. Wi-Fi, No connection, recovery, both dialogs, all three row destinations and the three profiles were checked on the Infinix in the Status Center refinement. Classification and the issue list are covered by JVM tests ([StatusReportTest](../app/src/test/java/me/ditom/downwind/StatusReportTest.kt)) | P3 | Open | E31.2 | The Infinix has no working mobile data (Android reports only the IMS connection), so Mobile data needs another phone or SIM; Update available needs a live check | [STATUS](STATUS.md) | |
| VG-27 | Settings redesign still not checked: the Flow Switch slide timing and TalkBack on tiles, ribbons, switches, the typography rows and the hue strip (see VG-01). Seen on the Infinix on December 12, 2026 and so no longer open: dynamic colours on, the hue strip with the keyboard, Reduced and Off motion, compact tiles and ribbons at font scales 0.85, 1.0 and 1.5, category bar titles with Reset, the typography rows and profile wording | P2 | Open | E31.4 | A device; owner time | [STATUS](STATUS.md) | |
| VG-28 | Download Engine and About refinement: on December 12, 2026 the owner authorised one live check. The installed final build showed a real recorded result, "No newer version found, Checked Dec 12, 9:58 PM" (no install, no rollback), so result reporting through the status line works; the Checking and Check failed states and a real Update available were not seen on a real run (simulated only, with a temporary harness that is not in the repository or the APK), a second live check was blocked by the session's permission guard and not repeated, and Install and Use earlier engine were deliberately not run. TalkBack on the new rows, rail and disclosure remains open (see VG-01) | P3 | Open | E31.4 | Owner approval to run Install or rollback; a device | [STATUS](STATUS.md) | |
| VG-29 | Home and Downloads refinement, still not verified on a device: Android's consent request for Delete from device (the test files were the app's own, so Android asked nothing), TalkBack on the new rows, the Details disclosure, the delete checkbox and the notice, a real running download in the new Queue layout (its states were rendered from simulated records with an uncommitted harness), and the notice with a system accessibility timeout. Only unit-tested: the unseen-file, permission-denied and failed-delete outcomes, and Redownload when the saved format is offered (the approved sample offered it, but it is also the default there, so the device run cannot tell restoring from defaulting). Seen on the Infinix on December 13, 2026: the keyboard-open Home layout; all three profiles on History and (simulated) Queue, collapsed and expanded Full cards, font scale 1.5 at density 540; both deletion choices on disposable files, persistence of a kept entry across a restart, and Redownload's look-up with the saved format missing from the listing | P2 | Open | E31.3 | A device with a file the app does not own; TalkBack; an approved live download | [STATUS](STATUS.md), [design system](DESIGN_SYSTEM.md#home-and-downloads-refinement) | |
| VG-30 | Profile refinement, still not seen on a device: the corrected "Recommended" mark on Simple's audio choices and the active-download strip (need a live look-up and a download); no Recovery panel in Simple while the bundled engine is in use; the update-available directory line and the engine issue text in Simple; the Welcome screen; Status Center words for Limited internet, Not known and engine states. Rules are unit-tested. Settings pages, dynamic-colour summary, online and offline Status Center and large-font thumbnail wording, and in one approved look-up the Home option count and "Recommended" mark in all three profiles, were seen on December 13, 2026. The owner approved the refinement; these gaps stay open | P3 | Open | E31.5 | An approved live look-up or download; TalkBack ([VG-01](#vg--verification-gaps)) | [STATUS](STATUS.md), [design system](DESIGN_SYSTEM.md#profile-refinement) | |

## IMP · Improvements and deferred features

Not started. Each needs owner approval before work begins.

| ID | Title | Pri | State | Target | Dependencies and approvals | Evidence | Closure |
| --- | --- | --- | --- | --- | --- | --- | --- |
| IMP-02 | Wide windows: content width not capped (rail from about 617 dp), three-column landscape Extras uses space poorly | P2 | Deferred | E31.2 | | [STATUS](STATUS.md) | |
| IMP-03 | Final card, button and dock styling; owner-led visual refinement | P2 | Deferred | E31.1 to E31.4 | Owner-led, each step approved | [design system](DESIGN_SYSTEM.md#visual-identity-aeroflow-fusion-phase-12e30c) | |
| IMP-04 | Extras panel is 98.5 % opaque | P3 | Deferred | E31.2 | | [Stage 5A](STATUS_HISTORY.md#historical-phase-12e30c-stage-5a-checkpoint) | |
| IMP-05 | Baseline Profile and ProfileInstaller (none added) | P3 | Deferred | Performance | Measure first | [STATUS](STATUS.md) | |
| IMP-06 | Translations (user-visible text is in resources) | P3 | Deferred | Future | | [design system](DESIGN_SYSTEM.md) | |
| IMP-07 | Downloads and Advanced tools settings | P3 | Deferred | E31.4 | | [design system](DESIGN_SYSTEM.md) | |
| IMP-08 | An in-app check for new Downwind releases | P2 | Deferred | Release prep | DEC-06: the roadmap and the design system disagree | [roadmap 1.5](ROADMAP.md), [design system](DESIGN_SYSTEM.md) | |
| IMP-09 | Cookie management and authenticated downloads | P3 | Deferred | Future | Security and policy review | [requirements](REQUIREMENTS.md#scope-limits-and-open-decisions) | |
| IMP-10 | Custom presets and download presets | P3 | Deferred | Future | | [roadmap](ROADMAP.md#later-milestones) | |
| IMP-11 | Playlists | P3 | Deferred | Future | | [roadmap](ROADMAP.md#later-milestones) | |
| IMP-12 | Subtitles and saved thumbnails | P3 | Deferred | Future | | [roadmap](ROADMAP.md#later-milestones) | |
| IMP-13 | User-facing backup and restore (beyond Android's preference backup) | P3 | Deferred | Future | | [design system](DESIGN_SYSTEM.md) | |
| IMP-14 | Command configuration, filename templates and more yt-dlp options | P3 | Deferred | Future | Security review | [design system](DESIGN_SYSTEM.md) | |
| IMP-15 | Additional media platforms | P3 | Deferred | Future | Owner approval per platform, after the YouTube release | [roadmap](ROADMAP.md#later-milestones) | |
| IMP-16 | Batch jobs and configurable parallelism | P3 | Deferred | Future | | [requirements](REQUIREMENTS.md#scope-limits-and-open-decisions) | |
| IMP-17 | More visual styles and fonts, coordinated colour profiles | P3 | Deferred | Future | | [design system](DESIGN_SYSTEM.md) | |
| IMP-18 | A Settings preference for the default deletion behaviour: whether Delete from device keeps the History entry for redownload by default (today the box is unchecked each time). Owner-approved as an improvement; not implemented | P3 | Deferred | E31.4 | Owner approval to build | [design system](DESIGN_SYSTEM.md#home-and-downloads-refinement) | |
| IMP-19 | Profile and wording items left out of the profile refinement by owner decision: notification progress text that follows the profile; a plain-language pass over engine and transfer errors, with one wording on Home and Queue and the Kotlin-held messages moved to resources; naming yt-dlp on the Simple engine page; shorter Simple text for File unavailable in History; and, with the separate Home and format redesign, per-quality cards in Simple and how Advanced shows codecs | P3 | Deferred | E31.4 | Owner approval to build | [design system](DESIGN_SYSTEM.md#profile-refinement) | |

## TD · Technical debt

| ID | Title | Pri | State | Target | Dependencies and approvals | Evidence | Closure |
| --- | --- | --- | --- | --- | --- | --- | --- |
| TD-01 | The production variants require the QuickJS CLI archive, the evaluator archive and the media-fixtures folder as Gradle inputs although they package none of them | P2 | Open | Build prep | Build script change; approval | [BUILD_INPUTS](BUILD_INPUTS.md#release-and-internal-builds) | |
| TD-02 | Native engine CI is manual and keeps artifacts 3 days; CI does not build the APK | P2 | Open | Build prep | Workflow runs need approval | [native builds](NATIVE_BUILD.md), [RELEASE_ENGINE](RELEASE_ENGINE.md#open-blockers) | |
| TD-03 | Python files are copied over the earlier copy on first use and nothing is deleted; files removed by an update, or a CPython version change, leave old data | P3 | Open | Build prep | | [RELEASE_ENGINE](RELEASE_ENGINE.md#open-blockers) | |
| TD-04 | `libdownwind_python_probe.so` is the production JNI bridge despite its name | P3 | Open | Build prep | Native symbol and R8 changes; run `check_release_apk.py` | [RELEASE_ENGINE](RELEASE_ENGINE.md#open-blockers) | |
| TD-05 | R8 keeps names but drops nesting information, so log labels read `DownloadOutcome$Saved` | P3 | Open | Build prep | | [RELEASE_ENGINE](RELEASE_ENGINE.md#open-blockers) | |
| TD-06 | 15 lint warnings per variant (the E30A baseline reported 21) | P3 | Open | E31.5 | | [STATUS](STATUS.md) | |
| TD-07 | `ExampleUnitTest` and `ExampleInstrumentedTest` are template leftovers, not coverage | P3 | Open | E31.5 | | [CLAUDE.md](../CLAUDE.md#gotchas) | |
| TD-08 | The sandbox and V8 parity tests need private replay fixtures that stay on the owner's machine, so CI cannot run them | P2 | Open | Build prep | The fixtures are restricted and never leave the machine ([BUILD_INPUTS](BUILD_INPUTS.md#restricted-material)) | [sandbox](JAVASCRIPT_SANDBOX.md#limitations) | |
| TD-09 | Helper scripts exist only in `.native-work/` (device and ELF checks, probe drivers) and are not tracked | P2 | Open | Build prep | Decide per script: track, regenerate or drop | [BUILD_INPUTS](BUILD_INPUTS.md#not-inventoried) | |
| TD-10 | `DESIGN_SYSTEM.md` repeats the "Profiles (implemented)" section and the Not verified, Provisional and Deferred lists of E30C Stage 5 (each appears twice, identical), so a fact in them has to be edited in both places | P3 | Open | E31.5 | Remove the duplicate after the owner confirms which copy to keep | [design system](DESIGN_SYSTEM.md) | |

## DEC · Pending owner decisions

Decisions recorded in the repository go to [release engine](RELEASE_ENGINE.md#open-decisions-for-the-owner) or the document they affect. This table lists what is still undecided.

| ID | Title | Pri | State | Target | Dependencies and approvals | Evidence | Closure |
| --- | --- | --- | --- | --- | --- | --- | --- |
| DEC-01 | Release key custody and signature scheme. Includes the cost of switching signer after test installs | P1 | Proposed | Release prep, decide **earlier** | Blocks RB-01 | [RELEASE_ENGINE](RELEASE_ENGINE.md#open-decisions-for-the-owner) | |
| DEC-02 | Licence and notice work, and the project licence (GPL-3.0 is only a proposal) | P1 | Proposed | Release prep | Blocks RB-02 | [RELEASE_ENGINE](RELEASE_ENGINE.md#open-decisions-for-the-owner), [requirements](REQUIREMENTS.md#scope-limits-and-open-decisions) | |
| DEC-03 | Confirm who made the logo and under what licence | P1 | Proposed | **Earlier** | Blocks RB-03 | [RELEASE_ENGINE](RELEASE_ENGINE.md#bundled-icons) | |
| DEC-04 | When to pick up CPython 3.14.11 once published | P3 | Proposed | Build prep | A pin change needs the verification AGENTS.md requires | [RELEASE_ENGINE](RELEASE_ENGINE.md#open-decisions-for-the-owner) | |
| DEC-05 | Distribution channel and access: GitHub Releases only, or also Google Play, which restricts downloading executable code | P1 | Proposed | Release prep | | [engine updates](ENGINE_UPDATES.md#limitations), [requirements](REQUIREMENTS.md#scope-limits-and-open-decisions) | |
| DEC-06 | Whether the app checks GitHub Releases for its own updates. Roadmap 1.5 says to verify that it does; the design system lists the check as deferred | P2 | Proposed | Release prep | Decides IMP-08 | [roadmap](ROADMAP.md), [design system](DESIGN_SYSTEM.md) | |
| DEC-07 | Downwind Lite and Full: feature split and modular packaging | P3 | Proposed | Future | Needs size and startup measurements | [roadmap](ROADMAP.md#later-milestones), [requirements](REQUIREMENTS.md#scope-limits-and-open-decisions) | |
| DEC-09 | Authorise a clean-up of Tier D working material (potential space in [BUILD_INPUTS](BUILD_INPUTS.md#tier-d-and-clean-up-candidates)) | P2 | Proposed | After VG-25 | Needs a restore from the Drive copy checked first (VG-25). No deletion is authorised now | [BUILD_INPUTS](BUILD_INPUTS.md#tier-d-and-clean-up-candidates) | |
| DEC-13 | Test environments: an ARM64 Android 10 device or image, a 16 KB device or emulator, an Android 14+ and an Android 17 device | P2 | Proposed | Release prep | Cost and availability | RB-04 to RB-07 | |
| DEC-14 | Where a public builder obtains the four CI-built archives without the private Drive: re-run the reviewed workflow, or publish the archives and their digests as reviewed release assets of the repository (the sources are public; licence and source obligations need the RB-02 review) | P2 | Proposed | **Build prep (assigned in E31.0)** | Workflow runs and publishing both need approval | [BUILD_INPUTS](BUILD_INPUTS.md#public-builds-without-the-private-drive) | |

## Reconciliation notes

Items that appear as open in an earlier checkpoint and were closed or superseded by a later one. They are **not** in the register. The earlier records stay as written.

| Earlier item | Later result |
| --- | --- |
| Welcome screen never tested on a device (Stages 1 to 4) | Shown and exercised on the Infinix in Stage 5B with the owner's permission to clear the data. Only other devices stay open (VG-03) |
| Retry tap in the Queue; Advanced and Full rows with live jobs (Stage 4, 5A) | Seen on the device in Stage 5B |
| Selection did not follow the Audio only switch; Extras cut off in landscape; keyboard order; duplicate preview semantics; dock bounds (Stage 5A findings) | Fixed or found not to be defects in Stage 5B ([details](DESIGN_SYSTEM.md#stage-5b-corrections-no-visual-redesign)). Only the real dock bounds measurement remains (VG-02) |
| Android 12+ dynamic colour (Stage 1 "no control yet") | Implemented as accent-only dynamic colour and covered by Stage 5A's appearance sweep |
| Thumbnails "not run on a device" (Stages 3, 4) | Offline failure and a recovery ran in Stage 5B. Retry counts and the stuck case remain (VG-04, DEF-02) |
| An HTTP 302 on a media download ended a live download (1.2E.19) | Addressed in 1.2E.23: the downloader follows up to three redirects with every hop re-validated ([live compatibility](LIVE_YOUTUBE_COMPATIBILITY.md)). Verified offline only (VG-24) |
| Interrupted-job persistence, background execution and API 29 runtime as "remain open" in early engine phases | Persistence and Resume were built and run in 1.2E.27 and 1.2E.28. API 29 with the real engine is still open as RB-04, background behaviour as VG-10 |
| QuickJS-NG audit paths unresolved (JS security review) | Moot for the release: `release` and `internal` run challenges in JavaScriptSandbox and package no QuickJS. Debug-only; not tracked |
| Queue Move up and Move down, Cancel and Remove confirmations "not seen on a device" (Stage 4) | Seen on the Infinix in Stage 5A (VG-08, closed) |
| Home flows "not exercised on a device" (E30A, Stage 2) | The main lookup, selection, review sheet, Start and the progress strip ran live in Stage 3. A narrower list remains as VG-19 |
| Experimental V8 library qualification limits | Not shipped; kept as a Tier B artifact ([BUILD_INPUTS](BUILD_INPUTS.md#tier-b)) |

## Closed

| ID | Title | Closed | Evidence and reason |
| --- | --- | --- | --- |
| VG-08 | Queue on a device: Move up, Move down, Cancel and Remove confirmations | E31.0, from earlier evidence | Stage 5A checked on the Infinix: the running row with real progress, Pause and Resume, an Interrupted job with Start queue, the Waiting chip, Move up and Move down (Move up disabled on the first row, the running row's menu offering Cancel only), the Cancel and Remove confirmations, and the Cancelled row with Retry. Stage 5B tapped Retry and saw live Advanced and Full rows ([Stage 5A](STATUS_HISTORY.md#historical-phase-12e30c-stage-5a-checkpoint), [Stage 5B](STATUS_HISTORY.md#historical-phase-12e30c-stage-5b-checkpoint)). Nothing was re-run in E31.0 |
| VG-12 | Upgrading a kept job from a 1.2E.27 record on a device | E31.0, owner decision (December 12, 2026) | Moot: the app is an unpublished prototype and no 1.2E.27 build left the owner's own test phones. The old record format stays covered by a unit test ([E28](STATUS_HISTORY.md#historical-phase-12e28-checkpoint)). Reopen only if such a build is found in use |
| DEC-08 | Private copy of the build inputs: provider, access, encryption, versioning | E31.0, owner decisions (December 12, 2026) | Google Drive for desktop synchronizes `Downwind-cloud-backup/`; access is owner-only; approved non-sensitive artifacts go in as plain, versioned ZIPs by the `backup` command; GnuPG encryption stays optional; versions are never overwritten or deleted. The three encrypted v1 archives stay as made and their passphrase is the owner's. Synchronization is **owner-reported**; the restore check is VG-25 ([BUILD_INPUTS](BUILD_INPUTS.md#backup-to-google-drive)) |
| DEC-10 | Approve the Tier C selection and retention | E31.0, owner decision | Approved as proposed: the two restore-point APKs, the E30C baseline records and sanitized device records. Retention is per entry ([BUILD_INPUTS](BUILD_INPUTS.md#tier-c)) |
| DEC-11 | Preserve other experimental `libnode.so` builds | E31.0, owner decision | Only XT-VM build #10 is preserved (Tier B). Builds #9 and the GitHub-built #10 are not kept ([BUILD_INPUTS](BUILD_INPUTS.md#tier-b)) |
| DEC-12 | Close moot verification gaps (VG-12) | E31.0, owner decision | Used to close VG-12 above |
| DEC-15 | Whether the Extras child rows may sit closer than 48 dp apart | Status Center and Extras refinement, owner decision (December 12, 2026) | Decided: the child rows stay at 48 dp permanently for this design, with readable labels. Recorded in [DESIGN_SYSTEM](DESIGN_SYSTEM.md) (Extras) |
| IMP-01 | Custom accent picker: a plain slider | Settings redesign (December 12, 2026) | The Custom dialog now has a full-spectrum hue strip (a Material slider with the spectrum as its track and a ringed thumb that shows the colour), exact hex input with validation, and the readability note. Seen on the Infinix: dragging the strip changed the hex, an incomplete entry disabled Use colour and kept the last valid colour in the preview ([STATUS](STATUS.md), [design system](DESIGN_SYSTEM.md#settings-redesign)). Keyboard and TalkBack use of the strip are VG-27 and VG-01 |
