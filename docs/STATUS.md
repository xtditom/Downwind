# Development status

**Current checkpoint** — Phase 1.2E.30C, public branding, AeroFlow Fusion identity and interface refinement, **Stage 1 of 5: branding and foundations**, December 12, 2026. Implemented and checked; **awaiting owner review, not committed**. The baseline is `f3c4906` (1.2E.30A, approved by the owner and committed).

**The app today** — public single YouTube videos, typed, pasted or shared in; video or audio formats up to 2160p; a sequential queue with pause, resume and recovery; a History of completed downloads; engine updates with rollback; Simple, Advanced and Full experience profiles; System, Light, Dark and OLED themes. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

**Approved scope** — Phase 1.2E.30C in five stages, one at a time with a review after each ([stages and decisions](DESIGN_SYSTEM.md#visual-identity-aeroflow-fusion-phase-12e30c)). Stage 1 is done. Stages 2 to 5 start only after this review.

*What changed in Stage 1.*
- **Name.** Public name Downwind Media Downloader, app label and wordmark Downwind ([decision](REQUIREMENTS.md#product-identity)); README and About updated.
- **Logo.** The untouched originals are in `branding/source/`. [tools/branding](../tools/branding/README.md) derives the adaptive launcher icon (black background, logo inside the safe circle, monochrome layer) and the Extras logo, byte for byte reproducibly. The Extras header shows the logo and the wordmark; nothing else in the app does. The template robot icons and colours are gone.
- **Foundations.** Light, Dark (graphite) and OLED (true black) palettes, derived accent roles with tested contrast, tokens, motion durations, the Material 3 mapping and the window and splash background. New stored settings (accent, custom colour, dynamic colour, gradients, typography, density) are read safely; only **OLED black** has a control so far. Details: [design system](DESIGN_SYSTEM.md#implemented-in-stage-1).
- No dependency, permission, engine, queue, storage or notification change.

*Evidence.*
- JVM: 96 tests pass (72 before, 24 new: appearance parsing and reset scope, colour maths, contrast of every theme and accent pair including extreme custom colours, accent precedence, density). The device-test sources compile.
- `lintDebug`, `lintRelease`, `lintInternal`: 15 warnings each, down from 21 (the baseline's rule list was not saved; removing the template resources is the likely cause, not verified). The release APK check and the 16 KB check pass for `release` and `internal`; the APKs hold 11 small WebP files (largest 37 KB) and none of the 2048 px originals.
- Sizes, E30A to Stage 1 (bytes): `release` 18,512,185 to 18,624,210 (+112,025); `internal` 18,520,445 to 18,632,470 (+112,025); `debug` 62,790,536 to 62,805,169 (+14,633). Installed `internal` code directory on the Infinix 37,035 to 37,143 KiB (+108), libraries unchanged at 18,923.
- Infinix X6837, Android 13, same conditions both times (unlocked, USB powered, font scale 0.85, animations on), E30A first, then Stage 1 installed in place:

| | E30A | Stage 1 |
| --- | --- | --- |
| Cold start, median (range) of 10, ms | 250 (244 to 286) | 252 (247 to 291) once settled; 407 (324 to 515) for the first ten after the install |
| Warm start, median of 10, ms | 60.5 (53 to 82) | 65.5 (58 to 203; two outliers, measured right after the install, not repeated) |
| Idle PSS on Home, KB | 133,940 | 127,122 settled (128,322 first) |
| Frames over one navigation pass | 742, 4 janky (0.54 %), p50/p90/p95/p99 8/10/10/17 ms | 739, 4 janky (0.54 %), 8/10/11/19 ms settled (first: 8 janky, 1.08 %) |
| PSS after that pass, KB | 188,139 | 182,527 |

  The first Stage 1 cold starts were slower only because the app had just been installed; the settled run matches E30A. No improvement is claimed. Limits: one device, no macrobenchmark, the Queue and History were empty so the "scroll" covered an empty list, and active-download memory was not measured.
- Device, owner's installation, in place (signer digest matched, nothing running): Home, Downloads, Extras and Settings in Dark, OLED and Light, the app info page with the new icon and the system splash (logo on neutral graphite, no coloured flash). The profile (Full) and the empty queue and History were kept. Screenshots: `.native-work/phase-1.2E.30C/stage1/shots/` and the launcher-mask preview `.native-work/phase-1.2E.30C/stage1/icon-masks.png`, the logo inside the safe circle under circle, squircle, rounded-square and teardrop masks.

*Not verified.* The Realme C25s (not connected), the Welcome screen (never tested on the owner's installations by design), a download during a theme change, TalkBack and keyboard use, Android 12+ dynamic colour (no control yet), themed-icon rendering in a launcher, instrumented tests (they would replace the owner's installation) and everything the earlier checkpoint lists as unverified ([history](STATUS_HISTORY.md#historical-phase-12e30a-checkpoint)).

*Known gaps (Stage 1 is foundations, not the redesign).*
- Screens keep E30A's structure and spacing. The Home top bar uses the surface colour and shows as a lighter band above the background; the dock still has the stock look. Stages 2 and 3 replace them.
- Accent, dynamic colour, gradients, typography, density and **Reset appearance** have no screen until Stage 2; the accent derives for them but the Manrope face is not bundled yet.
- The status icon's amber state now follows the palette's warning colour; the Status Center is redone in Stage 3.
- All limitations of 1.2E.30A stand, including the Extras panel not trapping keyboard focus.

*Device state.* The `internal` build of Stage 1 is installed in place on the Infinix and left there; the owner's theme (Follow system), profile (Full) and settings are as found, stay-awake was restored and the phone's `Download/Downwind` files were not touched. Nothing was downloaded. The Realme still holds 1.2E.29.

*Local records.* Baseline method and numbers: `.native-work/phase-1.2E.30C/baseline/README.md`.

**Standing limitations** — [downloads](DOWNLOAD_CAPABILITIES.md), [engine updates](ENGINE_UPDATES.md#limitations), [JavaScript sandbox](JAVASCRIPT_SANDBOX.md), [release items](RELEASE_ENGINE.md#open-blockers).

**Open release blockers** — signing key; license and notice review; no ARM64 run on Android 10; no 16 KB or Android 14+ device; unfinished UI design; build inputs only on the owner's machine. [Full list](RELEASE_ENGINE.md#open-blockers) · [Open owner decisions](RELEASE_ENGINE.md#open-decisions-for-the-owner)

**Next step** — Owner review of Stage 1, including the screenshots, and the commit decision. Then Stage 2 (components, Manrope, the AeroFlow dock, the Extras trees and focus containment, Appearance settings, motion and haptics, the thumbnail store), and in the owner's intended order after 1.2E.30C ([roadmap](ROADMAP.md)): reproducible fresh-clone builds, then first release readiness (1.5). Other media platforms follow the initial YouTube release.

Earlier checkpoints are in the [status history](STATUS_HISTORY.md). Keep this file to the current one ([how](../AGENTS.md#source-of-truth)).
