# Development status

**Current checkpoint** — Phase 1.2E.30C, public branding, AeroFlow Fusion identity and interface refinement, **Stage 4 of 5: Downloads, Queue, History and information pages**, December 12, 2026. Implemented and checked; **awaiting owner review, not committed, not pushed**. Stages 1 to 3 are committed and pushed to `origin/main` (`1371342`, `c245ae5`, `7b45504`; [Stage 3 checkpoint](STATUS_HISTORY.md#historical-phase-12e30c-stage-3-checkpoint)); the baseline before the phase is `f3c4906` (1.2E.30A).

**The app today** — public single YouTube videos, typed, pasted or shared in, with the video's picture and channel shown before you choose; video or audio formats up to 2160p; a sequential queue with pause, resume and recovery and rows with thumbnails and real progress; a History grouped by day with file-state chips; engine updates with rollback; Simple, Advanced and Full experience profiles; System, Light, Dark and OLED themes with accent, gradient, typography, density, motion and haptic settings; About, Privacy Policy and Licenses pages. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

**Approved scope** — Phase 1.2E.30C in five stages, one at a time with a review after each ([stages and decisions](DESIGN_SYSTEM.md#visual-identity-aeroflow-fusion-phase-12e30c)). Stages 1 to 4 are built. Stage 5 starts only after this review.

*What changed in Stage 4.* Details and provisional values: [design system](DESIGN_SYSTEM.md#implemented-in-stage-4).
- **Downloads.** A Queue | History segmented control replaces the tab row; default-tab logic unchanged.
- **Queue rows.** Hairline cards: 96 dp thumbnail, title, "quality · size", a state chip (Downloading, Waiting, Paused, Interrupted, Failed, Cancelled, Stopping), the engine's real progress (determinate, or indeterminate when unknown), kept data as a bar and text for stopped jobs, the reason and one next step. Advanced adds the codec line, Full the stream IDs. Pause, Resume or Retry is a visible button; Cancel, Remove and Move up or down are in a labelled **More** menu. The action sets and confirmations are exactly the earlier ones ([QueueRules](../app/src/engine/kotlin/me/ditom/downwind/presentation/QueueRules.kt), JVM-tested against them).
- **History.** Date groups (Today, Yesterday, Earlier this week, Earlier), thumbnail, title, "format · size", completion time; a **File missing** or **Could not verify** chip, with Open and Share disabled for a missing file; codec line and file name in Advanced and Full, media type in Full; Remove from history in a More menu, with the same "the file stays" confirmation.
- **About, Privacy Policy, Licenses.** Three pages; Extras opens each directly and Back returns to where it came from. Privacy is a **provisional summary** (no formal policy is published) listing what stays on the device, each network destination and what is stored or backed up. Licenses lists each bundled component with version and license name and opens the license texts the APK carries; it says the notice review is unfinished and names what is unreviewed (AndroidX and Compose, the logo). No legal conclusion is drawn; a document link appears only when one exists (today only the repository).
- **Density and strings.** Density reaches the new screens through the spacing tokens (Home already used them; the Stage 3 statement was wrong and is corrected in the history). About 90 Queue, History, About, Privacy, Licenses and dialog strings moved to resources.
- **Cleanup.** The dead `ItemCard` component and two unused imports were removed; three lint warnings from the new strings were fixed (plurals, one unused string).

*Live test (owner-approved sample, `jNQXAC9IVRw`, lowest quality).* Several lookups (some failed under the throttle) and two 360p downloads in total; the first ran under a throttle (`ingress_rate_limit_bytes_per_second` 3,000 B/s) to watch the active row; the throttle made the transfer time out, which gave an **Interrupted** row (kept 453 kB of 632 kB, "The transfer timed out", "Resume to continue"); Resume at 40,000 B/s timed out in the metadata fetch (Interrupted again); with the throttle off, Resume finished and saved the file. The second download ran unthrottled (a second History entry). Several further attempts to queue two jobs under a throttle failed at the lookup, so **Waiting, Move up and Move down were not seen on a device** (covered by JVM tests of the rules). The throttle is restored to −1. Both History entries were removed through the app afterwards; the owner's own entry was left alone.

*Evidence.*
- JVM: 156 tests pass (146 before, 10 new in `StageFourTest`: queue actions and badges, next steps, history groups across days and zones, notice versions against the pins). `assembleDebug`, `assembleRelease` and `assembleInternal` pass; lint 15 warnings on each of the three variants (the Stage 3 count; 18 on release and internal before the fix above). `check_release_apk.py` and the 16 KB check pass for `release` and `internal` (67 ELF files). Manifest unchanged: six `uses-permission` entries plus the app's own signature permission.
- Sizes, Stage 3 to Stage 4 (bytes): `release` 18,901,803 to 18,967,883 (+66,080); `internal` 18,909,839 to 18,975,891 (+66,052); `debug` 63,100,908, unchanged. Installed `internal` code directory on the Infinix 37,415 to 37,479 KiB (+64; `du` could not read the `oat` folder).
- **Performance** (Infinix X6837, Android 13, USB powered, font scale 0.85, in-place install, no `DownloadService`).

| | Stage 3 | Stage 4, 60 s after install | Stage 4, about 15 min later |
| --- | --- | --- | --- |
| Cold start, median (range) of 10, ms | 282 (275 to 328) | 483 (469 to 805) | 286 (272 to 397) |
| Warm start, median (range) of 10, ms | 60.5 (51 to 91) | 66.5 (58 to 90) | not repeated |
| Idle PSS on Home, 15 s after a cold start, KB | 119,872 | 135,339 | 139,682 |

  - The first cold series ran on a build not yet optimised by Android (the same effect as Stage 2's second run); the later series matches Stage 3. **Idle PSS is higher than Stage 3 in both Stage 4 runs (+15 to +20 MB)**. Earlier runs ranged 120,076 to 133,940 KB, but this rise is not explained; the owner's History now holds an entry, which Home does not load. Left for the Stage 5 performance pass.
  - Per interaction (`gfxinfo` reset before each, 120 Hz so the janky deadline is about 8 ms): opening Downloads the first time in a process 90 frames, 7.8 % janky, p99 89 ms; History tab 1.0 %; Queue tab 1.0 %; History again 1.0 %; Extras open 4.5 % janky (p50 15 ms, p99 113 ms, as the first open in Stage 3); Extras close 3.3 % of 30 frames; Home 1.0 %. No long list was scrolled: History held one entry and the Queue none.
  - Limits: one device, no macrobenchmark, USB powered, active-download memory not measured.
- Device checks (owner's installation): Queue empty and active rows, the **More** menu (Cancel only while running), Interrupted row with kept data, Resume to completion; History grouped with thumbnails, the More menu and Remove confirmation (Keep and Remove), the **File missing** state (my own export deleted with `adb`), Advanced and Full details; About, Privacy Policy (from About and Back), Licenses with a license text from an asset and one from a bundled wheel; Extras tree entries; Compact and Spacious density on Downloads, History and Queue; font scale 2.0 on History and Queue (the segmented control stacks, actions stay reachable); Light theme on History. Screenshots: `.native-work/phase-1.2E.30C/stage4/shots/` (gitignored; **some show the owner's own History entry, keep them local**).

*Not verified.*
- **Waiting, Move up and Move down on a device**, and Queue rows in Advanced and Full (only History was seen in those profiles). Cancel and Remove confirmations in the Queue were not run on a device (the same dialogs as before; History's Remove was).
- Density on About, Privacy and Licenses; OLED, motion Reduced and Off and landscape on the new screens; Show thumbnails off in Queue and History; the Source code entry scrolling to its card; Back from Privacy and Licenses when opened from Extras directly.
- Long lists (scroll smoothness), TalkBack, keyboard traversal, haptics, Welcome on a device (never shown for an existing profile; the owner's data was not cleared), the Realme C25s (not connected), instrumented tests (they would replace the owner's installation).
- Licenses content was read from the project's provenance records and the bundled files; it was not compared with upstream again.

*Mishaps and findings.*
- The experience profile read **Simple** when this stage's device work began; the Stage 3 record says the owner's was Full. The owner used the app after Stage 3 (a 1080p download and its History entry predate this session), so I could not tell whether the owner changed it or a scripted tap did. I switched profiles only to check Advanced and Full and put it back to Simple, the state found.
- The notification permission now reads granted with user-set flags (Stage 3 left it not granted). I did not see a prompt and did not change it.
- The app was not force-stopped during any download; no app data was cleared or uninstalled.

*Known gaps for Stage 5.*
- **Strings still literals:** the Home and Engine view-model messages and the notification text (`background/DownloadText.kt`, shared by the service and kept identical), and the license descriptions in `Notices.kt`.
- Accessibility pass (TalkBack order and announcements for the new rows, menus and pages; keyboard traversal); the verification gaps above; the idle PSS question; per-interaction frames with longer lists.
- The Privacy and Licenses pages are provisional and not legal documents; the logo licence stays open until the owner confirms it; the notice review for AndroidX and Compose is open ([release blockers](RELEASE_ENGINE.md#open-blockers)).
- The Extras panel is 98.5 % opaque, so faint text behind it shows (as in Stage 3). Sizes are "About" for every offered format.
- All limitations of 1.2E.30A stand except the Extras focus trap (Stage 2).

*Device state.* The `internal` build of Stage 4 is installed in place on the Infinix (signer digest matched the installed one). Theme Follow system, **profile Simple (as found)**, motion Follow system, tips off, thumbnails on, haptics on, default accent, gradients, typography, **density Balanced**; font scale 0.85, system night mode as found (on), rotation auto, animation scale 1, stay-awake off, throttle off. History holds only the owner's entry. `Download/Downwind` keeps the owner's file and my export `Downwind-jNQXAC9IVRw-360p-aac-lc.mp4` (the second export was deleted). The Realme still holds 1.2E.29.

*Local records.* Baseline: `.native-work/phase-1.2E.30C/baseline/README.md`. Screenshots: `.native-work/phase-1.2E.30C/stage2/shots/`, `stage3/shots/`, `stage4/shots/` (gitignored).


**Standing limitations** — [downloads](DOWNLOAD_CAPABILITIES.md), [engine updates](ENGINE_UPDATES.md#limitations), [JavaScript sandbox](JAVASCRIPT_SANDBOX.md), [release items](RELEASE_ENGINE.md#open-blockers).

**Open release blockers** — signing key; license and notice review; no ARM64 run on Android 10; no 16 KB or Android 14+ device; unfinished UI design; build inputs only on the owner's machine. [Full list](RELEASE_ENGINE.md#open-blockers) · [Open owner decisions](RELEASE_ENGINE.md#open-decisions-for-the-owner)

**Next step** — Owner review of Stage 4, including the screenshots, and the commit decision. Then Stage 5 (consistency, accessibility, performance and device verification, the gaps above), and in the owner's intended order after 1.2E.30C ([roadmap](ROADMAP.md)): reproducible fresh-clone builds, then first release readiness (1.5). Other media platforms follow the initial YouTube release.

Earlier checkpoints are in the [status history](STATUS_HISTORY.md). Keep this file to the current one ([how](../AGENTS.md#source-of-truth)).
