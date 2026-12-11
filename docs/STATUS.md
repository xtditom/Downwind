# Development status

**Current checkpoint** — Phase 1.2E.30C, public branding, AeroFlow Fusion identity and interface refinement, **Stage 3 of 5: the core flow**, December 12, 2026. Implemented and checked; **awaiting owner review, not committed, not pushed**. Stage 2 is committed locally as `c245ae5` ([its checkpoint](STATUS_HISTORY.md#historical-phase-12e30c-stage-2-checkpoint)), Stage 1 as `1371342`; the baseline before the phase is `f3c4906` (1.2E.30A).

**The app today** — public single YouTube videos, typed, pasted or shared in, with the video's picture and channel shown before you choose; video or audio formats up to 2160p; a sequential queue with pause, resume and recovery; a History of completed downloads; engine updates with rollback; Simple, Advanced and Full experience profiles; System, Light, Dark and OLED themes with accent, gradient, typography, density, motion and haptic settings. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

**Approved scope** — Phase 1.2E.30C in five stages, one at a time with a review after each ([stages and decisions](DESIGN_SYSTEM.md#visual-identity-aeroflow-fusion-phase-12e30c)). Stages 1 to 3 are built. Stage 4 starts only after this review.

*What changed in Stage 3.* Details and provisional values: [design system](DESIGN_SYSTEM.md#implemented-in-stage-3).
- **Welcome.** Three selectable profile cards with a three-line text comparison, Simple preselected and marked recommended, one Continue button. Choosing a card no longer commits; Continue does.
- **Home.** The top-bar band is gone: a centred wordmark and the Status glyph on the page background, an outlined link field, Paste and a **Check URL** button that shows its own loading state ("Checking…") and goes quiet once a result is shown. The result is a media header (thumbnail, title, "channel · duration") and the format choices. A tip, if tips are on, sits quietly at the bottom.
- **Status Center.** Status colours from the theme (green, amber, red, grey; blue ring while checking), each with its own shape and spoken label; an anchored translucent popup with a short scale-and-fade.
- **Formats.** A Video | Audio only control, grouped rows (quality, container, size, codec line), a Recommended mark only where a group has several choices, an animated "Other formats" expander in Advanced and Full, "More options" in Simple. Sizes read **About X** because muxing changes the final size; an unknown size is never shown as a number. A selection bar stays above the dock with **Review download**.
- **Review download.** A bottom sheet with the thumbnail, title, channel, quality, format, size, destination, codecs (Advanced, Full) and technical details (Full). Start is disabled after the first tap. After Start the app **stays on Home**: the sheet closes, the Downloads icon nudges, the badge updates, and an "Added to queue · View" message opens the Queue.
- **Thumbnails and channel.** The picture comes from `i.ytimg.com` (YouTube's image host) through the Stage 2 store, only for the listing and the review sheet. **Show thumbnails** (Experience, on by default, all profiles) switches it off: the box disappears and in-flight requests are cancelled. The channel name is one more field of the already-extracted metadata (`channel`, else `uploader`), kept in memory only. No new request, permission or stored field; Queue and History thumbnails are Stage 4.
- **Fix found while measuring.** Opening the Extras panel dropped about 45 % of frames (below). Cause: the panel's rounded clip. It now follows its shape without clipping.

*Live test (owner-approved sample, `jNQXAC9IVRw`, lowest quality).* Three lookups and two downloads in total. The first download finished in about a second; the second was throttled (`ingress_rate_limit_bytes_per_second`, restored to −1) to see the "Added to queue" message, the strip with progress and the Downloads badge. Both completed and saved to `Download/Downwind`; both History entries were then removed through the app (the files stay: `…360p-aac-lc (1).mp4` and `(2).mp4`; the folder holds 17 entries).

*Evidence.*
- JVM: 146 tests pass (135 before, 11 new: tip rotation, size kind, channel cleaning, thumbnail address, preference keys). `assembleDebug`, `assembleRelease`, `assembleInternal` and the three lint tasks (15 warnings each, as before) pass. The release APK check and the 16 KB check pass for `release` and `internal`; permissions unchanged (7 lines).
- Sizes, Stage 2 to Stage 3 (bytes): `release` 18,751,723 to 18,901,803 (+150,080); `internal` 18,759,431 to 18,909,839 (+150,408); `debug` 62,713,164 to 63,100,908 (+387,744, not investigated). Installed `internal` code directory on the Infinix 37,267 to 37,415 KiB (+148).
- **Performance.** Same device and conditions as before (Infinix X6837, Android 13, USB powered, font scale 0.85, in-place installs, no `DownloadService`). Cold and warm starts: the final build, left 60 s after install.

| | E30A | Stage 2, first run | Stage 2, second run | Stage 3 |
| --- | --- | --- | --- | --- |
| Cold start, median (range) of 10, ms | 250 (244 to 286) | 269.5 (253 to 336) | 411 (385 to 449) | 282 (275 to 328) |
| Warm start, median (range) of 10, ms | 60.5 (53 to 82) | 72.5 (59 to 80) | 61 (55 to 82) | 60.5 (51 to 91) |
| Idle PSS on Home, KB | 133,940 | 129,926 | 120,076 | 119,872 |
| Frames over one navigation pass | 742, 4 janky, 8/10/10/17 ms | 833, 7 janky, 9/13/14/23 ms | 820, 11 janky, 9/13/14/18 ms | 527, 18 janky (3.4 %), 8/12/13/61 ms |
| PSS after that pass, KB | 188,139 | 174,059 | 164,085 | 170,478 |

  - Cold start sits within the range already seen for this phone (the optimisation-state caveat of [Stage 2](STATUS_HISTORY.md#historical-phase-12e30c-stage-2-checkpoint) stands); warm start and memory are unchanged. A cold start measured before the last two code changes read 343 ms (321 to 397); it is not comparable beyond about ±100 ms.
  - The Stage 3 pass is **not the same script** as the earlier ones (it opens Downloads, History, Extras, goes back, scrolls Downloads, then Home and the Status popup, with raw taps), so its frame count and p99 (61 ms, from first-time opens in a fresh process) are not a like-for-like regression figure.
  - **Regression found and fixed: the Extras panel.** Per-interaction counts showed opening Extras dropping 27 to 43 of about 70 frames (p50 20 to 27 ms; E30A, opened the same way, about 1 % janky at 8 to 9 ms). The UI thread cost under 1 ms a frame; the render thread and GPU cost 7 to 9 ms each. The panel is Stage 2 code and the Stage 2 pass did not exercise it enough to show this. Removing the shadow, the fade or the translucency alone did not help; a plain opaque panel and then a panel without the rounded `clip` brought it to about 1 % (p50 13 to 14 ms), so the clip was the cost. The panel now keeps its fill, sheen, edge and shadow, drawn along its shape without clipping (the dock and popup keep the clip). First open in a fresh process still shows 6 to 7 % janky frames and a p99 of 113 to 150 ms (E30A: 4 %, 69 to 73 ms).
  - Limits: one device, no macrobenchmark, USB powered, 120 Hz display (the janky-frame deadline is about 8 ms), active-download memory not measured.
- Device checks (owner's installation, final build unless noted): the full flow on the sample (lookup, header with thumbnail and channel, formats, selection bar, review sheet, Start, "Added to queue" message, progress strip, badge) in Advanced and Full, and the lookup in Simple earlier; the Status popup, the listing and the review sheet in Light, Dark and OLED; motion Reduced and Off (Status popup, Extras, no crash; Off shows both at once); font scale 2.0 (Home, listing, review sheet scrolls with actions reachable); landscape (rail, pinned selection bar); Show thumbnails off (box gone) and on; the Home tip at the bottom. Screenshots: `.native-work/phase-1.2E.30C/stage3/shots/`.

*Not verified.*
- **Welcome on a device.** It never shows for an existing profile, and the owner's profile and data were not cleared; only its logic is covered by JVM tests.
- Haptics (nothing felt); TalkBack; keyboard traversal of the review sheet and format rows; tip rotation over time on a device (the rule is JVM-tested, a tip was seen but not watched rotating); the Reduced-motion fades as motion (frames not recorded); thumbnail retry and backoff on a device (offline, 404); the Realme C25s (not connected); instrumented tests (they would replace the owner's installation).
- Download behaviour was exercised only on the single sample video; no audio-only, merged or long download, pause or resume was run in this stage.

*Mishaps and restorations.*
- During scripted taps the stored **experience profile became Simple** (the owner's is Full) and I could not find the tap that did it. It was set back to Full.
- The first download raised the system notification prompt and my tap **granted** it (the owner's installation did not hold it). It was revoked and its flags cleared with no download running; the app was not force-stopped during any download.
- In Stage 2 one scripted swipe changed the accent to Amber; it was reset. A rotation setting (`accelerometer_rotation`, original value not recorded) is now 1, the Android default.

*Known gaps.*
- The Extras panel is 98.5 % opaque; faint text of the page behind (the wordmark, a hint line) shows through it. The Stage 2 wording that content "never shows through" was wrong and is corrected in the design system.
- Density still changes only Settings, Extras and the dock; Home keeps fixed spacing until the Stage 5 pass.
- Queue and History rows, their thumbnails, Privacy, License and the About page are as Stage 2 left them (Stage 4). Notification text and Queue strings are still literals.
- Sizes are "About" for every offered format; "Exact" is reserved for a future single-stream save.
- All limitations of 1.2E.30A stand except the Extras focus trap (Stage 2).

*Device state.* The `internal` build of Stage 3 is installed in place on the Infinix. Theme Follow system, profile Full, motion Follow system, tips off, thumbnails on, haptics on, default accent, gradients, typography and density; font scale 0.85, rotation portrait (auto-rotate on), animation scale 1, stay-awake off, throttle off, notification permission not granted. History is empty; `Download/Downwind` holds the two new exports. The Realme still holds 1.2E.29.

*Local records.* Baseline method and numbers: `.native-work/phase-1.2E.30C/baseline/README.md`. Screenshots: `.native-work/phase-1.2E.30C/stage2/shots/` and `stage3/shots/` (gitignored).


**Standing limitations** — [downloads](DOWNLOAD_CAPABILITIES.md), [engine updates](ENGINE_UPDATES.md#limitations), [JavaScript sandbox](JAVASCRIPT_SANDBOX.md), [release items](RELEASE_ENGINE.md#open-blockers).

**Open release blockers** — signing key; license and notice review; no ARM64 run on Android 10; no 16 KB or Android 14+ device; unfinished UI design; build inputs only on the owner's machine. [Full list](RELEASE_ENGINE.md#open-blockers) · [Open owner decisions](RELEASE_ENGINE.md#open-decisions-for-the-owner)

**Next step** — Owner review of Stage 3, including the screenshots, and the commit decision. Then Stage 4 (Downloads, Queue and History with thumbnails, About, Privacy and Licenses pages), Stage 5 (consistency, accessibility, performance and device verification), and in the owner's intended order after 1.2E.30C ([roadmap](ROADMAP.md)): reproducible fresh-clone builds, then first release readiness (1.5). Other media platforms follow the initial YouTube release.

Earlier checkpoints are in the [status history](STATUS_HISTORY.md). Keep this file to the current one ([how](../AGENTS.md#source-of-truth)).
