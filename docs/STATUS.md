# Development status

**Current checkpoint** — Home results, format selection and download review, December 13, 2026. It follows the file management and History reliability work (`f2cd754`; its checkpoint is in the [status history](STATUS_HISTORY.md#historical-file-management-and-history-reliability-checkpoint)). The owner approved the plan, reviewed the first build and asked for corrections to which formats each profile shows. **Corrections implemented; JVM tests, builds and lint pass; checked on the Infinix as listed below; approved by the owner on December 13, 2026, with authorization to commit and push this milestone.** No permission, dependency or engine pin changed.

**The app today** — as before. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

*What changed* ([specification](DESIGN_SYSTEM.md#format-selection-and-download-review)).
- **Lists by profile** (as corrected after the visual review, [DEC-17](BACKLOG.md#closed)). Simple and Advanced start with one choice for each resolution and frame rate and both audio file types, and offer **Show all available downloads** (Full's complete list, for that listing only) with **Show fewer downloads** to return. Advanced also has each quality's **Other formats** disclosure again. Full lists every choice. The old Simple "More options" stays gone.
- **Rows.** Quality and FPS badges, the size at the right as "≈ 145 MB", compact codecs in Advanced and Full, and **Recommended** only in Full, now bold in the primary text colour.
- **Quality presentation** (Automatic, Friendly badges, Normal text) replaces Quality names, is offered in every profile and migrates the old setting. Automatic is badges in Simple and Advanced and plain text in Full, so Advanced's Queue and History cards show the badge too.
- **Simple review** is a media header, one summary panel and the destination; Advanced and Full keep the labelled rows.
- **One engine change:** a listing's sources are now grouped by the frame rate their name states, not by "above 30", so 48, 50 and 60 FPS sources of one height and codec stay separate and cannot fail the listing. Each gets its own recommended choice. Nothing else in the engine changed.
- **Design rule 3 holds as first written:** every choice is reachable in every profile. The earlier amendment ([DEC-16](BACKLOG.md#closed)) is superseded by DEC-17.
- **Documents:** repeated sections of the design system removed ([TD-10](BACKLOG.md#closed)). Recorded as later work, not built: [IMP-22](BACKLOG.md#imp--improvements-and-deferred-features) (personalised preferences) and IMP-23 (custom download folder).

*Follow-up before the owner's visual review* (owner-requested, same day).
- **Frame-rate grouping is now tested.** The grouping moved out of the private parser into [`listingChoices`](ARCHITECTURE.md#download-flow-and-files) with no change in what it offers; fixtures mix 30, 48, 50 and 60 FPS sources.
- **Exact format kept.** JVM tests follow a choice, variants outside the curated list included, from the queue record through History to Redownload; the queued job and Redownload now use one lookup by saved name. On the Infinix (fixture copy, `jNQXAC9IVRw`): 240p AV1 with HE-AAC, outside the curated list, was picked in Full, stayed selected in Simple and was downloaded; the file is AV1 and HE-AAC. After Delete from device with the entry kept, Redownload preselected that variant and produced the same name and SHA-256, leaving one History entry.
- **[DEF-06](BACKLOG.md#closed) fixed:** every mention of the save folder comes from the publisher.

*Checks that ran* (final code, after the corrections). 288 JVM tests, 0 failures. `assembleDebug`, `assembleRelease`, `assembleInternal`, `assembleDebugAndroidTest`; `lintDebug` and `lintRelease` 15 results each, 0 errors; `check_release_apk.py` passes for `release` (19,217,703 B unsigned) and `internal` (19,225,967 B, SHA-256 `C0B8B0BB…2CFD`); `git diff --check` clean. Instrumented tests were not run.

*Device (Infinix X6837, API 33),* in a separate `internal` fixture copy (`me.ditom.downwind.fixture`, [how](TESTING.md)), with live look-ups of the approved samples.
- First build (before the corrections), `jNQXAC9IVRw` and `9PvO1I-ld64`: rows, badges and counts; warnings; a variant outside the curated list kept in Simple; the three presentation choices, though not in every combination; Simple and Advanced reviews and one short download from the Simple review; Light, Dark and OLED; font scale 0.85 to 2.0; a 360 dp width; landscape. The follow-up run is above.
- Corrections, `9PvO1I-ld64`, Dark, font scale 0.85, no download: Simple's complete list for Video and Audio and the return, a variant picked there staying listed and selected; Advanced's disclosures for video and audio, a picked variant holding its place while open and staying listed when closed, and its complete list and count (42, as Full); Full's list and **Recommended**; Automatic badges in Advanced. The "Low" wording was removed from the 360p and lower disclosure labels and re-checked. The other themes, font scales, widths and landscape were not repeated.

*Restored* (after every run). Font scale 0.85, density override 411, rotation and stay-awake as before; the fixture copy is uninstalled and its test downloads deleted; the five files in `Download/Downwind` are unchanged. No fixture run changed the owner's installation.

*Owner's installation,* upgraded in place with `adb install -r` at the owner's request (same signer, no download running): the corrected `internal` build (SHA-256 `C0B8B0BB…2CFD`) is installed for review. Its start-up log reports `entries=5 unreadable=0 unexplained=0`, and the five files in `Download/Downwind` have the same SHA-256 as just before. No app data was cleared. The app was left on Home.

*Not verified* ([VG-32](BACKLOG.md#vg--verification-gaps)). TalkBack; 48 or 50 FPS and HE-AAC-only listings on a device; reading the engine's JSON report and the view model's add step have no JVM test (both need Android; the add step ran on the device).

**Open work.** The [BACKLOG](BACKLOG.md#totals); VG-32 is new. Owner decisions that remain: DEC-01 to DEC-07, DEC-09, DEC-13 and DEC-14, and whether any remaining part of IMP-20 is wanted.

**Next step** — This milestone is closed. Further work needs a new owner approval.

Earlier checkpoints are in the [status history](STATUS_HISTORY.md). Keep this file to the current one ([how](../AGENTS.md#source-of-truth)).
