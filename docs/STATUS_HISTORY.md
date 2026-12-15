# Development status history

Completed checkpoints, newest first, as they were recorded. Statements about limitations, approvals, uncommitted work and next steps are historical; the [current checkpoint](STATUS.md) supersedes them. Phases before 1.2E.11 are in the [earlier timeline](#earlier-phases).

## Historical Support & Diagnostics checkpoint

**Milestone** — Support & Diagnostics, December 15, 2026 ([IMP-24](BACKLOG.md#imp--improvements-and-deferred-features) first-alpha scope built; [specification](DESIGN_SYSTEM.md#support--diagnostics); decisions [DEC-21 to DEC-23](BACKLOG.md#closed)). It follows the interaction-state refinement (`ad3206c`); the Alpha Settings Expansion and interaction-state checkpoint is in the [status history](STATUS_HISTORY.md#historical-alpha-settings-expansion-and-interaction-state-checkpoint). **Implemented; JVM tests, builds, lint and APK checks pass; checked on the Infinix in a fixture copy as listed; installed over the owner's app (`adb install -r`, December 15, 2026, 18:25: first-install date unchanged, no download running, the same internal build `F7280FFD…B759`, the seven files in `Download/Downwind` unchanged, the app not launched afterwards) and approved by the owner on December 15, 2026, with the first-alpha scope. Staged, not committed.** No permission, dependency, engine pin, Settings preference, network call or manifest entry was added; Status Center, Queue, History, storage and the engine are unchanged.

- **What it is:** Settings > Support & Diagnostics replaces the "In development" page: Readiness (Network and Engine from the Status Center's report; Notifications, Storage and Background activity from Android's answers, read off the main thread on opening, on resume and on Check again; Reaching YouTube always *Not tested*, App update always *Not checked*), Recent problems (failed and interrupted jobs with a plain cause and the Queue's next step; the last failed link check of the session), seven troubleshooting entries, an on-request diagnostic report (preview, Copy, Share), a link to GitHub issues with one public-issue warning, seven known limitations and one "In development" panel. Simple is compact, Advanced adds a fact or a time, Full adds codes and technical notes ([profile table](DESIGN_SYSTEM.md#support--diagnostics)).
- **Privacy by construction:** the report is built from a closed `DiagnosticFacts`; stored jobs are reduced to phase, failure code and time in one function; the failure code is recognised against the failure enums; the rule files import nothing that could carry a link, title or file name. The only new retained state is the category of the last failed link check, in memory ([ARCHITECTURE](ARCHITECTURE.md#support-and-diagnostics)).
- *Checks:* 349 JVM tests, 0 failures (20 new in `SupportTest`). `assembleDebug`, `assembleRelease`, `assembleInternal`; `lintDebug` and `lintRelease` 15 warnings each, 0 errors (unchanged); `check_release_apk.py` passes for `release` (19,498,099 B unsigned, 164,092 B more than the interaction-state build) and `internal` (19,505,663 B, SHA-256 `F7280FFD…B759`); 16 KB alignment passes (67 ELF files); seven `uses-permission` entries as before; `git diff --check` clean.
- *Device* (Infinix X6837, API 33, fixture copy `me.ditom.downwind.fixture` built `debuggable` so hand-made job records could be placed with `run-as`; no live YouTube request):
  - **All three profiles** shown: Readiness wording and facts, Recent problems with ages and codes, Troubleshooting with "Applies now" and Full's open entries, the report's disclosure.
  - **Induced states:** notifications revoked (row needs attention, action opened Android's notification settings, the page re-read on return after the grant); `RUN_ANY_IN_BACKGROUND` ignored (Background activity a problem, App settings opened Android's app page); `deviceidle whitelist` toggled (Battery optimisation on and off); Wi-Fi and mobile data off (Network a problem, Connection settings opened Android's network settings, a real link check then failed with the network category and appeared as "Last link check" without the link).
  - **Report:** created in Simple and Full; Copy changed its label, Share opened Android's share sheet. With three hand-made jobs titled `SECRETTITLE …` the page text and the report were searched for `SECRET`, `Holiday`, the sample link's id, `youtube.com` and `http`: none found.
  - **Layout:** font scale 2.0 at 360 dp (no clipping), landscape, Light theme, keyboard focus ring in the troubleshooting row's shape.
  - **Restored:** font scale 0.85, density override 411, rotation, appops, deviceidle, Wi-Fi and mobile data; the fixture copy is uninstalled; the owner's seven files in `Download/Downwind` have the same SHA-256; the owner's installed app (`1.0-internal`) was not touched.
- *Not verified* ([VG-35](BACKLOG.md#vg--verification-gaps)): TalkBack, the Realme, Android 10 and 14+, a live failure, Share to a real destination, and every state in every theme and profile.
- *Next:* the owner commits and pushes. Open items stay open: [VG-35](BACKLOG.md#vg--verification-gaps), the deferred [IMP-25 to IMP-29](BACKLOG.md#imp--improvements-and-deferred-features) and the [release blockers](RELEASE_ENGINE.md#open-blockers).

## Historical Alpha Settings Expansion and interaction-state checkpoint

**Milestone** — Alpha Settings Expansion, December 13, 2026. It follows Home results, format selection and download review (`451a62f`; its checkpoint is in the [status history](STATUS_HISTORY.md#historical-home-results-format-selection-and-download-review-checkpoint)). The owner approved the plan with two corrections to the format policy ([DEC-18](BACKLOG.md#closed)). **Implemented and verified as listed below; approved by the owner on December 15, 2026 with both rounds of corrections and the crash fixes, and the judgement calls recorded in [DEC-19 and DEC-20](BACKLOG.md#closed) accepted. Staged, not committed.** No permission, dependency or engine pin changed.

**The app today** — `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

*What changed* ([specification](DESIGN_SYSTEM.md#alpha-settings-expansion)). Every new setting's default keeps the earlier behaviour, so an upgrade needs no migration.
- **Six categories:** Appearance, Preferences, Experience, Files & History, Engine (renamed from Download Engine) and Support & Diagnostics (a working page since the Support milestone). Extras lists the first four.
- **Appearance:** OLED black for System in Android's dark mode, Rose and Lime accents, Neutral or Tinted surfaces, Standard or Enhanced contrast, Manrope, and a text size that never goes below Android's.
- **Preferences** (new): media type, quality, frame rate, video and audio format, which set only the first selection of a new listing ([policy](ARCHITECTURE.md#download-preferences)), and completion notifications.
- **Experience:** start screen, Downloads tab, after adding, the Home download strip and navigation labels.
- **Files & History** (new): save location, the delete box's starting state (IMP-18), the picture cache, unfinished downloads and Clear History, which leaves the files.
- **Engine:** an opt-in check when the app opens, at most once a day, which installs nothing ([engine updates](ENGINE_UPDATES.md)), and the component versions.
- **Simple's progress notification** shows percentage and time left without bytes or speed (part of IMP-19).

*Two crashes, fixed December 15, 2026.* The owner found the first during evaluation; the phone's crash log held the second ([DEF-09 and DEF-10](BACKLOG.md#closed)).
- **Appearance closed the app in Advanced and Full.** A hint with "15% or 30%" was run through `String.format`. `profileText` now formats only when it is given something to fill in; placeholders are filled as before. The device pass had missed it because it opened Appearance in Simple only.
- **The Home tip card could index past its list** during a fade between profiles. The fade now holds the tip itself.

*Owner corrections, December 15, 2026* ([DEC-19](BACKLOG.md#closed)). **Implemented; JVM tests, builds, lint and APK checks pass; checked on the Infinix in a fixture copy as listed below; installed over the owner's app.** Files & History passed the owner's evaluation and is unchanged.
- **Avoid unplayable presets** in Preferences, on by default ([rules](DESIGN_SYSTEM.md#alpha-settings-expansion)).
- **Queue to History** when the last download finishes successfully with the Queue on screen, unless Downloads opens on Queue.
- **Motion** adds Normal, which animates even with Android's animations off.
- *Checks:* 326 JVM tests, 0 failures. `assembleDebug`, `assembleDebugAndroidTest`, `assembleRelease`, `assembleInternal`; `lintDebug` and `lintRelease` 15 warnings each, 0 errors; `check_release_apk.py` passes for `release` (19,324,375 B unsigned) and `internal` (19,333,279 B, SHA-256 `3915D850…FE0C`, rebuilt with the identical hash); `git diff --check` clean.
- *Device* (fixture copy, one live look-up each of the approved samples `jNQXAC9IVRw` and `yXGKcAK3qGc`, six 634 kB downloads of `jNQXAC9IVRw`, Android's ingress limit set for the downloads and reset):
  - **Avoid unplayable presets:** shown in Simple, Advanced and Full with each profile's wording; on by default; Off survived a force-stop; Reset turned it on. In `yXGKcAK3qGc`, whose 1440p choices all carry "This device may not play it": preferred 1440p selected 1080p60 MP4 with the switch on and 1440p60 WebM with it off; preferred 4K selected 1080p60 on and 1440p60 off.
  - **Queue to History:** with the Queue chosen by hand while a download ran, Downloads opens on Automatic and on History moved to History when it finished; on Queue stayed on the empty Queue. A download finishing while on Home left Home as it was.
  - **Motion:** frames drawn while the Extras panel closes by Back (touch left out): with Android's animations on, Follow system 33–37, Normal 27–64, Reduced 16–37, Off 2; with them off, Follow system 2, Normal 29–64, Reduced 2, Off 2. The four segments fit at font scale 0.85 and density 411.
  - Restored: Android's three animation scales 1.0, ingress limit off, stay-awake off; the fixture copy and its six exports are removed; the owner's six files in `Download/Downwind` have the same SHA-256.

*Second round of corrections, December 15, 2026* ([DEC-20](BACKLOG.md#closed), [DEF-07](BACKLOG.md#closed) closed). **Implemented; JVM tests, builds, lint and APK checks pass; checked on the Infinix in a fixture copy as listed; installed over the owner's app (below).**
- **One selection policy** ([rule](ARCHITECTURE.md#download-preferences), [design](DESIGN_SYSTEM.md#alpha-settings-expansion)): the switch is part of the quality rule. Automatic selects the highest eligible quality (playable with Avoid unplayable presets on, any with it off), with no 1080p ceiling and no Recommended gate; a set quality falls to the closest lower one; frame rate and file format apply within it. With the switch on an unplayable choice is never selected automatically; with none eligible nothing is selected and a note says so. The hint under the switch describes this per profile.
- **Queue progress:** every profile shows percentage, estimated time left, bytes of the total and speed on the card; Advanced and Full add the stream and, outside a transfer, the stage, identically; Details holds static facts only. Unmeasured values say so ("Estimating time left…", "Time left unknown"); nothing is invented.
- *Checks:* 329 JVM tests, 0 failures (a seeded property test of the selection over 300 random listings, every preference combination, in two input orders; one test per progress case). `assembleDebug`, `assembleDebugAndroidTest`, `assembleRelease`, `assembleInternal`; `lintDebug` and `lintRelease` 15 warnings each, 0 errors; `check_release_apk.py` passes for `release` (19,329,127 B unsigned) and `internal` (19,336,607 B, SHA-256 `3D1FCADE…599F`); `git diff --check` clean.
- *Device* (fixture copy; live look-ups and downloads of the approved samples `jNQXAC9IVRw` and `yXGKcAK3qGc`, throttled with Android's ingress limit, reset afterwards):
  - **Selection** on `yXGKcAK3qGc`, whose 1440p choices all carry "may not play": Automatic with the switch on selected 1080p60 MP4; off, 1440p60 WebM; preferred 720p, 720p60 MP4. The "nothing playable" case and the unplayable-quality-with-a-playable-variant case need a listing no approved sample offers and are covered by JVM tests only.
  - **Progress** on a merged 1080p60 WebM, one job seen in Full, Advanced and Simple: Full and Advanced showed percentage, time left, bytes of total, speed and "Video stream" on the card, Full with Details closed; Simple showed the same four without the stream. A stream change showed "Estimating time left…" for one report, then the figures again. The stage wording ("Merging video and audio", "Saving to Downloads") was not seen on screen (the stage lasts under a second); the job at 40 kB/s later timed out, which showed the Interrupted card with its kept data and Resume as before.
  - Restored: Android's animation scales, ingress limit, stay-awake; the fixture copy and my three exports are removed. Two files in `Download/Downwind` dated 13:20 (a 480p `9PvO1I-ld64` and a second 1440p60 `yXGKcAK3qGc`) are the owner's own and were not touched.

*Checks that ran before these corrections.* 319 JVM tests, 0 failures. `assembleDebug`, `assembleDebugAndroidTest`, `assembleRelease`, `assembleInternal`; `lintDebug` and `lintRelease` 15 warnings each, 0 errors; `check_release_apk.py` passes for `release` (19,318,267 B unsigned, 100,564 B more than at `451a62f`) and `internal` (19,327,283 B, SHA-256 `76CD562C…31B2`); `git diff --check` clean. Instrumented tests were not run.

*Device (Infinix X6837, API 33),* in a separate `internal` fixture copy (`me.ditom.downwind.fixture`, [how](TESTING.md)), with live look-ups of the approved samples `jNQXAC9IVRw` and `9PvO1I-ld64` and one download. The runs below this list's first entry were made before the two crash fixes; the wording of the Reset appearance dialog was changed after them and not looked at again.
- **Crash fixes** (December 15, fixture copy of the fixed code): all six Settings categories in Simple, Advanced and Full; Appearance also with dynamic colour, Monochrome and an adjusted custom accent; Engine also after an update check. 168 profile switches with Home tips rotating, no crash. With a temporary build whose Simple list had five tips, the old tip card crashed (`Index 8 out of bounds for length 5`); the fixed card passed four runs of switching to Simple and 18 further switches each.
- **Upgrade in place** from a `451a62f` build: appearance and profile settings kept; with everything Automatic the preselection is the same (`9PvO1I-ld64`, 1080p60 MP4).
- **Preferences:** 720p, Standard and WebM preselected 720p WebM, shown checked although outside the curated list; 4K on a 360p video selected the best without a notice; Audio only with OGG selected OGG; a manual pick survived a Video and Audio switch; a later settings change did not reselect; Reset restored the defaults and a profile switch kept the values.
- **Download and notifications:** the file from the OGG preference is Ogg with Opus. Simple's progress read percentage and time left; with completion notifications off, no result notification; without permission, Preferences says Android is not showing notifications.
- **Experience:** start on Downloads and Last used, a shared link overriding the start screen, Downloads opening on the Queue while empty and on History, the strip off, Icons only.
- **Files & History:** pictures cleared from 25 kB to 0; Keep for redownload started the delete box checked; Clear History removed the record and left the file.
- **Engine and Support:** the check on opening found yt-dlp 2026.12.12 and installed nothing; no second check on the next start; components collapsed in Simple, with licences and the WebView version in Full; the Support page.
- **Recreation:** a text size change stayed on Appearance, and Home kept the link, listing and selection. The open review sheet kept its format through a system font scale change and a rotation, and Cancel queued nothing.
- **Layout and themes:** font scale 2.0 with Extra large at 360 dp (Home, review sheet, Extras); Extras' four entries in landscape; System with OLED black, Rose, Tinted, Enhanced and Manrope; Light with Lime; dynamic colour still takes precedence.

*Restored.* Font scale 0.85, density override 411, rotation, stay-awake and night mode as before; the fixture copy is uninstalled and its one export deleted; the five files in `Download/Downwind` are as before.

*Owner's installation,* upgraded in place with `adb install -r` on December 15 (same signer, no download running): the `internal` build of the crash fixes (`76CD562C…31B2`) was installed. On December 15 (12:41) the build with the corrections (`3915D850…FE0C`) replaced it the same way: first-install date unchanged, no download running, the six files unchanged. The app was not launched afterwards, because the phone was in use. Its start-up log reports `entries=5 unreadable=0 unexplained=0` as before, the five files in `Download/Downwind` have the same SHA-256, and the profile and theme shown in Extras are unchanged. Appearance opens there in the owner's current profile, Simple; Advanced and Full were checked in the fixture copy only, so no preference of the owner's was changed.

*Interaction-state refinement, December 15, 2026* ([DEF-11](BACKLOG.md#closed), [specification](DESIGN_SYSTEM.md#interaction-states)). **Implemented, checked on the Infinix, installed over the owner's app and approved by the owner on December 15, 2026 (DEF-11 closed; VG-34 stays open). Staged, not committed.** Strictly visual; no setting, component or behaviour changed, and no permission, dependency or pin.
- **Cause:** Material's ripple is the app-wide default. It paints press, hover and focus layers over the whole rectangle of the node it is attached to, so hand-built rows, segments, tiles and dock items showed rectangles, and a pointer's hover lit them. Reproduced before the change in a baseline fixture copy through scrcpy: hover lit the whole Downloads dock cell, a whole segment of the profile control and a whole Extras entry; a Tab press showed a rectangular focus layer. A touch tap left nothing behind on the Infinix; the persistent highlight after touch seen on the Realme was **not reproduced** (that phone was not available; hover-after-touch is the unconfirmed hypothesis, [VG-34](BACKLOG.md#vg--verification-gaps)).
- **Change:** one `Feedback` indication (`Interaction.kt`) replaces the ripple app-wide: a shape-matched press layer at the Motion setting's pace, **no hover**, a shape-matched focus ring only in keyboard mode. `shapedClickable`, `shapedSelectable` and `shapedToggleable` carry the shape; segments and dock items use their markers' shape and inset. Material parts keep a ripple with hover and drag alphas at zero.
- *Checks:* 329 JVM tests, 0 failures. `assembleDebug`, `assembleRelease`, `assembleInternal`; `lintDebug` and `lintRelease` 15 warnings each, 0 errors; `check_release_apk.py` passes for `release` (19,334,007 B unsigned) and `internal` (19,342,991 B, SHA-256 `947151F3…D142`); 16 KB alignment passes; `git diff --check` clean.
- *Device* (fixture copy beside the owner's app, a mouse through scrcpy, touch and Tab through `adb`): hover over a dock cell, a segment, a branch entry, a Settings row and the Paste and clear buttons drew nothing (pixel values equal to the unhovered ones); press in the dock, the profile and Motion segments, a branch entry, a Settings row, a switch row and Check URL drew a layer in the component's own rounded shape; Android's animations off still showed it at once; the Tab focus ring followed a segment, the Extras dock item and the Queue segment and was gone after a touch tap; Paste (a Material button) showed a pill-shaped focus layer. Not checked by eye: every row type under every theme ([VG-34](BACKLOG.md#vg--verification-gaps)).
- *Restored:* animation scales 1.0, the fixture copy uninstalled, the owner's saved files unchanged by SHA-256; the owner's app upgraded in place (same signer, first-install date unchanged, no download running; the app was not launched afterwards). The replaced build was `3D1FCADE…599F`; its APK copy is only in the session's temporary folder, so restoring it means rebuilding the previous commit.

*Not verified* ([VG-33](BACKLOG.md#vg--verification-gaps) and, for interaction states, [VG-34](BACKLOG.md#vg--verification-gaps)). Stage wording on the Queue card on a device; the note for a listing with nothing playable on a device; wrapping of the progress figures at 360 dp or with large text; TalkBack; other Android versions; Open Queue after adding; confirming after a recreation; the result notification left on; a notification tap overriding the start screen; the higher-quality fallback line; Reset experience; Normal and Reduced motion on screens other than the Extras panel; the four motion segments at 360 dp or with large text; platform-drawn effects (press ripple, overscroll) under Normal with Android's animations off; Queue to History with several jobs or after a pause.

**Open work.** The [BACKLOG](BACKLOG.md#totals); VG-33, VG-34, DEF-07, DEF-08, DEF-11 and IMP-24 are new; DEF-09 and DEF-10 were found and closed. Owner decisions that remain: DEC-01 to DEC-07, DEC-09, DEC-13 and DEC-14, and whether any remaining part of IMP-20 is wanted.

**Next step** — The owner commits and pushes when ready (the repository is public: that is publication). The open verification gaps stay registered in [VG-33](BACKLOG.md#vg--verification-gaps), with TalkBack ([VG-01](BACKLOG.md#vg--verification-gaps)) and the other earlier gaps.

Earlier checkpoints are in the [status history](STATUS_HISTORY.md). Keep this file to the current one ([how](../AGENTS.md#source-of-truth)).

## Historical Home results, format selection and download review checkpoint

**Milestone** — Home results, format selection and download review, December 13, 2026. It follows the file management and History reliability work (`f2cd754`; its checkpoint is in the [status history](STATUS_HISTORY.md#historical-file-management-and-history-reliability-checkpoint)). The owner approved the plan, reviewed the first build and asked for corrections to which formats each profile shows. **Corrections implemented; JVM tests, builds and lint pass; checked on the Infinix as listed below; approved by the owner on December 13, 2026, with authorization to commit and push this milestone.** No permission, dependency or engine pin changed.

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

## Historical File management and History reliability checkpoint

**Milestone** — File management and History reliability, with its owner-requested refinements and the Home layout changes, December 13, 2026, owner-approved. It follows the Experience Profile refinement (`5276f0b`; its checkpoint is in the [status history](#historical-experience-profile-refinement-checkpoint)). **Implemented; JVM tests, builds and lint pass; verified on the Infinix as listed below; reviewed and approved by the owner; the owner commits and pushes.** The approval does not close the gaps under *Not verified*. No permission, dependency or engine pin changed. History gained two optional keys, and FFmpeg now muxes bit-exactly.

**The app today** — as before. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

*What Android does to a saved file* (measured on the Infinix with shell-made changes; [details](ARCHITECTURE.md#saved-files-and-history-integrity)). A renamed or moved file, even one moved out of Download, keeps its identity and stays openable. A file moved onto the saved one takes over its identity, name and folder. After an overwrite, MediaStore keeps reporting the old size. A file in Android's bin still opens. A file deleted, or deleted and recreated, is gone from the app's view.

*Fixed* ([DEF-04, DEF-05](BACKLOG.md#closed)).
- **Delete from device could remove a different file** that had been moved or written over the saved one. The file's real size, and now its content, must match.
- A renamed, moved or replaced file looked normal and offered a Delete that was always refused. It now reads **Changed outside Downwind**: Open and Share work, Delete from device is disabled.
- A file in the bin looked available. It now reads **File unavailable** until restored.
- Open and Share check the file again at the tap. "No app can open this file" is no longer worded as a missing file.
- A deletion is reported as recorded only if History was written, and is recorded even if the screen has closed.
- Recovery no longer forgets a committed file when MediaStore gives no answer, and one failing job no longer stops the others.
- The 500-entry limit can no longer drop the entry just added after a clock change.
- The disabled **Delete from device** menu item was drawn in the warning red, as if usable.
- Redownload keeps its saved format if Android ends the app during the look-up (by inspection; not run on a device).
- The Remove confirmation no longer says the file is in Downloads/Downwind, which a moved file is not.

*Refinements* (owner-requested).
- **Content check before deletion.** History keeps the SHA-256 that publication already verified; Delete from device reads the file off the main thread and refuses other content, even with the same name and size. **Entries made before this have no SHA-256 and are never deleted by the app**: a dialog says so and points to a file manager.
- **Redownload replaces its "File deleted" entry** only when it was started from that entry and completes with the same source, format and SHA-256. Otherwise both entries stay. This needed [bit-exact muxing](ARCHITECTURE.md#saved-files-and-history-integrity): WebM and Ogg outputs otherwise differ on every run.
- **Retry** takes Check URL's place after a lookup failure that another try could pass (all but an unrecognised link). Changing the link brings Check URL back.
- **Home tips.** One long Simple tip wrapped to two lines and set the height for all of Simple's tips. It is shorter; every tip now fits one line on the test phone.
- **Home arrangement** ([description](DESIGN_SYSTEM.md#home-and-downloads-refinement)). The wordmark, link field and actions stay in the upper-centre position while idle, typing (lifted only if the keyboard needs it), checking and after a failed check. With a result the wordmark moves into the top bar, level with the Status Center, and only the format list scrolls, without a scrollbar, under one faint hairline below the link section; the whole page scrolls instead where the list would be too small. The selected format and **Review download** sit in a raised panel of their own above the dock.

*Added for [DEF-01](BACKLOG.md#def--unresolved-defects), still unresolved.* A local event log beside History (times and random entry ids only) and one logcat summary at app start: `history entries=N unreadable=N unexplained=N`, then the last 20 events. Nothing is sent anywhere. A 12:28 screenshot of the December 12 incident, kept on the owner's machine, shows the whole list with only the four test entries, so the entry was already gone before the test cleanup; the cause is still unknown.

*Checks that ran* (final code). 261 JVM tests, 0 failures. `assembleDebug`, `assembleRelease`, `assembleInternal`, `assembleDebugAndroidTest`; `lintDebug` and `lintRelease` 15 results each, 0 errors, unchanged; `check_release_apk.py` passes for `release` (19,199,487 B unsigned) and `internal`; `git diff --check` clean.

*Device (Infinix X6837, API 33).* All checks ran in separate fixture apps (`me.ditom.downwind.fixture`, own data, removed afterwards; [how](TESTING.md)).
- **Device tests** (debug copy, before the Home change): saved-file (12), publication, queue, recovery, postprocessing, multistream and coordinator tests, 38 in all, 32 passed and 6 opt-in cases skipped. The recovery kill points during transfer, merge and publication passed earlier that day, before the refinements. The saved-file run found a fault in the new content check: it refused untouched files because Android's media storage moves a file's status-change time by itself. That time is no longer compared.
- **Refinements** (internal copy, approved sample `jNQXAC9IVRw`): Retry, Check URL and Cancel with Checking… in place (Retry in all three profiles, the failure produced by blocking that one package's network); tips one line in all three profiles; an OGG download deleted with its entry kept, then redownloaded, leaving one entry.
- **Large merged video** (internal copy with a temporary timing log that is not in the final code; owner-approved sample `9PvO1I-ld64`): 1080p60 WebM, VP9 and Opus merged, 91,261,735 B. Downloaded and published; a pulled copy decodes from end to end without errors (FFmpeg) and it played in the phone's video player. **Delete from device** with the entry kept: content check and deletion took 174 ms off the main thread, 4 of 134 frames janky around it; a second deletion took 176 ms. The file had just been written or read, so these are likely cached reads. **Redownload** preselected the saved format and produced the same SHA-256; one entry remained (`ADDED`, `REPLACED`, `unexplained=0`).
- **Home layout,** first version (the same copy): the scrolling, failed-check, Retry, Cancel and keyboard behaviour in the three profiles.
- **Home header and selection panel,** the final version (internal copy): idle unchanged, the wordmark level with the Status Center on a result, the move back on clearing (screen recording) and after leaving Home and returning; the list ending above the panel; checking, keyboard over a result and Audio only; Light, Dark and OLED; Simple, Advanced and Full; font scale 1.5 and 2.0 (panel stacked) and landscape. Device settings were put back. The large-file and Redownload checks were not repeated: no code they exercise changed.

*Owner's installation,* upgraded in place with `adb install -r`; the installed `internal` build (SHA-256 `C46D3BB4…023B71`, 19,207,827 B) is left installed. The five files in `Download/Downwind` have the same SHA-256, size and time as just before the install. History shows the same five entries after the install, and the log of the installed build reports `entries=5 unreadable=0 unexplained=0` with no new History event. While recording the owner's History before the install, an automated tap landed on a YouTube notification banner and opened YouTube; nothing in Downwind changed ([precaution](TESTING.md)). No app data was cleared and nothing was uninstalled from the owner's installation. The owner confirmed that removing the 480p file and its History entry was intentional.

*Not verified* ([VG-29](BACKLOG.md#vg--verification-gaps), [VG-31](BACKLOG.md#vg--verification-gaps)). Changes made by a real file manager (the shell made them); Android's consent request, which this permission set may never reach; MediaStore not answering, a full disk and a refused delete on a device; Android 10 and 11; content-check time on an uncached or much larger file; TalkBack on the new chip, dialog, checking line and result layout; the new chip in the light and OLED themes and in Advanced and Full; the result layout in split screen, on a tablet or with Reduced or Off motion. By inspection, where the keyboard or a smaller window makes the whole page scroll, the list returns to its top. While "Link check cancelled." shows, the idle group sits slightly higher, as before. Limits that remain are in [IMP-20](BACKLOG.md#imp--improvements-and-deferred-features).

**Open work.** The [BACKLOG](BACKLOG.md#totals). Owner decisions that remain: DEC-01 to DEC-07, DEC-09, DEC-13 and DEC-14, and whether any remaining part of IMP-20 is wanted.

**Next step** — The owner commits and pushes the approved work. Further work needs a new owner approval.

## Historical Experience Profile refinement checkpoint

**Milestone** — Experience Profile refinement across the app, December 13, 2026, owner-approved after the Home and Downloads refinement (`ab33c0f`; its checkpoint is in the [status history](#historical-home-and-downloads-refinement-checkpoint)). **Implemented; JVM tests, builds and lint pass; installed on the Infinix and checked there as listed below; reviewed visually and approved by the owner; the owner commits and pushes.** The approval does not close the gaps under *Not verified*. Only wording, what each profile shows and the active-download strip changed. No engine, storage, queue rule, preference, dependency, permission or pin changed.

**The app today** — as before. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

- **What changed** is tabled in [DESIGN_SYSTEM](DESIGN_SYSTEM.md#profile-refinement): a one-line Settings directory in Simple, which also no longer names the stored accent while dynamic colours are on (in every profile); plain thumbnail wording with the privacy facts kept; the Home option count and "Recommended" mark only where they mean something; the strip following the Queue card's profile rules; the Recovery panel left out in Simple only when there is nothing to go back from; a status word in Simple for rows that need a look; smaller wording fixes.
- **Kept by owner decision:** the **Check URL** label and the Queue and History card designs. Deferred items are one row, [IMP-19](BACKLOG.md#imp--improvements-and-deferred-features).

*Checks that ran.* 237 JVM tests, 0 failures. `:app:assembleRelease :app:lintRelease :app:assembleInternal` build; release lint reports 15 results, the same number as at the previous checkpoint. All were rerun after the "Recommended" correction below. Gradle needed Android Studio's JDK with `--no-daemon --no-configuration-cache` (a running daemon held a removed JDK).

*Device (Infinix X6837, API 33).* The `internal` build (SHA-256 `EBAF4095…68F21F`, 19,181,223 B, arm64-v8a, same signer) is installed over the owner's with `adb install -r`, data kept, and is left installed. The screens below were seen on the build before the correction (`AF0BF6B1…CC0506`), which differs only in the "Recommended" rule. Seen: in Simple, the one-line directory, also with dynamic colours on ("Wallpaper colours"), no accent line, the Quality names group, the new profile cards, the Recovery panel with an installed engine update, and Status Center icons only when online and the word for No connection alone with Wi-Fi and mobile data off, with Review issues; in Advanced and Full, two-line directory rows, the accent value, each density and thumbnail wording, the Engine page and (Advanced) a word on every status row; the Simple thumbnail wording at font scale 1.5; the Privacy sentence.

*Live look-up (approved, one, sample video `jNQXAC9IVRw`, nothing downloaded).* Simple showed no count and no "Recommended" on its video rows; with **More options** "13 download options" and the labels, without "from N formats". Advanced showed "13 download options" and Full "13 download options from 17 formats", both with the labels. A selection kept from **More options** stayed listed in Simple, with the recommended row beside it labelled. **One fault found and corrected:** Simple's **Audio only** tab marked both M4A and OGG "Recommended" with nothing to tell them apart from. The label now needs a listed choice that is not recommended, or alternatives that can be opened. The correction is covered by the unit test and has not been seen on the device (no second look-up).

*Not verified.* The corrected Simple audio labels on a device; the active-download strip (needs an approved download); Simple with the bundled engine in use (no Recovery panel), which would have meant rolling back the owner's engine; the update-available directory line and engine issue text (no update was available); the Welcome screen; the other status states; TalkBack ([VG-30](BACKLOG.md#vg--verification-gaps)). Unit tests cover the profile rules behind them, not the screens.

*Restored.* After the look-up: Simple, Light (the theme the owner had set by then), font scale 0.85, and the four files then in `Download/Downwind` and their History entries are unchanged. Only the profile was switched, and the update cleared the unsaved look-up. No download or engine action was made, and no file or app data was removed by the checks. The engine in use is the owner's installed update (yt-dlp 2026.12.12; the bundled pin is 2026.11.23). The 1440p MP4 seen earlier that day in `Download/Downwind` was deleted by the owner on purpose (confirmed by the owner); it is not a fault and no check removed it.

**Open work.** The [BACKLOG](BACKLOG.md#totals) (87 entries; VG-30 and IMP-19 are new in this checkpoint). Owner decisions that remain: DEC-01 to DEC-07, DEC-09, DEC-13 and DEC-14.

**Next step** — The owner commits and pushes the approved refinement. Future development is owner-led and incremental.

## Historical Home and Downloads refinement checkpoint

**Milestone** — Home and Downloads refinement with the permanent Experience Profile philosophy, December 12, 2026, owner-approved after the Download Engine and About refinement (`9369391`; its checkpoint is in the [status history](STATUS_HISTORY.md#historical-download-engine-and-about-refinement-checkpoint)). **Implemented and verified as listed below; awaiting the owner's review; not committed or pushed.** Scope was Home (layout, check, cancel, skeleton, notice), the Queue and History cards and the profile philosophy; after the owner's review it was revised twice (December 13, 2026): a truthful-deletion correction, then profile-aware cards, deletion with an optional kept entry, and Redownload. No engine processing, update source, native component, dependency, permission, pin or queue rule changed, and no download was started. The one persistence change is an optional `deleted` key in a History entry's file (absent reads as false, so earlier entries load unchanged).

**The app today** — as before. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

- **Profile philosophy** (permanent, owner-approved) is recorded in [DESIGN_SYSTEM](DESIGN_SYSTEM.md#experience-profile-philosophy) and referenced from AGENTS.md and CLAUDE.md. `cardFacts` in `ExperienceRules.kt` is where the cards read it.
- **Home.** The wordmark sits with the link group around the upper quarter while idle and moves up when checking, with a result, with the keyboard open or in a short window; the Status Center stays at the top right; the explanatory paragraph is gone; the label is "Type or paste a YouTube link". While checking, Cancel replaces Paste in the same row beside Checking…, and a text-free skeleton outlines the result. Cancelling shows "Link check cancelled." for 5 seconds (or the accessibility timeout) above the dock and strip, with a thin countdown line. Design in [DESIGN_SYSTEM](DESIGN_SYSTEM.md#home-and-downloads-refinement).
- **Queue.** Media icon, quality badge (friendly names only), real resolution (1080p60), container, size; the chip names the stage (Preparing, Downloading, Checking, Merging or Processing, Saving) besides the earlier states; filled Pause, Resume or Retry with More at the trailing edge. **Simple:** nothing technical and no Details; percentage and time left on a running job. **Advanced:** no Details; one compact line ("H.264 + AAC-LC · 2 streams, merged on this device") and received bytes, speed and stream on the progress line. **Full:** the Simple card with one **Details** disclosure holding codecs, frame rate, streams, media type, exact size, file name, video and stream IDs and a running job's transfer figures.
- **History.** The same badge and icon; time only under Today and Yesterday, weekday or date where the heading does not give it; Advanced adds the codecs beside the time, Full has the one **Details** disclosure (codecs, frame rate where recorded, media type, exact size, file name, video ID), Simple has neither. Filled **Open**, **Remove** (record only), **More** with Share, **Copy link** (the video page rebuilt from the stored ID) and **Delete from device**: the confirmation (red heading) has an unchecked **Keep in history for redownload** box. A confirmed in-app deletion removes the entry, or with the box ticked keeps it as **File deleted** with **Redownload** in place of Open (Redownload fills Home with the rebuilt link and runs the ordinary check and review; the saved format is preselected only if still offered, otherwise Home says another was selected). Denial, cancellation, failure, an unseen file and "already gone" leave the entry untouched; a file that is merely unavailable is never called deleted. A Settings default for this is deferred ([IMP-18](BACKLOG.md#imp--improvements-and-deferred-features)).

*Checks that ran (after the second revision).* 231 JVM tests pass, 0 failures (40 in [HomeDownloadsRefinementTest](../app/src/test/java/me/ditom/downwind/HomeDownloadsRefinementTest.kt)). Added or changed for this revision: what each profile shows and that Simple has no lines, Advanced has no Details and Full has them once with nothing on both card and Details; the frame rate neither repeated nor invented; the progress line against Full's detail parts; History actions (Open, Redownload, a merely missing file never treated as deleted); that only a confirmed in-app deletion changes the entry (removed, or marked deleted when kept) and that denial, failure, an unseen file, "already gone", an unanswered recheck and a consent that left the file all leave it as it is; persistence of the deleted marker across a new `DownloadHistory`, an entry written before the marker reading as not deleted, and removing a kept entry; Redownload restoring the saved format only when the listing offers exactly it; wording. `:app:assembleInternal :app:lintInternal` build clean; lint reports the same 15 results as before, none new. `git diff --check` reports only line-ending warnings. The `internal` build (SHA-256 `AE6EB88F…77FD4`, 19,178,519 B, arm64-v8a, same signer as the installed one) is installed over the owner's with `adb install -r` (data kept; no service was running).

*Correction before acceptance (December 13, 2026).* A file Downwind cannot see is no longer reported as deleted or already gone. Under scoped storage an empty MediaStore answer cannot prove absence, so Delete from device now says "File unavailable. Downwind cannot find or open it, so nothing was deleted." in that case, and the File unavailable detail says the file may have been deleted, moved or renamed, or that Android may no longer let Downwind see it. Confirmed deletion, confirmed absence, no answer from MediaStore and permission denial have their own messages; the History record and the name-and-folder check before any delete are unchanged and no permission was added. Not exercised on the device: an unseen file or a refusal (the owner's files are visible to the app and were not touched), so these outcomes are unit-tested only. The Home layout with the keyboard open **was seen** on the Infinix (Simple, Dark, font scale 0.85): the wordmark, link field, Paste and Check URL stay in view above the keyboard, the dock is hidden, the hint stays at the bottom, and closing the keyboard returns the normal layout.

*Seen on the Infinix X6837 (API 33), second revision.* History in Simple, Advanced and Full: Simple without codecs or Details, Advanced with the codecs beside the time, Full collapsed and expanded (codecs, frame rate, media type, exact size, file name, video ID); the real paused download and, from simulated records (a temporary harness, not in the repository), downloading with and without a total, merging, saving and the other states in the three profiles, including Full's transfer figures under Details; font scale 1.5 at density 540 (narrow, wrapped, buttons flowing). Deletion on disposable files only: without the box (file removed from the device, entry removed, notice "File deleted from this device and removed from history."), with the box (file removed, entry kept as File deleted with Redownload), the kept entry still there after a force-stop and restart, an externally deleted file showing File unavailable with Open disabled and no Redownload. Redownload on a kept entry of the approved sample (look-up only, nothing queued): Home filled with the rebuilt link, the check ran, the saved 360p was selected; for a kept 2160p entry (not offered) Home said another format was selected. Earlier in the session: the keyboard-open Home layout (see the correction above).

*Found at the start of this session.* The owner's profile was **Advanced** and the theme **System** (the earlier note said Simple and Dark), so those were restored, not the earlier values. The owner's 348 MB 1440p60 WebM was no longer in `Download/Downwind`; the owner has since confirmed that they deleted it intentionally through Downwind during their visual evaluation, so this is **not** a defect. Its History entry reads File unavailable. The owner's other observations about file deletion and externally moved files remain open as [DEF-03](BACKLOG.md#def--unresolved-defects) for a separate investigation.

*Restored.* Profile Advanced, theme System, font scale 0.85, density 411, rotation 0, stay-awake off; the owner's five remaining files in `Download/Downwind` and the owner's History entries are as found, and the owner's paused download was not resumed; every disposable entry and file was removed.

*Not verified.* Android's consent request for Delete from device (the test files were the app's own, so Android asked nothing), TalkBack, a real running download in the new Queue layout, the notice under a system accessibility timeout, and the unseen-file, denied and failed-delete paths and a Redownload that restores a saved format different from the default (unit-tested only; [VG-29](BACKLOG.md#vg--verification-gaps)). The instrumented suite was **not run** ([VG-09](BACKLOG.md#vg--verification-gaps)): it replaces the owner's installation with the debug build. [DEF-01](BACKLOG.md#def--unresolved-defects) is **not** resolved. Licensing, release and engine items are unchanged and still open.

**Open work.** The [BACKLOG](BACKLOG.md#totals) (85 entries; VG-29, DEF-03, IMP-18 and TD-10 are new in this checkpoint). Owner decisions that remain: DEC-01 to DEC-07, DEC-09, DEC-13 and DEC-14.

**Next step** — The owner reviews Queue and History (all three profiles, the deletion box, Redownload) on the device; nothing is committed or pushed. The comprehensive profile refinement of the rest of the app needs its own approval. Future development is owner-led and incremental; the provisional milestones (E31.1 to E31.5) are not an approved execution sequence.

## Historical Download Engine and About refinement checkpoint

**Milestone** — Download Engine and About refinement, December 12, 2026, owner-approved after the Settings redesign (`7e93b0b`; its checkpoint is in the [status history](STATUS_HISTORY.md#historical-settings-redesign-checkpoint)). **Implemented and verified as listed below; visually approved by the owner; committed and pushed.** Scope was the Download Engine page, About, Privacy Policy and Licenses: no engine processing, security check, update source, installation, native component, dependency, permission, pin or unrelated preference changed, and no engine check, install, rollback or download was started.

**The app today** — as before. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

- **Download Engine** (renamed from Engine & Updates in the Settings directory, category bar, Extras tree, Status Center, Review issues and descriptions; destinations and Back unchanged). Three parts: the **active engine** (large version in a neutral panel; a bundled engine shows once with a "Bundled with the app" pill, an installed update shows a connected version rail to the bundled engine it falls back to, Advanced and Full only); **Updates** (one status line for Not checked yet, Checking, No newer version found, Update available, Update found earlier or Check failed, the time of the check, Install only for a version found in this session, never automatic; Advanced and Full add the last check and the official source; Full adds an expandable account of the signature, SHA-256, release-version, offline compatibility and fallback rules, worded as rules and not as results); **Recovery** (a separate panel with a bar at its edge: Use earlier engine as before, or a plain reason it is not available). The state and action rules are pure and tested ([EnginePresentation.kt](../app/src/engine/kotlin/me/ditom/downwind/presentation/EnginePresentation.kt)). The page says an update replaces yt-dlp and its challenge scripts only; Python, FFmpeg and OpenSSL change with an app update.
- **About** (identical in all profiles): "Downwind" over "Media Downloader" with faint wind lines, version and status pills, the responsible-download sentence; a Transparency group (Privacy Policy "Provisional", Licenses "Review in progress"); a Project license panel (no final license selected, GPL-3.0 remains proposed) and a Source code row (xtditom/Downwind, external-link mark, the same repository link).
- **Privacy Policy and Licenses** (identical in all profiles): a status panel, then sections. Privacy: on this device, network connections (YouTube, i.ytimg.com, GitHub), storage and backups, your controls. Licenses: project license, a card per bundled component (version, license identifier, whether its text is in the app, the existing license-text viewer), and "Not yet reviewed" (AndroidX and Compose, the logo) marked Unresolved. The Material Symbols text is still not bundled.
- **Design** in [DESIGN_SYSTEM](DESIGN_SYSTEM.md#download-engine-and-about-refinement); mechanism in [ARCHITECTURE](ARCHITECTURE.md#application-layer-and-platform-boundary).

*Checks that ran.* 191 JVM tests pass, 0 failures (6 new in [EnginePageTest](../app/src/test/java/me/ditom/downwind/EnginePageTest.kt): snapshot, update states, actions and their safeguards, recovery, profile detail, license identifiers; one superseded string assertion was removed from [StageFiveTest](../app/src/test/java/me/ditom/downwind/StageFiveTest.kt)). `:app:assembleInternal :app:lintInternal` build clean; lint reports the same 15 results as before, none new. The `internal` build (SHA-256 `9D37264A…1D166`, 19,107,583 B, arm64-v8a) is installed over the owner's with `adb install -r` (data kept).

*Seen on the Infinix X6837 (API 33).* The installed engine is an update (yt-dlp 2026.12.06 over the bundled 2026.11.23) and no check has ever been recorded, so the real page showed "Not checked yet", the rail and an enabled Use earlier engine (not tapped). Every entry point opened Download Engine and went back correctly: Extras tree (Back to Home), Settings directory (Back to the directory, then Home), Status Center engine row (Back to Home). About, Privacy Policy and Licenses had identical text in Simple, Advanced and Full (the visible text of each page was compared); Back from them and from Source code; the Source code row started the browser on the same repository link and Back returned to About (a page load by Chrome is the only network use). A license text (FFmpeg) opened and closed in the viewer. Appearances: Dark, Light and OLED; font scale 1.5 (pills wrap instead of breaking, found by the walk-through and fixed); landscape at 640 dp. Engine states that need a live check (Checking, No newer version found, Update available, Update found earlier, Check failed, bundled engine in use, engine not yet read) were rendered from simulated inputs with a **temporary harness that is not in the repository**, so the real check path was not exercised.

*Restored.* Profile Simple, theme Dark, motion, density and accent as found; font scale 0.85, rotation 0, density 411. The owner's earlier APK (SHA-256 `4A24FDEF…9F6B1`) was kept only in the local scratchpad. The temporary harness file on the device was removed.

*Not verified.* TalkBack ([VG-01](BACKLOG.md#vg--verification-gaps)); Install and Use earlier engine, and the Checking, Check failed and Update available states on a real run. After approval, the installed build showed a real "No newer version found" result with its time (no install or rollback); see [VG-28](BACKLOG.md#vg--verification-gaps). The source and the installed APK contain no simulation harness; the Review issues dialog's "Open Download Engine" action (VG-26). Licensing, release and engine verification items are unchanged and still open.

**Open work.** The [BACKLOG](BACKLOG.md#totals) (81 entries; VG-28 added). Owner decisions that remain: DEC-01 to DEC-07, DEC-09, DEC-13 and DEC-14.

## Historical Settings redesign checkpoint

**Milestone** — Settings redesign with five refinements, December 12, 2026, owner-approved after the Status Center and Extras refinement (`d7311d8`, pushed; its checkpoint is in the [status history](STATUS_HISTORY.md#historical-status-center-and-extras-refinement-checkpoint)). **Implemented and verified as listed below; committed (`7e93b0b`).** Scope was Settings only: no engine, dependency, permission, pin, font or build-input change, and no download or engine request was made.

**The app today** — as before, with Settings rebuilt. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

*Second round (five refinements, implemented).* (1) Theme tiles about 13% shorter (52 dp schematic, 6 dp padding). (2) Accent ribbons about 12% more compact; the tile widens with the font scale so "Monochrome" is not cut. (3) Typography is two compact selector rows ("Aa" in the real typeface, name, one line, selection mark), no sample sentences. (4) The top app bar of a category page shows the category name; Reset sits at its right on Appearance and Experience only; the duplicate heading is gone; Back is unchanged. (5) Descriptions follow the profile (Simple shorter and plain, Advanced and Full more informative, privacy and limitation text kept in all), and the rule is recorded as permanent in [DESIGN_SYSTEM](DESIGN_SYSTEM.md#settings-redesign). Checks: 185 JVM tests pass (one new, for the profile fallback); `:app:assembleInternal :app:lintInternal` clean with the same 15 lint results. The `internal` build (SHA-256 `4A24FDEF…9F6B1`) was installed over the owner's with `adb install -r` (data kept); it was then walked through on the Infinix once the owner unlocked it. Seen: the three category pages with the category name in the top bar and Reset at its right on Appearance and Experience only (none on Engine & Updates); the compact theme tiles and ribbons at font scales 0.85, 1.0 and 1.5 ("Monochrome" whole at all three; at 1.5 the ribbons wrap to three per row); the typography rows, including selecting System (headings switch to the system font) and back to Downwind; the profile wording in Simple, Advanced and Full on the directory, Appearance and Experience, and on Engine & Updates under Simple only (its Advanced and Full note was not seen on the device); Back from a directory page and the Reset dialog (opened and cancelled). Also closed from the round-one list: dynamic colours on (the override note, dimmed ribbons, wallpaper accent in the tiles and switches) and off again; the hue strip moving with the keyboard (Tab to the strip, then Left and Right changed the hex); Reduced and Off motion across the new pages (directory, Appearance, Engine & Updates). The Flow Switch slide timing was not measured. Applying a valid custom accent (#DB2424 by the hue strip, Use colour) recolored the live preview, the theme tiles and the selection marks at once; Aero Blue was then selected again (the stored Custom value stays as #DB2424, an unused preference). No download or engine check was started. The round-one verification below still describes the earlier build.

*Done (round one).* Design in [DESIGN_SYSTEM](DESIGN_SYSTEM.md#settings-redesign), mechanism in [ARCHITECTURE](ARCHITECTURE.md#application-layer-and-platform-boundary).
- **Directory and pages.** Settings in Extras opens a directory of three rows (icon, title, description, current choices, chevron); Appearance, Experience and Engine & Updates are pages of their own. A page opened from Extras or the Status Center engine row is entered directly and Back leaves Settings; a page opened from the directory returns to it. Adding a category is one enum entry and one page ([SettingsNavigation.kt](../app/src/engine/kotlin/me/ditom/downwind/presentation/SettingsNavigation.kt)).
- **Appearance.** A collapsible live preview (workspace-style header, inset frame, inert and one description for screen readers); theme tiles with schematic screens; ribbon accent tiles (names kept); specimen rows for the two typefaces; density with three distinct rhythms (page margin 12/16/20 dp, group gap 12/20/28 dp, extra row gap 0/4/8 dp); the Flow Switch for dynamic colours and gradients. **IMP-01 is closed:** the Custom dialog has a full-spectrum hue strip (a real slider) beside the exact hex field, with the validation and the "adjusted for readability" note kept. Dynamic colours say plainly that they override the stored accent, which is kept.
- **Experience.** Three profile cards (Simple marked Recommended), then Motion & feedback, Home & media and Format presentation. Quality names are offered for Advanced and Full; Simple states that it always uses friendly names and keeps the stored choice.
- **Profiles.** Simple shows dynamic colours and gradients under a collapsed "More options"; Advanced and Full show them directly and add the colour value to the accent line. Changing profiles erases nothing.
- **Reset.** A quiet Reset at the right of the Appearance and Experience headings, each with a confirmation dialog (red heading and warning icon, red confirming button). Reset appearance removes the seven appearance keys; Reset experience restores Simple, friendly names, system motion and haptics, tips and thumbnails on. Neither touches the other, onboarding, downloads, history, the engine or any other key.
- **Engine & Updates.** The same controls and rules as before on a page of their own; Check, Install and Use earlier engine were not triggered.
- **Flow Switch.** Rounded-rectangle track, square thumb, a dash when off and a check when on, a 120 ms slide that follows the motion setting, the row is the switch (touch, keyboard, screen reader, 48 dp) with the existing haptic cue. Used in Settings only.

*Checks that ran.* 184 JVM unit tests pass, 0 failures (9 new in [SettingsRedesignTest](../app/src/test/java/me/ditom/downwind/SettingsRedesignTest.kt): both resets against an in-memory preference file holding non-default values in every key, profile changes keeping everything, density rhythms, Back from a directory page against a direct entry, the hue ramp). `:app:assembleInternal :app:lintInternal` build clean; lint reports the same 15 results as before, none new (three unused strings the change would have left were removed). Infinix X6837 (API 33), `internal` build installed over the owner's with `adb install -r` (data kept): directory and all three pages; direct entry from Extras and from the Status Center with Back to Home; directory entry with Back to the directory; every theme tile (Light, OLED, Dark, System), accents (Emerald, Aero Blue), Spacious, Balanced, Compact, the typeface rows (displayed; selecting System was not tried on the device), More options under Simple, Advanced showing the switches directly and the colour value; the Custom dialog (hue strip drag changing the hex, an invalid entry disabling Use colour, Cancel); the preview collapsed and expanded; Reset experience after changing profile, motion, haptics and quality names, and Reset appearance, each confirmed; Extras theme selector to Appearance; switch nodes read as checkable and clickable at 50 dp; font scale 1.5 and landscape (four theme tiles in a row, content held at 640 dp). Screenshots of these are in the session scratchpad, not in the repository.

*Restored (round two).* Profile Simple, motion Follow system, dynamic colours off, typeface Downwind, font scale 0.85, rotation 0, stay-awake off; the theme (OLED black), accent (Aero Blue) and density (Compact) were as found at the start of the walk-through. *Restored (round one).* Theme Dark, accent Aero Blue, Compact, Simple, motion Follow system, haptics, tips and thumbnails on, gradients on, dynamic colours off; font scale 0.85, rotation, density 411 and night mode as found. The owner's earlier APK (SHA-256 `292F5AA7…EC4C6`) was kept only in the local scratchpad; the tested `internal` build (SHA-256 `5913ADD7…68298`, 19,040,655 B, arm64-v8a) is installed for the owner's review.

*Not verified.* TalkBack was not run ([VG-01](BACKLOG.md#vg--verification-gaps)); the Flow Switch slide timing was not measured and the Reset dialogs were opened but not confirmed again in round two ([VG-27](BACKLOG.md#vg--verification-gaps)). Reset experience and Reset appearance were confirmed on the device with the owner's own values, which already equalled most defaults; the isolation with non-default values is proven by the unit tests. The `release` (unsigned) variant was not built separately; no keep rule changed.

**Open work.** The [BACKLOG](BACKLOG.md#totals) (80 entries; IMP-01 closed, VG-27 added). Owner decisions that remain: DEC-01 to DEC-07, DEC-09, DEC-13 and DEC-14.

**Next step** — (as recorded then) the owner reviews the Settings redesign on the device. Future development is owner-led and incremental. The provisional milestones (E31.1 to E31.5, build preparation, the Android 17 assessment) and the target assignments in the BACKLOG are not an approved execution sequence; each piece of work starts only when the owner asks for it.

## Historical Status Center and Extras refinement checkpoint

**Milestone** — Status Center and Extras panel refinement, December 12, 2026, owner-approved after E31.0. **Implemented and verified as listed below; committed and pushed.** The previous checkpoint, E31.0 knowledge management (`4b61be8`, pushed), is in the [status history](STATUS_HISTORY.md#historical-phase-12e310-checkpoint). Scope was limited to the Status Center popup, the shared status state and the Extras panel. No engine, dependency, permission, pin or build-input change.

**The app today** — as before (public single YouTube videos, queue, History, engine updates, three profiles, four themes), plus the refinements below. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

*Done.* Design in [DESIGN_SYSTEM](DESIGN_SYSTEM.md#status-center-refinement), mechanism in [ARCHITECTURE](ARCHITECTURE.md).
- **Status Center.** Centred title; three compact rows (Network, Download Engine, Downwind MD), each wholly clickable (connectivity settings, Settings Engine & Updates, About) with a ripple only, a monochrome icon on the left and the status icon on the right; Wi-Fi, Mobile data, Ethernet, VPN, offline and unknown are told apart; Simple shows names and icons, Advanced and Full add the short word. The old action buttons and the verbose lines are gone; **Refresh** stays and **Review issues** appears only for an actionable warning or problem and opens a centred dialog with each issue, an explanation and an action. The app row is always "Not checked" and never an issue.
- **Reactive status.** One `StatusReport` feeds the Home indicator and the popup. The default network is observed with a lifecycle-bound callback (registered while the activity is started, no polling, no request); the connectivity snapshot and the engine's local files are re-read on resume and on Refresh. A stale indicator after leaving the app is fixed.
- **Extras.** A Theme selector (System, Dark, Light, with icons) below the profile selector, synchronized with Appearance in both directions; "OLED active" is shown without selecting Dark. Settings and About are bold, full-opacity, button-like parents with icons; child rows are plainer. Child rows stay at the 48 dp target floor (owner decision: the 48 dp pitch is permanent for this design; DEC-15 closed).

*Checks that ran.* 175 JVM unit tests pass, 0 failures (11 new in [StatusReportTest](../app/src/test/java/me/ditom/downwind/StatusReportTest.kt): network classification including VPN, row and issue rules for every state, the app row, the overall level, profile detail). `:app:assembleInternal :app:lintInternal` build clean (no new warning categories; 15 results, none new). Infinix X6837 (API 33), `internal` build installed over the owner's with `adb install -r`: the popup in Simple, Advanced and Full; Wi-Fi turned off and on with the popup and the Review issues dialog open (rows, Home icon and Review issues followed it without a tap and the dialog closed itself when the connection returned); Wi-Fi off while the app was in the background (indicator correct on return); Back and an outside tap close the popup; the Network, Engine and App rows opened Android network settings, Settings (Engine & Updates) and About; theme changes from Extras applied at once, showed in Appearance, and OLED chosen in Appearance showed "OLED active" with nothing selected; Extras in portrait and landscape; Light, Dark and OLED screenshots. No data cleared, no download, no engine check or update, no network request of the app's own.

*Restored after the test run, then upgraded.* The owner's installed APK (SHA-256 `67da8359…dc20e`) was reinstalled and matched; theme (Dark) and profile (Simple) were set back; Wi-Fi is on; rotation, night mode and animation scale are as found.

*Not verified.* Mobile data, Ethernet, VPN, Limited internet, Checking, Engine update available and Engine changing rows on a device ([VG-26](BACKLOG.md#vg--verification-gaps); the Infinix has no working mobile data). TalkBack was not run ([VG-01](BACKLOG.md#vg--verification-gaps)). Focus return to the Home status button was implemented, not observed with a keyboard. The `release` (unsigned) variant was not built separately; `internal` shares its R8 settings, and no keep rule changed.

**Open work.** The [BACKLOG](BACKLOG.md#totals) (79 entries after VG-26 and DEC-15, which is closed). Owner decisions that remain: DEC-01 to DEC-07, DEC-09, DEC-13 and DEC-14.

**Device state** — the tested `internal` build is installed on the Infinix over the owner's installation (`adb install -r`, data kept). The owner's earlier APK (SHA-256 `67da8359…dc20e`) was kept only in the local scratchpad. Theme (Dark), profile (Simple) and settings are as the owner had them.

**Next step** — The owner reviews this change. Future development is owner-led and incremental. The provisional milestones (E31.1 to E31.5, build preparation, the Android 17 assessment) and the target assignments in the BACKLOG are not an approved execution sequence; each piece of work starts only when the owner asks for it.

## Historical Phase 1.2E.31.0 checkpoint

**Milestone** — Phase 1.2E.31.0, development infrastructure and knowledge management, finalized December 12, 2026. **Infrastructure and documentation only. Committed locally; not pushed.** The previous checkpoint, the closure of E30 as the UI/UX foundation (`82d439f`), is in the [status history](STATUS_HISTORY.md#historical-phase-12e30c-stage-5c-checkpoint). The application, its engine, build-input versions, permissions and dependencies did not change.

**The app today** — unchanged: public single YouTube videos, typed, pasted or shared in, with the video's picture and channel shown before you choose; video or audio formats up to 2160p; a sequential queue with pause, resume and recovery; a History grouped by day; engine updates with rollback; Simple, Advanced and Full experience profiles; System, Light, Dark and OLED themes with accent and appearance settings; About, Privacy Policy and Licenses pages. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

*Done in E31.0.*
- **Rules.** [AGENTS.md](../AGENTS.md#source-of-truth) and [CLAUDE.md](../CLAUDE.md) state that the repository is the single source of truth, how decisions, evidence and deferred work are recorded, which status words to use, what needs approval, and how the backup command may be used.
- **Register.** [BACKLOG](BACKLOG.md) holds 77 entries: 6 closed with evidence (VG-08, VG-12, DEC-08, DEC-10, DEC-11, DEC-12), 44 open or partly addressed, 10 proposed and 17 deferred ([totals](BACKLOG.md#totals)). VG-19 and VG-21 were narrowed, RB-07 moved to an early technical assessment before E31.1, DEC-14 assigned to Build prep, and VG-25 added (restore from the Drive copy).
- **Build inputs.** [BUILD_INPUTS](BUILD_INPUTS.md) and [tools/build-inputs](../tools/build-inputs/manifest.json) record 21 entries (SHA-256, size, source, tier, recoverability). The tool verifies, scans, sanitizes evidence, checks and restores with [safeguards](BUILD_INPUTS.md#restore-safeguards) added after the first restore looped until a scratch disk filled (no `.native-work/` file was touched).
- **Backup policy (owner decision).** Approved, non-sensitive artifacts are backed up as plain, versioned ZIPs; Drive access is owner-only; encryption is optional. **One command**, `python tools/build-inputs/build_inputs.py backup`, writes only new or changed approved archives into the three category folders of `Downwind-cloud-backup/` (Tier A, B and C), records checksums, skips content that is unchanged (including the existing encrypted v1) and never overwrites or deletes. Restricted material is excluded by the manifest and by a second guard. [How, restore steps and sync risks](BUILD_INPUTS.md#backup-to-google-drive).
- **Existing archives, untouched.** The three v1 archives (Tier A release inputs 34.0 MB, Tier B the XT-VM V8 build #10 only 37.7 MB, Tier C restore-point APKs and sanitized evidence 33.8 MB) exist as plain `.tar.gz` in the private folder and as GnuPG-encrypted files in the cloud folder. Encryption stays available as an [optional helper](BUILD_INPUTS.md#optional-encryption).

*Checks that ran.* 59 unit tests pass (restore loop, disk space, interruption, unsafe paths, links, existing files, the ZIP workflow and hostile ZIPs). `verify --scope all`: 20 of 20 entries match (Tier C sanitized entry with `--staging`). A `backup --dry-run` against the real folders reported all three archives unchanged since v1. A real `backup` into a scratch folder wrote three ZIPs (34.0, 38.0 and 33.8 MB); a rerun wrote nothing; `check` passed; restoring them gave 205 files with 202 equal to the live originals (three are sanitized copies by design); a plain `Expand-Archive` matched the list. The three encrypted files in the real cloud folder match their checksum files and the private copies. `git diff --check` clean. No Gradle build, device or network request was run, and `.native-work/` was only read.

*Reported by the owner, not verified here.* Google Drive for desktop is configured, the synchronization finished, and the three archives passed encryption, decryption and SHA-256 verification locally. **No restore from the cloud copy was checked independently** ([VG-25](BACKLOG.md#vg--verification-gaps)). The fresh-clone build and byte-identical rebuilds were **not** run ([RB-08, RB-09](BACKLOG.md#rb--release-blockers)). The helper's interactive Encrypt and Decrypt modes were not run by the assistant. No clean-up of `.native-work/` has happened or is authorized ([DEC-09](BACKLOG.md#dec--pending-owner-decisions)).

**Open work.** Everything open is in the [BACKLOG](BACKLOG.md#totals): 6 P0 and 11 P1 items. The ones to look at first are [listed there](BACKLOG.md#important-items-that-deserve-earlier-attention). Owner decisions that remain are DEC-01 to DEC-07, DEC-09, DEC-13 and DEC-14.

**Device state** — not touched in this checkpoint. As recorded in the [E30 closure](STATUS_HISTORY.md#historical-phase-12e30c-stage-5c-checkpoint).

**Next step** — The owner reviews and pushes the local E31.0 commit. Then, each separately approved: the early Android 17 technical assessment (RB-07), build preparation (a fresh-clone build, a restore from Drive, reproducibility, [roadmap](ROADMAP.md)) and the E31.1 to E31.5 UI/UX milestones ([provisional scope](BACKLOG.md#milestone-key)). Nothing beyond E31.0 is started.

## Historical Phase 1.2E.30C Stage 5C checkpoint

**Milestone** — Phase 1.2E.30C, public branding, AeroFlow Fusion identity and interface refinement, **milestone closure (Stage 5C)**, December 12, 2026. Approved by the owner and committed as `82d439f`. **E30 is closed as the completed UI/UX foundation: a stable structure and a first coherent visual language. It is not a final visual design and not a release-ready application.** Future UI/UX work is incremental and owner-led, together with feature expansion; each step needs its own approval. The commits of E30 are `1371342`, `c245ae5`, `7b45504` (Stages 1 to 3), `40e9d27` (4), `52a1152` (5A), `1acd17c` (5B) and `82d439f` (the closure). Earlier checkpoints: [Stage 5B](#historical-phase-12e30c-stage-5b-checkpoint), [Stage 5A](#historical-phase-12e30c-stage-5a-checkpoint) and the stages before them.

**The app today** — public single YouTube videos, typed, pasted or shared in, with the video's picture and channel shown before you choose; video or audio formats up to 2160p; a sequential queue with pause, resume and recovery and rows with thumbnails and real progress; a History grouped by day with file-state chips; engine updates with rollback; Simple, Advanced and Full experience profiles; System, Light, Dark and OLED themes with accent, gradient, typography, density, motion and haptic settings; About, Privacy Policy and Licenses pages. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

*Completed in E30* ([design system](DESIGN_SYSTEM.md#visual-identity-aeroflow-fusion-phase-12e30c)). Public name and branding (adaptive and themed launcher icon, Extras logo, wordmark); the AeroFlow theme layer (Light, Dark, OLED, seven accents, dynamic colour for accent only, gradients, Manrope or system type, three densities, motion and haptics, translucent static surfaces); the AeroFlow dock and rail; Extras with branch trees and a focus trap; one-page Settings with a live preview and Reset appearance; Welcome with a recommended profile; Home with the Status Center, media header, format selection, Review sheet and quiet tips; the Downloads Queue and History redesign with thumbnails; provisional About, Privacy Policy and Licenses pages; resources for the user-visible strings. No download, queue, journal, History-format, recovery, engine, storage or notification behaviour changed, and no dependency or permission was added.

*Final checks on the committed tree* (Stage 5C, nothing changed in code since Stage 5B). JVM 164 tests, 0 failures. `assembleDebug`, `assembleRelease` and `assembleInternal` pass; lint 15 warnings and 0 errors on each variant (the E30A baseline reported 21). `check_release_apk.py` and the 16 KB check (`zipalign -P 16`, 67 ELF files) pass for `release` and `internal`. Permissions unchanged: six `uses-permission` plus the app's signature permission. A review of the E30 diff against E30A found no change to the manifest, backup rules, Gradle dependencies or R8 keep rules, and no tracked screenshot, APK, log or device record (the only tracked images are the intentional original logos in `branding/source` and the generated launcher and Extras resources). Device checks of this stage: the keyboard hides the dock in portrait and the landscape Home keeps the rail, on the Infinix.

*APK sizes* (bytes, `arm64-v8a`, E30A → final): `release` 18,512,185 → 18,990,655 (+478,470, +2.6 %); `internal` 18,520,445 → 18,998,619 (+478,174); `debug` 62,790,536 → 63,100,908 (+310,372). Installed `internal` code directory on the Infinix (`du -sk`): 37,035 → 37,503 KiB (+468), libraries unchanged at 18,923; `du` could not read the `oat` folder in earlier runs and this run's errors were not shown, so the change is approximate.

*Performance evidence* (Infinix X6837, one device, no Macrobenchmark; method and caveats in the [testing guide](TESTING.md)). E30A baseline: cold start median 250 ms (244 to 286), warm 60.5 ms, idle PSS 133.9 MB, one navigation sequence 742 frames, 0.54 % janky. Stage 2 measured about 90 ms slower on a cold start from a fresh install (about 460 against 370 ms), then 267 to 343 ms after more launches; cold start on this phone moves by more than 100 ms with the optimisation state, so no claim is made either way beyond that. Memory: a four-run alternating A/B of Stage 3 against Stage 4, each compiled with `-m speed`, gave idle PSS 129 to 130 MB for both, under 1 MB apart. First-open jank was ART warm-up: Extras fell from about 5 % to under 1 % janky after compilation; Downloads 4.3 to 5.3 %, one frame over 16.7 ms. A scroll of a populated History (924 frames) was 0.22 % janky, p99 16 ms. Motion Follow system, Reduced and Off drew 37, 20 to 22 and 17 frames for the Home to Downloads change. Large animated panels must not be clipped (Extras cost 7 to 9 ms a frame when clipped).

*Known limitations.*
- **The owner's History entry (unresolved).** During Stage 5A the owner's own History entry (a 1080p60 download completed earlier that day) was the top row at about 11:30; a dump at 12:09 showed only the one row from my 240p test, before I removed anything. The removals I made at cleanup were four rows of my own, each confirmed on a dialog. The code removes an entry only on the user's Remove and beyond 500 entries, and skips (does not delete) a damaged file. I could not reproduce the loss: the entry survived ten force-stops and in-place installs of the Stage 3, 4, 5A and 5B builds. No cause is established, and it is not known whether the entry was removed on the device by hand. The exported file was never touched. The check that History survives a new instance, removes only on request and skips a damaged file is in `StageFiveBTest`.
- **Occasional slow thumbnail recovery.** Failed thumbnails retry after 30 s, 2 min and 10 min per picture, and a store-wide pause follows five failures in a row (it ends after 5 minutes or on return to the foreground). On the device a second run recovered within 2 s after the 30 s wait, but in one run a placeholder stayed for about five minutes while the phone was online until the app was left and re-entered. The cause was not established; the retry counts are proven only by JVM tests, not on the device.
- **Visual design.** All colours, spacing, radii, durations and component looks are provisional. Known open items: the Custom accent slider is a plain slider; the three-column landscape Extras and wide windows (about 617 dp and up use the rail, content width is not capped) do not use space well.
- **Privacy and Licenses pages are provisional**; the logo licence is unconfirmed and the notice review for AndroidX and Compose is open ([blockers](RELEASE_ENGINE.md#open-blockers)).
- **Unverified.** TalkBack (deferred by the owner), the Realme C25s (deferred), the real accessibility bounds of the dock (`uiautomator` clips nodes 108 px short of the screen edge, so it cannot measure them), device retry counts for thumbnails, haptics, Reduced and Off motion on screens other than Home, Downloads and Extras, and the Welcome screen on any device but the Infinix. No baseline profile was added.

*Device state.* Infinix X6837 with the final `internal` build (identical bytes to the tree's `internal` APK). Profile Simple, theme OLED black, tips off, other appearance settings default; font scale 0.85, auto-rotation on and upright, density 411, airplane mode off, throttle off. The app's data was cleared once in Stage 5B with the owner's permission. History is empty; `Download/Downwind` holds the owner's file and the test exports of Stages 5A and 5B, none deleted. Local records are in `.native-work/phase-1.2E.30C/` (gitignored).

**Standing limitations** — [downloads](DOWNLOAD_CAPABILITIES.md), [engine updates](ENGINE_UPDATES.md#limitations), [JavaScript sandbox](JAVASCRIPT_SANDBOX.md), [release items](RELEASE_ENGINE.md#open-blockers).

**Open release blockers** — signing key; license and notice review; no ARM64 run on Android 10; no 16 KB or Android 14+ device; provisional visual design (E30 is a foundation); build inputs only on the owner's machine. [Full list](RELEASE_ENGINE.md#open-blockers) · [Open owner decisions](RELEASE_ENGINE.md#open-decisions-for-the-owner)

**Next step** — None is started. Owner-led UI/UX refinement and feature expansion proceed incrementally, each step approved separately ([roadmap](ROADMAP.md)). The owner's intended order for release work is reproducible fresh-clone builds, then first release readiness (1.5). Other media platforms follow the initial YouTube release.

## Historical Phase 1.2E.30C Stage 5B checkpoint

**Milestone** — Phase 1.2E.30C, public branding, AeroFlow Fusion identity and interface refinement, **Stage 5B: essential corrections and remaining targeted verification**, December 12, 2026. Technically approved by the owner and committed locally as `1acd17c`; pushed with the milestone closure ([closure checkpoint](STATUS.md)). The owner decided that E30 ends as a stable UI/UX foundation; broader visual refinement, new components and new functionality come in later milestones. No ProfileInstaller or baseline profile was added.

**The app today** — public single YouTube videos, typed, pasted or shared in, with the video's picture and channel shown before you choose; video or audio formats up to 2160p; a sequential queue with pause, resume and recovery and rows with thumbnails and real progress; a History grouped by day with file-state chips; engine updates with rollback; Simple, Advanced and Full experience profiles; System, Light, Dark and OLED themes with accent, gradient, typography, density, motion and haptic settings; About, Privacy Policy and Licenses pages. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

*Fixes* ([details](DESIGN_SYSTEM.md#stage-5b-corrections-no-visual-redesign)).
1. **Selection agrees with the picker.** Switching to Audio only used to leave the video choice selected (summary, review and download all video). The selection now moves with the switch (the last choice of that kind, else its default). On the device: Audio only showed "M4A audio, About 309 kB" in the summary and the Review sheet, the Queue and History say M4A, and the file is the 309,111 B M4A; Video, 240p, Audio only, Video returned to 240p.
2. **Extras in landscape.** A wide, short window shows three columns and nothing is cut off or needs scrolling (screenshot on the Infinix). Larger fonts keep one scrolling column; scrolling reached Source code at font scale 1.3.
3. **Dock bounds.** No defect found: `uiautomator` clips every node of every window 108 px short of the edge (the landscape Extras scrim stops 108 px before the right edge; a Settings card that visibly continues also ends at that line). The dock is 142 px (55 dp) tall in a screenshot and the touch area works over that height. I still put the 56 dp height ahead of the touch and semantics modifiers, so both cover the whole cell. TalkBack was not run.
4. **Row actions** now say title, quality (and completion time in History), for example "Open: Me at the zoo, Low 240p · MP4, completed Dec 12, 1:15 PM"; three entries of one video gave three different texts on the device, in the Queue as well.
5. **Keyboard order.** The top bar now comes before the content in the tree. Home: Status, link field, Paste, dock; Settings and the information pages begin at Back; Downloads: Queue, History, then each row's Open, Share, More; Welcome stays inside its cards and Continue.
6. **Appearance preview.** The dump shows it as one node ("Preview of the current appearance"), so the earlier "duplicate navigation labels" were not confirmed; its decorative button and tabs were still keyboard-focusable in principle, so they are now excluded (Tab passes from Spacious to Reset appearance).
7. **The owner's History entry (Stage 5A).** *Evidence:* it was the top row about 11:30; a History dump at 12:09 showed one row (my 240p download) and nothing below it, before any removal I made in Stage 5A; the removals I made at cleanup were four entries, each confirmed on a dialog. The code removes an entry only on the user's Remove (and beyond 500 entries); a damaged file is skipped, not deleted. *Reproduction attempts:* an entry survived ten force-stop cycles and `adb install -r -d` of the Stage 3, 4, 5A and 5B builds in turn; a JVM test keeps this contract. **No defect was reproduced and no root cause is established.** It remains unknown whether the entry was removed by the owner or by something not seen. Between 11:30 and 12:09 my actions were installs, force-stops, compile commands and downloads.

*Verification on the Infinix* (data cleared with the owner's authorization, no download running).
- **Welcome (first launch after clearing):** the heading, the explanation, three cards with their three-line comparisons, Simple preselected and marked Recommended, tapping Advanced selects it, Continue commits it (Home opens, Extras shows Advanced), Tab stays within the cards and Continue.
- **Offline thumbnails:** cache cleared from Settings (cache 414 kB to 0 B, user data kept), force-stop, airplane mode: the History row shows the placeholder, no spinner, 0 frames in 10 s idle; repeated tab changes made no visible retry. Second run, online again after the first failure: the row loaded within 2 s of the first re-entry after the 30 s wait. In the first run several quick attempts while the network was not yet validated kept the placeholder for about 5 minutes online, until the app was left and re-entered (the store-wide pause ends when the app returns to the foreground). Bounded retry counts themselves (30 s, 2 min, 10 min; pause after five failures) are proven by the JVM `ThumbnailsTest`, not counted on the device.
- **Retry and live rows:** a Cancelled row's Retry started it again (it showed Waiting behind the running job); Advanced and Full rows were seen live (Waiting, Interrupted with kept data, codec line, stream IDs); Resume and Start queue completed the jobs.
- **Appearance:** representative combinations were covered in Stage 5A (Dark, Light, OLED, accents, dynamic colours, density, typography); not repeated.

*Checks on the final tree.* JVM 164 tests, 0 failures (158 + 6 in `StageFiveBTest`: selection per kind, row-text strings, History persistence). `assembleDebug`, `assembleRelease`, `assembleInternal` pass; lint 15 warnings on each variant, 0 errors. `check_release_apk.py` and the 16 KB check pass for `release` and `internal` (67 ELF files). Permissions unchanged (six `uses-permission` plus the app's signature permission). Sizes (bytes): `release` 18,986,675 to 18,990,655 (+3,980); `internal` 18,995,123 to 18,998,619 (+3,496); `debug` 63,100,908 (unchanged). The installed `internal` APK is byte-identical to the final build.

*Not verified.* TalkBack (deferred by the owner). The Realme C25s (deferred). A real bound check of dock semantics (only the visual size and taps). The retry count of thumbnails on the device. Haptics. Reduced and Off motion on screens other than Home, Downloads and Extras.

*Settings changed and restored.* Rotation: auto-rotate was on (`accelerometer_rotation` 1); I set it to 0 with `user_rotation` 1 for landscape and back to 0 and 1, and the screen is upright (`mCurrentRotation` 0). Font scale 0.85, airplane mode off, throttle −1, density 411 and night mode as before. **Cleared with permission:** Downwind's data. After the Welcome test I set profile Simple, theme OLED black and tips off, as last recorded; **everything else in the preferences is back at defaults** (accent, gradients, typography, density, motion, haptics, thumbnails, dynamic colours), which is what they were except where the owner may have changed them. The notification permission prompt was declined once and its flags cleared again (not granted, not asked). The app still has an AOT-compiled code state from Stage 5A.

*Device state.* `internal` Stage 5B build installed. History is empty; the exports of this stage stay in `Download/Downwind` next to the owner's file: `...-240p-aac-lc.mp4`, `...-360p-aac-lc.mp4`, `...-360p-aac-lc (1).mp4`, `...-aac-lc.m4a` (none deleted, as asked).

*Local records.* `.native-work/phase-1.2E.30C/stage5b/`: `device-state-before.txt`, `device-state-after.txt`, `final-build.txt`, `apk/`, `shots/` (30 screenshots and contact sheets; gitignored; none shows the owner's entry).

*Known gaps.* Deferred to later milestones: the Custom accent slider's look, the three-column panel's use of wide space, content width on wide windows, and everything in the owner-led visual refinement. The Privacy and Licenses pages are provisional; the logo licence stays open until the owner confirms it; the notice review for AndroidX and Compose is open ([release blockers](RELEASE_ENGINE.md#open-blockers)). All limitations of 1.2E.30A stand except the Extras focus trap (Stage 2).

## Historical Phase 1.2E.30C Stage 5A checkpoint

**Milestone** — Phase 1.2E.30C, **Stage 5A: functional verification, accessibility, performance investigation and technical consistency**, December 12, 2026. Technically approved by the owner and committed locally as `52a1152` (not pushed). Stages 1 to 3 are pushed (`1371342`, `c245ae5`, `7b45504`). **Stage 4 is committed locally as `40e9d27` and not pushed** ([Stage 4 checkpoint](STATUS_HISTORY.md#historical-phase-12e30c-stage-4-checkpoint)). The baseline before the phase is `f3c4906` (1.2E.30A). No visual change was made in this stage; the owner-led visual refinement is a separate stage.

**The app today** — public single YouTube videos, typed, pasted or shared in, with the video's picture and channel shown before you choose; video or audio formats up to 2160p; a sequential queue with pause, resume and recovery and rows with thumbnails and real progress; a History grouped by day with file-state chips; engine updates with rollback; Simple, Advanced and Full experience profiles; System, Light, Dark and OLED themes with accent, gradient, typography, density, motion and haptic settings; About, Privacy Policy and Licenses pages. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

**Approved scope** — Phase 1.2E.30C in stages ([stages and decisions](DESIGN_SYSTEM.md#visual-identity-aeroflow-fusion-phase-12e30c)). Stages 1 to 4 and 5A are built. The next stage is owner-led visual refinement; nothing else starts without approval.

*What changed in code (small).* Strings only: the Home and Engine view-model messages, the notification progress labels and the stop reasons moved to resources with identical text (19 strings in `main`, 29 in `release`); `StageFiveTest` (2 tests) pins the moved text to the earlier literals. Left as literals on purpose (Context-free, JVM-tested, feed the notification's final text): `DownloadResult.describe`, `TransferFailure.message`, `notStartedMessage`, duration units, license descriptions ([why](DESIGN_SYSTEM.md#stage-5a-verification-and-consistency-no-visual-change)). Notification text and behaviour are unchanged.

*Performance evidence* (Infinix X6837, Android 13, 120 Hz, USB powered, font scale 0.85; method in [testing](TESTING.md)).
- **Idle memory, Stage 3 against Stage 4: no regression.** Both builds were compiled with `cmd package compile -m speed -f`, then run five times each in the order Stage 4, Stage 3, Stage 4, Stage 3 (force-stop, start, 20 s, `dumpsys meminfo`). Steady-state total PSS: Stage 4 130.3 MB then 129.4 to 129.5 MB; Stage 3 129.4 to 129.7 MB then 129.0 to 129.1 MB (one 124.6 outlier). The difference is under 1 MB. Graphics is a constant 80.7 MB, Java heap 2.8 MB, native about 16 MB. The first run after an install reads 3 to 4 MB higher, and a build Android has not yet optimised reads higher still. That, not Stage 4 code, explains the 135 and 139 MB readings; the 119.9 MB Stage 3 figure came from a different, unexplained state and should not be used as a baseline.
- **First-open jank is warm-up, not a layout fault.** Cold start, 8 s wait, one raw tap, five runs. Default install: Downloads 4.4 to 4.6 % janky (p99 42 to 61 ms), Extras 4.9 to 5.9 % (p99 97 to 105 ms). After AOT compile: Downloads 4.3 to 5.3 % (about five frames over the 8.3 ms budget, p99 29 to 46 ms, only one frame over 16.7 ms), Extras 0.83 to 0.86 % (p99 14 to 18 ms). Android reaches the compiled state itself in the background; a baseline profile would help sideloaded builds but needs the `androidx.profileinstaller` dependency, so it is a **recommendation awaiting your decision**, not implemented.
- **Populated list.** History with five rows and thumbnails, 12 swipes: 924 frames, 2 janky (0.22 %), p50 14 ms, p99 16 ms.
- **Motion modes** (frames after one raw tap, Home to Downloads): Off 17, Reduced 20 to 22, Follow system 37 (the dock marker spring, 847 ms); opening Extras 17, 17 to 22 and 21 frames. Off is instant, Reduced fades, Follow system animates. Earlier frame counts in the Stage 3 and Stage 4 records came from taps made through `uiautomator` and are inflated.

*Live checks* (owner-approved sample `jNQXAC9IVRw`, lowest qualities, throttle then restored to −1).
- **Queue:** Running row with real progress; Pause (kept-data bar, "Resume to continue"); Resume; Interrupted with "Queue stopped · 1 waiting" and **Start queue**; **Waiting** chip with "Downloading · 1 waiting"; **Move up and Move down** (order changed, Move up disabled on the first row; the menu for a running row offers Cancel only); Cancel and Remove confirmations (Keep and Cancel download, Keep and Remove); the Cancelled row with Retry; completion snackbar. Pause does not block the next job (a queued job ran while another was paused). Retry itself was not tapped.
- **Downloads, checked on the host with `ffprobe` and a full `ffmpeg` decode:** merged 144p MP4 (H.264 192×144 + AAC, 19.06 s, 505,966 B), audio-only M4A (AAC 44.1 kHz stereo, 309,111 B), audio-only OGG option (Ogg Opus 48 kHz stereo, `.opus`, 247,095 B; the list said about 252 kB), plus 240p and 360p merged files; all decode without errors.
- **Thumbnails:** Show thumbnails Off removes the box and rows reflow, On restores from the disk cache. **Offline failure and bounded retries were not run on a device**: every picture was already cached and a new video would need a live lookup, and the only ways to clear the cache either affect other apps or risk "Clear data". Covered by the JVM `ThumbnailsTest` only.
- **Appearance** (screenshots of Home, Downloads in both tabs, Extras, Settings, Privacy, Licenses and About): OLED with Aero Blue (default), Light + Emerald + gradients off + System typography + Compact, Dark + Monochrome + dynamic colours on + gradients on + Downwind typography + Spacious; Settings and the Custom accent dialog. Also font scales 1.3 and 2.0 (all eight screens reflow, actions stay reachable), landscape (rail), 720×1280 and a 617 dp wide window. Dynamic colours On greys the stored accent with the note "Used when dynamic colours are off", as designed.
- **Accessibility:** a scripted audit found no interactive element without a label. Keyboard Tab order was walked on Home, History and the Extras panel (focus stays inside Extras). **TalkBack was not run.** Findings are listed in the [design system](DESIGN_SYSTEM.md#stage-5a-verification-and-consistency-no-visual-change); none was changed.

*Checks on the final tree.* JVM 158 tests, 0 failures. `assembleDebug`, `assembleRelease`, `assembleInternal` pass; `lintDebug`, `lintRelease`, `lintInternal` 15 warnings each (unchanged), 0 errors. `check_release_apk.py` and the 16 KB check pass for `release` and `internal` (67 ELF files). Permissions unchanged (six `uses-permission` plus the app's signature permission). Sizes (bytes): `release` 18,967,883 to 18,986,675 (+18,792); `internal` 18,975,891 to 18,995,123 (+19,232); `debug` 63,100,908 (unchanged).

*Not verified.* The **Welcome** screen (no emulator can run this arm64-only APK on the x86 host, and the owner's profile is never cleared; JVM tests only). **TalkBack.** The **Realme C25s** (not connected). Offline thumbnail failure and retry on a device. Retry tap in the Queue. Queue rows with live jobs in Advanced and Full. Reduced and Off motion on screens other than Home, Downloads and Extras. A full accent-by-theme-by-screen matrix (three combined conditions plus the default were captured). Haptics.

*Mishaps and findings.*
- **The owner's History entry is missing and I cannot explain it.** It was the top row at about 11:30 local (before my later downloads). At cleanup I removed my four entries (Opus audio, M4A audio, 144p, 240p, each confirmed on its own dialog) and the History was then empty; the owner's entry, which should have remained, was not there, although its file is still in `Download/Downwind`. I did not see the entry between 11:30 and the cleanup and did not remove it knowingly. The owner may have removed it, or something I did may have; I can only say the file is intact and no History data was cleared. Please check whether you removed it.
- The notification prompt appeared twice during adds and I chose Don't allow both times. I then cleared the resulting user-set flags, so the permission is back to not granted and not asked.
- The Auto-rotate setting reads on now; my start-of-stage snapshot read off. I did not change it knowingly (I set rotation only for the landscape check and restored the recorded values), so I left it.
- A single space left in the Home link field by a test made a Clear link button show on an empty-looking field; I cleared it. Not an app fault.
- One run of screenshots tapped the Settings preview's mini dock instead of the real dock (same labels) and captured Settings repeatedly; those shots were replaced.
- The app was never force-stopped during a download; no app data was cleared or uninstalled.

*Device state.* `internal` Stage 5A build installed in place (same bytes as the final tree's `internal` APK size). Theme **OLED black** (found so mid-stage; I did not set it at the start, so I left it), profile **Simple (as found)**, accent Aero Blue, gradients on, Downwind typography, density Balanced, dynamic colours off, motion Follow system, thumbnails on; font scale 0.85, `wm` size and density as found (480 physical, 411 override), night mode on, animation scale 1, throttle −1, no `DownloadService`. The app stays AOT-compiled (`compile -m speed`; it cannot be reset from `adb shell`). `Download/Downwind` holds only the owner's file; my five exports were removed. History is empty (see above).

*Local records.* `.native-work/phase-1.2E.30C/stage5a/`: `device-state-before.txt`, `memory-ab.txt`, `first-open-jank.txt`, `motion-frames.txt`, `final-build.txt`, `apk/` (Stage 3, 4 and 5A `internal` APKs), `out/` (pulled samples), `shots/` (93 screenshots and contact sheets; gitignored, **some show the owner's own History entry, keep them local**).

*Known gaps for the next stage.* The visual findings listed in the [design system](DESIGN_SYSTEM.md#stage-5a-verification-and-consistency-no-visual-change); the unverified items above; the Privacy and Licenses pages are provisional and not legal documents; the logo licence stays open until the owner confirms it; the notice review for AndroidX and Compose is open ([release blockers](RELEASE_ENGINE.md#open-blockers)); the Extras panel is 98.5 % opaque. All limitations of 1.2E.30A stand except the Extras focus trap (Stage 2).

*Corrections recorded in Stage 5B.* The "22 dp" dock height and the claim that the Appearance preview exposed navigation labels came from tooling: `uiautomator` clips node bounds 108 px short of the screen edge, and the preview shows as one node. The disappearance of the owner's History entry was investigated and could not be reproduced ([Stage 5B](STATUS.md)).

## Historical Phase 1.2E.30C Stage 4 checkpoint

**Milestone** — Phase 1.2E.30C, public branding, AeroFlow Fusion identity and interface refinement, **Stage 4 of 5: Downloads, Queue, History and information pages**, December 12, 2026. Technically approved by the owner and committed locally as `40e9d27` (not pushed when Stage 5A began). Stages 1 to 3 are committed and pushed to `origin/main` (`1371342`, `c245ae5`, `7b45504`; [Stage 3 checkpoint](STATUS_HISTORY.md#historical-phase-12e30c-stage-3-checkpoint)); the baseline before the phase is `f3c4906` (1.2E.30A).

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

*Corrections recorded in Stage 5A.* The idle-PSS rise reported above has no code cause: an interleaved A/B of the Stage 3 and Stage 4 builds under equal conditions differs by under 1 MB ([Stage 5A](STATUS.md)). The Waiting, Move up and Move down states, which this checkpoint lists as not seen on a device, were seen in Stage 5A. The per-interaction frame counts above were taken with `uiautomator`-driven taps, which inflate counts; Stage 5A repeats them with raw input.

## Historical Phase 1.2E.30C Stage 3 checkpoint

**Milestone** — Phase 1.2E.30C, public branding, AeroFlow Fusion identity and interface refinement, **Stage 3 of 5: the core flow**, December 12, 2026. Approved by the owner as an implementation checkpoint (final visual approval pending), committed as `7b45504` and pushed to `origin/main` together with Stages 1 and 2. Stage 2 is `c245ae5` ([its checkpoint](STATUS_HISTORY.md#historical-phase-12e30c-stage-2-checkpoint)), Stage 1 `1371342`; the baseline before the phase is `f3c4906` (1.2E.30A).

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
- Density still changes only Settings, Extras and the dock; Home keeps fixed spacing until the Stage 5 pass. (Correction found in Stage 4: Home already used the spacing tokens, so density does reach it.)
- Queue and History rows, their thumbnails, Privacy, License and the About page are as Stage 2 left them (Stage 4). Notification text and Queue strings are still literals.
- Sizes are "About" for every offered format; "Exact" is reserved for a future single-stream save.
- All limitations of 1.2E.30A stand except the Extras focus trap (Stage 2).

*Device state.* The `internal` build of Stage 3 is installed in place on the Infinix. Theme Follow system, profile Full, motion Follow system, tips off, thumbnails on, haptics on, default accent, gradients, typography and density; font scale 0.85, rotation portrait (auto-rotate on), animation scale 1, stay-awake off, throttle off, notification permission not granted. History is empty; `Download/Downwind` holds the two new exports. The Realme still holds 1.2E.29.

*Local records.* Baseline method and numbers: `.native-work/phase-1.2E.30C/baseline/README.md`. Screenshots: `.native-work/phase-1.2E.30C/stage2/shots/` and `stage3/shots/` (gitignored).

## Historical Phase 1.2E.30C Stage 2 checkpoint

**Milestone** — Phase 1.2E.30C, public branding, AeroFlow Fusion identity and interface refinement, **Stage 2 of 5: components and infrastructure**, December 12, 2026. Approved by the owner after review (with the corrections listed below) and committed locally as `c245ae5` (not pushed). Stage 1 is committed locally as `1371342` ([its checkpoint](STATUS_HISTORY.md#historical-phase-12e30c-stage-1-checkpoint)); the baseline before the phase is `f3c4906` (1.2E.30A).

**The app today** — public single YouTube videos, typed, pasted or shared in; video or audio formats up to 2160p; a sequential queue with pause, resume and recovery; a History of completed downloads; engine updates with rollback; Simple, Advanced and Full experience profiles; System, Light, Dark and OLED themes with accent, gradient, typography, density, motion and haptic settings. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

**Approved scope** — Phase 1.2E.30C in five stages, one at a time with a review after each ([stages and decisions](DESIGN_SYSTEM.md#visual-identity-aeroflow-fusion-phase-12e30c)). Stages 1 and 2 are done. Stage 3 started after this review.

*What changed in Stage 2.* Details and provisional values: [design system](DESIGN_SYSTEM.md#implemented-in-stage-2).
- **Dock.** A custom AeroFlow dock and rail replace the stock bar: a neutral lifted marker with a thin accent edge that stretches toward the new destination and settles, an icon lift, a Downloads nudge when a job is added, a custom badge, labels hidden at font scale 1.5 or more. The dock hides while the keyboard is open. The active-download strip is restyled, hidden on the Queue tab and sits at the bottom of the content in landscape.
- **Extras.** A translucent panel (at most 360 dp wide, also in landscape) with the logo, wordmark, version, prototype status, a segmented profile control and two connected trees, Settings (Appearance, Experience, Engine & Updates) and About (Privacy, License, Source code), always open, no arrows. Keyboard focus stays inside the panel and returns to the dock's Extras item on close.
- **Settings.** One scrolling page. Appearance: theme, accent (six presets, Monochrome, Custom with a hex field and hue slider), dynamic colours (Android 12+, accent only, off by default), gradients, typography, density, a live preview and **Reset appearance** (scoped to those settings). Experience: profile, quality names, motion, **haptic feedback** (new, on by default, independent of motion) and tips. Choosing a category from Extras scrolls to it and moves accessibility focus to its heading.
- **Manrope** (headings, wordmark and labels; body text stays on the system font) is bundled as a Latin subset, 57,292 bytes. Source, hashes and licence terms: [release engine](RELEASE_ENGINE.md#manrope-font). The notice ships in the APK assets.
- **Thumbnails** infrastructure only, shown nowhere yet: a bounded generic store (memory by bytes, 10 MiB disk cache, de-duplicated requests, backoff and a store-wide pause on repeated failures, cancellation when switched off) and the YouTube address rule from the 11-character video ID. The **Show thumbnails** control arrives with the first screen that shows a thumbnail (Stage 3).
- No dependency, permission, engine, queue, storage or notification change. The logo licence requirement stays open ([release engine](RELEASE_ENGINE.md#open-blockers)).

*Evidence.*
- JVM: 135 tests pass (96 before, 39 new: motion levels and the strip rule, thumbnail policy, failure tracking, disk cache and store). `assembleDebug`, `assembleRelease`, `assembleInternal` and the three lint tasks (15 warnings each, same as Stage 1) pass. The release APK check and the 16 KB check pass for `release` and `internal`; the font and the licence text are in the APK, no `branding/` entry, permissions unchanged.
- Sizes, Stage 1 to Stage 2 (bytes): `release` 18,624,210 to 18,751,723 (+127,513); `internal` 18,632,470 to 18,759,431 (+126,961); `debug` 62,805,169 to 62,713,164 (−92,005, not investigated). Installed `internal` code directory on the Infinix 37,143 to 37,267 KiB (+124), libraries unchanged.
- **Performance.** Infinix X6837, Android 13, unlocked and USB powered, font scale 0.85, animations on, in-place installs of the owner's installation (signer digest matched, no `DownloadService` before any install or force-stop). Three Stage 2 runs and one A/B; they do not agree, and the reason is the phone's code-optimisation state, not the app:

| | E30A | Stage 1 | Stage 2, first run (10 min after install) | Stage 2, second run (20 min after another install) |
| --- | --- | --- | --- | --- |
| Cold start, median (range) of 10, ms | 250 (244 to 286) | 252 (247 to 291) | 269.5 (253 to 336) | 411 (385 to 449) |
| Warm start, median (range) of 10, ms | 60.5 (53 to 82) | 65.5 (58 to 203) | 72.5 (59 to 80) | 61 (55 to 82) |
| Idle PSS on Home, KB | 133,940 | 127,122 | 129,926 | 120,076 |
| Frames over one navigation pass | 742, 4 janky (0.54 %), p50/p90/p95/p99 8/10/10/17 ms | 739, 4 janky (0.54 %), 8/10/11/19 ms | 833, 7 janky (0.84 %), 9/13/14/23 ms | 820, 11 janky (1.34 %), 9/13/14/18 ms |
| PSS after that pass, KB | 188,139 | 182,527 | 174,059 | 164,085 |

  - **Equal-condition A/B.** E30A and Stage 2 were each installed in place, left 60 s, then measured (10 cold starts, 10 warm). Cold start, E30A median about 370 ms (340 to 414), Stage 2 about 460 ms (456 to 486): Stage 2 was roughly 90 ms slower from a freshly installed state. Warm start, E30A 62.5 ms, Stage 2 58 ms: no difference.
  - **After more launches.** Later, Stage 2 cold starts fell to 267 to 283 ms and stayed about 272 ms after switching the typography to System and back, so the font is not the cause. E30A after 40 cold starts still read about 335 ms (327 to 403). The two builds were not measured at the same time since install, so this does not settle the comparison.
  - **Reading.** The owner's earlier 250 ms median came from a build that had run for hours. A forced `cmd package compile -m speed-profile -f` left the app at `verify` (it found no profile) and was slower still (321 to 376 ms), so it was not repeated. Cold start on this phone swings by more than 100 ms with the optimisation state, so a difference under that cannot be claimed either way. Warm start, idle memory and the frame percentiles (p99 17, 19, 23, 18 ms) show no steady regression; the janky-frame count is 4, 4, 7 and 11 of about 800, too few to separate from noise. A Macrobenchmark with a baseline profile (Stage 5) would make cold start repeatable.
  - Limits: one device, no macrobenchmark, USB powered, an empty Queue and History, active-download memory not measured, and the order of runs after an install matters.
- Device checks (owner's installation): Home dock, Extras, Settings Appearance and the reset dialog in Light, Dark and OLED; Extras at font scale 2.0 (dock icon only, stacked profile control, no mid-word break), in landscape (panel 360 dp) and with the keyboard open (dock hidden, Check URL visible); dock marker stretch and settle at 8× animation time; custom accent (yellow, black labels), invalid hex rejected; dynamic colours on; Tab-key focus staying inside Extras; **Reset appearance** returned theme, accent, typography and density to the defaults while profile (Full), motion (Follow system) and tips (off) stayed. Screenshots: `.native-work/phase-1.2E.30C/stage2/shots/` (final set in `final/`; the files named `appearance-preview-*` show the Experience section, because the scroll went past the preview).

*Not verified.* Haptics (nothing felt or measured); the active-download strip rule and the badge or nudge while a job runs (no download was run without approval; only a pure-function test); the Reduced-motion fade of the dock and segmented markers (implemented, not seen); TalkBack; thumbnails on a device (store logic is JVM-tested; the Android fetch and decode were not run, and nothing shows them yet); the Welcome screen and the Realme C25s (not connected); instrumented tests (they would replace the owner's installation). Initial focus on the close button shows only after the first Tab (the keyboard focus highlight is not drawn before a key press).

*Corrections after review.* The primary button was the one saturated element on graphite screens: its fill keeps 82 % of the seed's saturation now and the gradient shifts 6 degrees (was 10) and 3 % lightness (was 4), with contrast unchanged (tests cover every theme and accent). It is still the strongest colour on a screen, as intended for the main action; judge it on the screenshots (`appearance-preview-*`, `final/`). The screenshots named `appearance-preview-*` showed the Experience section by mistake; they are now `experience-*`, and the new `appearance-preview-*` files show the live preview.

*Known gaps.*
- Density changes only the screens that use the spacing tokens (Settings, Extras, dock); Home, Downloads, Queue and History still use fixed values until Stages 3 and 4.
- Privacy, License and Source code keep their E30A destinations until Stage 4; Home, Downloads, Queue, History and the Status Center are otherwise as Stage 1 left them.
- The primary button's gradient reads as fairly saturated blue next to the graphite surfaces in the preview; check it on review ([provisional](DESIGN_SYSTEM.md#provisional)).
- All limitations of 1.2E.30A stand except the Extras focus trap, which is now implemented.

*Device state.* The `internal` build of Stage 2 is installed in place on the Infinix. The theme is Follow system, profile Full, motion Follow system, tips off, default accent, typography and density; font scale 0.85, rotation portrait, animation scale 1 and stay-awake restored. Nothing was downloaded; `Download/Downwind` was not touched. While capturing screenshots the app once left the foreground, so a first set of captures showed the phone's launcher (private, local only). I deleted those files and recaptured with a foreground check. The scripted taps that ran in that window match visible text only, and none of the labels used appeared on the launcher page, but I did not check their output at the time. The Realme still holds 1.2E.29.

*Local records.* Baseline method and numbers: `.native-work/phase-1.2E.30C/baseline/README.md`. The font sources are in `.native-work/phase-1.2E.30C/manrope/`.

*Found later, in Stage 3.* The Stage 2 navigation pass did not exercise the Extras panel enough to show its cost: opening it dropped about 45 % of frames on the Infinix (a rounded clip on the tall panel). It was fixed in Stage 3 ([checkpoint](STATUS.md)); the Stage 2 frame figures above are not evidence about that panel.


## Historical Phase 1.2E.30C Stage 1 checkpoint

**Milestone** — Phase 1.2E.30C, public branding, AeroFlow Fusion identity and interface refinement, **Stage 1 of 5: branding and foundations**, December 12, 2026. Approved by the owner after review and committed locally as `1371342` (not pushed). The baseline is `f3c4906` (1.2E.30A, approved by the owner and committed).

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

*Not verified at the time.* The Realme C25s (not connected), the Welcome screen (never tested on the owner's installations by design), a download during a theme change, TalkBack and keyboard use, Android 12+ dynamic colour (no control yet), themed-icon rendering in a launcher, instrumented tests (they would replace the owner's installation) and everything the earlier checkpoint lists as unverified ([history](STATUS_HISTORY.md#historical-phase-12e30a-checkpoint)).

*Known gaps (Stage 1 is foundations, not the redesign).*
- Screens keep E30A's structure and spacing. The Home top bar uses the surface colour and shows as a lighter band above the background; the dock still has the stock look. Stages 2 and 3 replace them.
- Accent, dynamic colour, gradients, typography, density and **Reset appearance** have no screen until Stage 2; the accent derives for them but the Manrope face is not bundled yet.
- The status icon's amber state now follows the palette's warning colour; the Status Center is redone in Stage 3.
- All limitations of 1.2E.30A stand, including the Extras panel not trapping keyboard focus.

*Device state.* The `internal` build of Stage 1 is installed in place on the Infinix and left there; the owner's theme (Follow system), profile (Full) and settings are as found, stay-awake was restored and the phone's `Download/Downwind` files were not touched. Nothing was downloaded. The Realme still holds 1.2E.29.

*Local records.* Baseline method and numbers: `.native-work/phase-1.2E.30C/baseline/README.md`.

## Historical Phase 1.2E.30A checkpoint

**Current milestone** — Phase 1.2E.30A, experience architecture and adaptive interface foundation, December 11, 2026. Approved by the owner and committed as `f3c4906`. The baseline was `e402a5b` (1.2E.29).

**The app today** — public single YouTube videos, typed, pasted or shared in; video or audio formats up to 2160p; a sequential queue with pause, resume and recovery; a History of completed downloads; engine updates with rollback; Simple, Advanced and Full experience profiles; System, Light and Dark themes. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

**Approved scope** — nothing further. Each milestone below needs approval before it starts.

*What changed.* Behaviour and its approval state are in the [design system](DESIGN_SYSTEM.md).
- Three profiles with a first-launch welcome; a floating dock Home | Downloads | Extras; Home with a Status Center and local tips; Downloads with Queue and History tabs; an Extras panel leading to categorized Settings and About.
- Presentation rules moved into a Compose-free `presentation` package. `SettingsViewModel` is now `EngineViewModel`. New text is in string resources.
- Owner decisions: add `ACCESS_NETWORK_STATE`; preselect the best playable recommended video up to 1080p; test in place on the owner's installation; keep the selected format across profile switches, obey system motion settings and never hide compatibility warnings.
- No new dependency, engine, native, queue or recovery change. The only engine edit is a read-only accessor for stream IDs.

*Evidence (Infinix X6837, Android 13).*
- 72 JVM tests passed, 14 of them new. `lintDebug`, `lintRelease` and `lintInternal` each report 21 findings, as before. The release APK check and static 16 KB check passed for the `release` and `internal` APKs.
- APK: `release` 18,512,185 B (+197,164 B), `internal` 18,520,445 B, `debug` 62,790,536 B. Installed `internal` code directory 37,035 KiB, of which libraries 18,923 KiB (`du -sk`; `oat` is not readable). Startup and memory were not measured.
- `internal` build, live: welcome once, with a shared link kept through rotation and process death; the three profiles, **More options** and a selected alternative kept across switches; profile switching during a download, which continued in the same process; both Downloads tabs, defaults, badge, strip and both notification taps; History open and share choosers; Extras, shortcuts, Settings and About; Status Center ready, attention, offline and not-yet-checked, and a real update check that found yt-dlp 2026.12.06 (not installed); tips, their controls, and no rotation with motion off or Android animations off; Paste; input and tab restored after process death; Back; rail in landscape; font scale 1.3 and a 720×1280 display.
- Downloads saved: 360p, 240p and a queued 144p.
- Most live checks ran before two small UI fixes: a shape behind the selected dock item, and Settings and About opening complete again. The installed APK is the final build; Paste, state restoration, Back, the profile settings and About were checked on it.

*Not verified.* Instrumented tests were not run, because the debug build would have replaced the owner's installation. Also not exercised: screen reader and keyboard use; queue pause, reorder, cancel and remove and the notification actions; engine install and rollback; the replace-link dialog and cancelling a lookup; a share from the YouTube app; the **Open the repository** button; the Checking and Unknown status states on a device; the panel and screen transitions with motion reduced or off by eye; the Realme C25s. Earlier gaps stand: screen-off with a queue, 1.2E.27 record upgrade, low storage, Android 15 limit, live `sig` challenge, over 1.5 GB.

*Known limitations.*
- Queue and History labels, view-model messages and notifications are still hard-coded in Kotlin.
- The Extras panel does not trap keyboard focus.
- Until the engine status has been read in a run, the status icon treats a newer version found earlier as pending.
- In landscape the running-job strip sits above the Downloads tabs.
- Some code is still YouTube-specific ([list](ARCHITECTURE.md#application-layer-and-platform-boundary)).
- A lookup and a queued job's own listing take turns, so **Pause** can wait for the lookup.
- Kept partial data expires after 7 days; there is no total cap across stopped jobs.
- Opening the app icon again closes a file viewer opened from History, because the activity is `singleTask`.
- The Infinix opens a share from YouTube in a floating window.

*Device state.* The `internal` build of this checkpoint was installed in place on the Infinix and left there. The owner's History entry, empty queue, theme and earlier files are as before; the run's three History entries were removed, and system settings were restored. Different from before: the welcome screen has been used and the profile is Simple; the update check is recorded, so the status icon shows Attention. New test exports, about 16 MB: `Downwind-jNQXAC9IVRw-360p-aac-lc.mp4`, `Downwind-jNQXAC9IVRw-240p-aac-lc.mp4` and `Downwind-aqz-KE-bpKQ-144p-aac-lc.mp4`. Screenshots of the welcome screen are kept locally in `.native-work/phase-1.2E.30A/welcome/`.

*Owner's installation.* Both phones hold an `internal` build for the owner's personal use: this checkpoint on the Infinix, 1.2E.29 on the Realme C25s. Treat their queue, history and settings as the owner's data: save and restore them around any device run, and do not uninstall without asking. The old debug test APK is still on the Infinix.

**Next step then** — Phase 1.2E.30B was owner-led design exploration outside the repository. The owner then approved the AeroFlow Fusion direction and Phase 1.2E.30C, public branding, visual identity and interface refinement.

## Historical Phase 1.2E.29 checkpoint

**Current milestone** — Phase 1.2E.29, application shell and Android integration, December 11, 2026. The implementation and the follow-up documentation consolidation are approved by the owner and committed as `e402a5b`.

**The app today** — public single YouTube videos, typed, pasted or shared in; video or audio formats up to 2160p; a sequential queue with pause, resume and recovery, where failed and cancelled jobs stay to be retried or removed; a History of completed downloads; engine updates with rollback; System, Light and Dark themes. `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned.

**Approved scope** — nothing further. Each milestone below needs approval before it starts.

*What changed.*
- Home, Queue, History and Settings. Downloads are confirmed before queuing, and destructive queue and history actions ask first. Engine controls moved to Settings; System, Light and Dark themes are remembered.
- `text/plain` share target and a Paste button. A shared link is only put up for review.
- Notifications open Queue or History; a saved download's notification also has **Open**.
- Backups hold the preferences file only. `MainActivity` is `singleTask`. No new permission, dependency or native change. Six Material Symbols icons added.

*Evidence (Infinix X6837, Android 13).*
- 58 JVM tests passed. `lintDebug` and `lintRelease` each report 21 findings. Release APK check and static 16 KB check passed. Release APK 18,315,021 B (+136,344 B). Installed size was not measured.
- Device tests: 6 passed, 3 skipped (two process-death queue cases and the screen-off case, all opt-in). Recovery, coordinator, publication, multistream and postprocessing tests were not rerun.
- `internal` build, live: theme after restart; Back, rotation, process death; shares cold, running, invalid, ambiguous, empty and from the YouTube app; Paste; stale and cancelled lookups; add during a download; duplicate refusal; both notification taps; notification Pause, Resume, Cancel; History open and share choosers, remove and missing file; update found while downloading but not installable.
- Downloads saved: 720p, 1080p60, 1440p60 VP9 (532,088,304 B, as before) and a queued 240p.

*Not verified.* Engine install and rollback through the new Settings screen (their engine calls are unchanged), **Don't keep activities** recreation (the activity was not destroyed), opening a file in a viewer past the chooser, screen reader use, small screens, a physical backup or restore, and the earlier gaps: screen-off with a queue, 1.2E.27 record upgrade, low storage, Android 15 limit, live `sig` challenge, over 1.5 GB.

*Known limitations.*
- Some code is still YouTube-specific ([list](ARCHITECTURE.md#application-layer-and-platform-boundary)).
- A lookup and a queued job's own listing take turns, so **Pause** can wait for the lookup.
- Kept partial data expires after 7 days; there is no total cap across stopped jobs.
- Opening the app icon again closes a file viewer opened from History, because the activity is `singleTask`.
- The Infinix opens a share from YouTube in a floating window.

*Device state.* The earlier debug and test APKs (hashes matched) and settings were restored, and this run's queue, history and preferences were removed. Earlier files in `Downloads/Downwind` are unchanged. New test exports, about 1.65 GB: `Downwind-aqz-KE-bpKQ-1080p60-aac-lc.mp4` and ` (1)`, `-1440p60-vp9-opus (1).webm` and ` (2)`, `Downwind-jNQXAC9IVRw-240p-aac-lc (1).mp4`. The run's 720p export was deleted to test the missing-file mark.

*Owner's installation (December 11, 2026).* At the owner's request the `internal` build of this checkpoint (`1.0-internal`) was installed over the debug build and left on the Infinix for personal use and UI/UX evaluation. It replaces the restore above. Treat its queue, history and settings as the owner's data: save and restore them around any later device run, and do not uninstall it without asking. The old debug test APK is still installed. The same APK was then installed on the Realme C25s, which had no Downwind installed; the same rule applies there.

**Next step then** — Commit and UI/UX direction, which led to Phase 1.2E.30A.

## Historical Phase 1.2E.28 checkpoint

**Current milestone** — Phase 1.2E.28 replaced the single kept job with a persistent download queue and added a download history. [Design](ARCHITECTURE.md#queue-history-and-recovery)

*What changed.*
- Up to 50 jobs, run one at a time, with add, remove, reorder, pause, resume, retry and cancel. Nothing starts by itself after a restart.
- Progress shows size, smoothed speed and time left.
- History keeps up to 500 completed downloads with open, share and **Remove from history**, which leaves the file. A deleted file is marked as missing.
- Video information is now read on a second thread of the same Python interpreter, so a job can be added while another downloads. Engine updates are refused while a job runs.
- No new dependency and no native change.

*Evidence (Infinix X6837, Android 13).*
- 51 JVM tests passed. `lintDebug` and `lintRelease` each report 21 findings. The release APK check and the static 16 KB check passed. Release APK 18,178,677 B (+156,924 B).
- Device tests passed: queue, recovery (including process death during transfer, processing, publication and with a queue), background service (screen-off case skipped), coordinator, multistream, publication, postprocessing and both transfer fixtures. Queue and recovery tests were rerun after the last code fix.
- `internal` build, live: jobs added and reordered during a download; pause, force-stop, network loss and app update kept the queue; two jobs finished in turn with the app hidden; cancel, retry, duplicate refusal, open, share and a missing file behaved as above.
- Regression: 1440p60 VP9 resumed from about 260 MB and saved 532,088,304 B, the Realme size; 720p60 AV1 saved and played; Opus saved.
- A job paused before the signed update to yt-dlp 2026.12.06 resumed and saved on it. Rollback to the bundled engine passed.
- Fixed during the phase: a paused job said Android had stopped it.

*Not verified.* Screen-off with a queue, upgrading a 1.2E.27 kept job on a device (the old record format is unit-tested), low storage on a device, the Android 15 time limit, a live `sig` challenge and downloads over 1.5 GB.

*Known limitations.*
- A lookup and a queued job's own listing take turns, so **Pause** can wait for the lookup.
- The last job's message stays on screen until the next action.
- Kept partial data expires after 7 days, checked at app start. There is no total cap across paused jobs; the queue shows what they hold.

*Device state.* The earlier debug and test APKs and the settings were restored and the app data from this run was removed. Earlier files in `Downloads/Downwind` are unchanged; nine test exports (about 1.15 GB) remain there. The restored app's Python files come from the test builds.

Committed as `b89d57c`.

## Historical Phase 1.2E.27 checkpoint

**Current milestone** — Phase 1.2E.27 qualified a second phone and added higher resolutions, more codecs and large downloads. [Capabilities, limits and evidence](DOWNLOAD_CAPABILITIES.md)

*What changed.*
- VP9 (WebM, with Opus) and AV1 (MP4, with AAC) up to 2160p, 60 fps variants including H.264 720p60 and 1080p60, and Opus audio. Stream copy only.
- Limits rose from 112 MiB to 4 GiB per job, with time, storage and wake-lock allowances to match.
- The screen shows one choice per quality with its size, and warns when the device lists no decoder.

*Evidence (Realme C25s, Android 13, `internal` build).*
- The committed build passed listing, background download, resume, signed update, rollback and audio-only saving.
- New build, live: 2160p60 VP9 (1.48 GB) resumed after force-stop, and again with the screen off in deep Doze; offline resume of a 1440p60 merge; 1080p60, AV1, Opus and cancel passed.
- 34 JVM tests, the affected device tests, both lints (21 findings, unchanged), the release APK check and the static 16 KB check passed. Release APK 18,021,753 B.

*Not verified.* A live `sig` challenge, downloads over 1.5 GB, low-storage refusal on a device, and this build on the Infinix. `BackgroundDownloadDeviceTest` cannot run on the Realme.

*Device state.* Downwind was not installed before and was uninstalled afterwards. Stay-awake, Wi-Fi, Doze, battery reporting and the log buffer were restored. Earlier files in `Download` are unchanged; ten test exports (about 2.6 GB) remain in `Downloads/Downwind`.

Committed as `33d8f48`. [Release engine](RELEASE_ENGINE.md) · [Engine updates](ENGINE_UPDATES.md) · [JavaScript sandbox](JAVASCRIPT_SANDBOX.md)

## Historical Phase 1.2E.26 checkpoint

**Current milestone** — Phase 1.2E.26 made `release` the downloader and hardened the build and engine updates.

*What changed.*
- `release` carries the engine: ARM64 only, app-wide R8, no JavaScript engine, probes or fixtures. `internal` is the same build signed with the debug key. Debug keeps the placeholder UI and probes.
- A downloaded engine must solve a known `n` and `sig` challenge in the sandbox before activation, and again after a WebView or app update.
- Gradle verifies dependency signatures and checksums.

*Measured (ARM64).* Release APK 18.0 MB unsigned, from 39.6 MB without R8. Installed code on the Infinix 36,607 KiB, from 57,727. Static 16 KB check passed.

*Evidence.*
- 30 JVM tests passed. `lintDebug` and `lintRelease` each report 21 findings in existing categories. The new APK check passes the release APK and fails the first R8 build.
- Infinix, debug build: the engine check passed the bundled and signed 2026.12.06 engines and rejected a throwing solver, altered answers and the Phase 1.2E.25 strict-mode defect. Engine recovery and sandbox refusal tests passed; one opt-in case was skipped.
- Infinix, release APK with debug-key signature, live: listing, 720p in the background, force-stop and resume, cancel, signed update, recheck after reinstall, 144p and rollback passed. Saved files were byte-identical to earlier exports.
- API 29 emulator (x86_64, WebView 74): listing and update were refused cleanly. The ARM64 engine did not run there.
- Fixed during the phase: app-wide R8 had removed both JNI callbacks while the build still succeeded.

*Device state.* The earlier debug and test APKs and the settings were restored, the 24 earlier exports are unchanged, and three test exports remain in `Downloads/Downwind`. The restored app's Python files come from the test builds.

Committed and pushed as `b70bacb`. [Release engine](RELEASE_ENGINE.md) · [Engine updates](ENGINE_UPDATES.md) · [JavaScript sandbox](JAVASCRIPT_SANDBOX.md)

## Historical Phase 1.2E.25 checkpoint

**Current milestone** — Phase 1.2E.25 replaced the internal build's `libnode` V8 runtime with AndroidX JavaScriptSandbox 1.1.1, which runs challenges in the installed WebView's isolated sandbox.

*Result.* Qualified on the Infinix X6837 (WebView 160). The internal ARM64 APK fell from 74.7 MB to 39.9 MB, and installed code from 195,095 to 57,955 KiB. Player evaluation fell from about 4.8 s to 1.2–1.4 s.

*Evidence.*
- Offline: eight fixtures, including three real-player replays, gave the same answers as the V8 worker. Timeout, cancellation and heap limit ended the sandbox and the next job recovered.
- Live: listing, 720p download, force-stop and resume, signed update to yt-dlp 2026.12.06, 144p download and rollback passed. Saved files were byte-identical to earlier exports.
- Fixed during the phase: the sandbox compiles in strict mode, which broke EJS 0.9.0 on the updated engine. Source now runs through an indirect `eval`.

*Trade-offs.* The app no longer controls JIT or the V8 version, and there is no CPU limit or second admission check inside the runtime process. Devices without a capable WebView are refused; none was tested.

Committed as `c24d958`. [Evidence](JAVASCRIPT_SANDBOX.md) · [Release engine](RELEASE_ENGINE.md)

## Historical Phase 1.2E.24 checkpoint

**Current milestone** — Phase 1.2E.24 makes internal-build downloads recoverable.

*What happens now.* A job interrupted by process death, Android's time limit or a transient failure keeps its verified partial data in a private journal. When the app is reopened, it offers **Resume** or **Discard**.
- Partial bytes are reused only when itag, size, `lmt`, the HTTP validator and a 64 KiB overlap all match; otherwise that stream restarts.
- A user cancel is sticky and removes the job's data and its own pending entry.
- Publication recovery never makes a second copy and touches only the job's own entries.
- No signed URLs are stored.

*Evidence.*
- Offline: device tests passed for interruption, cancellation, a changed source, publication recovery and process death during transfer, processing and publication.
- Live: on the Infinix, the approved 720p video was force-stopped at 18.3 MB through the internal build and resumed from that offset with fresh URLs. The saved file was byte-identical to the earlier export.

*Release assessment.* `libnode` is not suitable for public release. Qualify JavaScriptSandbox next. The other engines are current. The release build lacks an ABI filter, signing and app-wide R8.

Committed and pushed as `db9a124`. [Evidence](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e24-persistent-download-recovery) · [Release engine](RELEASE_ENGINE.md)

**Next step** — Owner review of the uncommitted changes. Recommended next milestone, which needs approval to add the `androidx.javascriptengine` dependency: qualify JavaScriptSandbox as the release JavaScript runtime with offline fixture parity and one live challenge, then measure size without `libnode`. Still open: release path and signing, live `sig` challenges, Android 10 runtime, actual 16 KB runtime and Android 14+ foreground-service limits.

## Historical Phase 1.2E.23 checkpoint

**Current milestone** — Phase 1.2E.23 built a separate internal test build (`:app:assembleInternal`, non-debuggable, no probes or fixtures, 74.7 MB ARM64 APK). It contains the qualified engine and yt-dlp updater. Media downloads now follow up to three redirects, each hop re-checked against the full destination, DNS and TLS policy; this was tested offline only, as no live redirect occurred. Downloads continue in a foreground service with notification progress and Cancel. On the Infinix, a live 720p download through the internal build kept running after Home and screen-off and saved a file byte-identical to the earlier export. The vendor freezer froze the instrumented test process with the screen off, so that device test is opt-in. Follow-up runs through the internal build also passed with a temporarily throttled network: 425 s with the screen off, and 297 s in forced deep Doze. Both saved files matched earlier exports byte for byte, and the freezer acted only after each job ended. [Evidence and limits](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e23-application-integration-and-background-downloads)

**Next step** — Owner review of the uncommitted changes. No vendor workaround is needed on current evidence. Open, each needing approval: how the release build will package the engines (the V8 build is experimental without security fixes); persistence after process death. Live `sig` challenges, Android 10 runtime and actual 16 KB runtime remain open.

## Historical Phase 1.2E.22 checkpoint

**Current milestone** — Phase 1.2E.22 qualified recovery and general videos in the internal build. A broken engine package, a cancelled update and a lost network left a working engine in place. The build now accepts any single public video link; the reference and four more approved videos listed and saved on the Infinix X6837. Fixed: widescreen videos offered audio only, streams over 32 MiB always failed, and a slow DNS retry timed listings out. [Evidence and limits](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e22-general-videos-and-recovery) · [Engine recovery](ENGINE_UPDATES.md#recovery-verification-phase-12e22)

**Next step** — Owner review of the uncommitted changes. The downloader is reliable enough to start planning standard-app integration, not to ship. Settle first, each needing approval: following media redirects (one download failed on HTTP 302), background execution, and how the release build will package the engines (it contains none, and the V8 build is experimental without security fixes). Live `sig` challenges, interrupted-job persistence, Android 10 runtime and actual 16 KB runtime remain open.

## Historical Phase 1.2E.21 checkpoint

**Current milestone** — Phase 1.2E.21 removes routine player review from the internal build and adds authenticated engine updates. An unknown player now runs in the unchanged isolated V8 worker when it fits the active engine's registered solver program and came from YouTube in that job; the reviewed catalog still matches first. The app installed the signed yt-dlp 2026.12.06 release over bundled 2026.11.23 on the Infinix X6837, then listed the approved reference through dynamic admission and saved 1080p and 720p MP4s identical to the earlier verified exports. [Mechanism, evidence and limitations](ENGINE_UPDATES.md)

**Next step** — Owner review of the uncommitted changes. A future yt-dlp release can still need an app change when it alters requests or the extractor internals the app relies on. General URLs, live signature challenges, interrupted-job persistence, Android 10 runtime and actual 16 KB runtime remain open.

## Historical Phase 1.2E.20 checkpoint

**Current milestone** — Phase 1.2E.20 identified two coexisting player revisions. Both are pinned in an APK-authenticated catalog that the app and isolated worker verify independently. The new `b6fad11a-tv` record matched two XT-VM known answers on Android. The internal launcher saved and opened the approved reference at 1080p, 720p and 144p on the Infinix X6837 (API 33, ARM64). The logged 1080p video completed three validated ranges and saved a 32,782,331-byte MP4 in 18.241 s from the download tap. All three files passed full video and audio decoding. [Live and replay evidence](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e20-reviewed-player-catalog-and-hd-qualification)

**Next step** — Review the internal build and use the catalog review procedure for future revisions. Live qualification covers the approved reference and `n` challenge profile. Signature challenges, interrupted-job persistence, Android 10 runtime and actual 16 KB runtime remain open.

## Historical Phase 1.2E.19 checkpoint

Bounded range recovery passed device fixtures with an interrupted 11,375,298-byte video stream. FFmpeg and MediaStore produced an 18,167,227-byte playable export. The live attempt stopped at the player admission check. [Range fixture evidence](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e19-bounded-ranges-and-recovery)

## Historical Phase 1.2E.18 checkpoint

The opt-in launcher fetched the approved reference and published a 5,111,115-byte 144p MP4 from the two selected streams. Open file played the export in AI Gallery. Ordinary debug and unsigned release packages excluded the internal UI and V8. [Launcher and playback evidence](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e18-internal-launcher-integration)

## Historical Phase 1.2E.17 checkpoint

The debug probe matched upstream's bounded initial Range and received HTTP 206 on both streams. FFmpeg merged and MediaStore published `Downwind-Reference-FaX-uawBMJw.mp4` (5,111,115 B). Android decoding and owner playback confirmed the reference output. [Matched comparison and playback evidence](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e17-matched-transfer-comparison)

## Historical Phase 1.2E.16 checkpoint

The exact `98ec7f09-tv` capture produced two independent `n` answers on XT-VM under verified OS isolation. Both matched the single offline build #10 replay on the Infinix X6837. The worker returned in 5,304 ms end to end with 6,193 ms cumulative CPU at reply and 332,416 KiB peak RSS. Binder death, both closed pipes and the Android process exit were verified. Both original APKs, the USB setting and both export hashes were restored or verified. Signature compatibility was untested. [Reference and replay results](REFERENCE_EXTRACTION.md#phase-12e16-verified-reference-and-android-replay)

## Historical Phase 1.2E.15 checkpoint

Clean local `main` and the locally recorded `origin/main` both pointed to `8762ec3` at the start.

| Area | Phase 1.2E.15 checkpoint |
| --- | --- |
| Workload | The verified XT-VM build #10 passed the trusted mixed EJS fixture that previously hit the heap ceiling. Both challenge answers matched. Effective managed heap was 240 MiB. The job took 2,683 ms end to end, consumed 3,179 ms of cumulative worker CPU at reply and reached 278,024 KiB sampled worker RSS. |
| Qualification | Three focused Android tests passed on the Infinix X6837, API 33, ARM64, 4 KiB pages. Verified cancellation during evaluation, CPU and wall stops, the RSS stop using a stricter control threshold, fresh-worker recovery and the existing evaluator limits. All 17 workers had system exit, Binder death and pipe closure evidence. No approved actual-player fixture was available. [Measurements and controls](LISTING_RUNTIME_ASSESSMENT.md#phase-12e15-bounded-v8-device-qualification) |
| Device handoff | Restored both original APKs in place through Android's interactive installer after ADB restoration stalled at package verification. Installed SHA-256 matched the backups for the app (`c3f9cb4fe7abed11d5b2d96c6a5e101f8e4fc1b27ce1cbc323daa96cd555d810`) and test APK (`7ff864ddcf4ea1fc1b76ccb302fd0be1032bbec54d351fcfd841038f6315ce80`). Package verification settings were preserved. USB keep-awake is `0`, private app data measured 73,262 KiB, both export hashes match, and no evaluator worker remains. Removed the temporary phone-side APK copies after verification. |
| Next action | Owner review of the completed qualification and restoration. Build #10 remains experimental and live extraction remains locked. |

## Historical Phase 1.2E.14 checkpoint

Phase 1.2E.14 started with local `main` and the locally recorded `origin/main` at `d447184` and preserved the owner's existing `AGENTS.md` edit.

| Area | Phase 1.2E.14 checkpoint |
| --- | --- |
| Compatibility | Termux Node.js solved a real challenge on the same device with unrecorded limits and resource use. Build #10 uses a V8-only, JIT-less isolate with an 88 MiB managed heap. The mixed EJS fixture aborted after 3,591 ms end to end. Last sampled cumulative CPU was 3,247 ms and the RSS high-water sample was 257,004 KiB. Phase 1.2E.14 resolved the retained device crash frame to V8's `Reached heap limit` path in the verified binary. |
| Evidence and blocker | Reverified the cached XT-VM `libnode.so` and mixed fixture hashes, the pinned yt-dlp provider, and 3,038,504 KiB `MemAvailable` on the device. The prior player bytes and matching challenge answers were unavailable in the approved evidence. Prior device tests cover retirement, guards, cancellation on arm and recovery under the existing profile. Phase 1.2E.14 ran no new evaluator jobs. |
| Next approval | Keep build #10 experimental. Obtain an approved known-answer workload from the prior player or explicitly approve a bounded, capture-only reference after security review. The proposed debug-only profile adds a managed-heap allowance, finite CPU and wall budgets, and a sampled resident-memory stop. An approved run of the existing mixed fixture can diagnose the old failure under the new budget while actual-player compatibility stays open. [Assessment and proposed trial](LISTING_RUNTIME_ASSESSMENT.md#phase-12e14-runtime-compatibility-resolution) |

## Historical Phase 1.2E.13 checkpoint

Phase 1.2E.13 began with local `main` and `origin/main` at `fbc751a`. The preceding Phase 1.2E.12 working-tree changes were present at the start and preserved.

| Area | Phase 1.2E.13 checkpoint |
| --- | --- |
| Offline product path | Both device replay tests passed. Fixed local metadata projected through the real extractor and isolated QuickJS path, four typed plans published verified combined and audio files, and cancellation and policy failures cleaned staging. Actual YouTube extraction and production source selection remain open. [Integration results](OFFLINE_LISTING_INTEGRATION.md) |
| EJS profiling | Nine controlled QuickJS runs passed with confirmed worker exit. Parse was the dominant measured phase for the packed-table and object-record fixtures. The object-record parser sampled up to 21,832,623 B current allocation and the evaluation reached a 24,428,913 B peak. Generation took 167–176 ms. Allocation ownership and the original live failure site remain unresolved. [Preprocessing assessment](EJS_PREPROCESSING_ASSESSMENT.md) |
| Verification | Eight JVM tests and 11 ordinary offline Android cases passed, with three opt-in cases skipped. The exact original APKs and USB setting were restored. Both existing exports matched their original digests, and ordinary APKs excluded experimental V8. |
| Next approval | Review a bounded source-selection adapter design using the offline replay. Investigate parser and generator allocation boundaries before implementing a solver optimization. Retain QuickJS-NG as ordinary and the qualified V8 candidate as experimental. The mandatory alpha, optional beta and qualified stable gates still apply. |

## Historical Phase 1.2E.12 checkpoint

Phase 1.2E.12 began from clean `main` at `fbc751a`, the Node.js 24.24.0 device qualification checkpoint.

| Area | Phase 1.2E.12 checkpoint |
| --- | --- |
| Functional result | On the API 33, 4 KB Infinix X6837, V8 completed 2/2 1 MiB repeated-helper trials and QuickJS-NG completed 0/2. Neither engine completed the mixed listing-shaped workload, the larger repeated-helper input or the upper heap control. Both completed 2/2 lower heap controls. [Evidence and fixture digests](LISTING_RUNTIME_ASSESSMENT.md) |
| Resource and lifecycle evidence | V8 reported native fatal allocation failures in three fixtures. QuickJS's explicit upper-heap rejection and SIGKILLs near its cumulative CPU guard are distinct outcomes. All 23 workers retired with confirmed pipe closure. All 46 foreground checks and fresh-worker recovery ran successfully. The ordinary APKs and USB keep-awake were restored by verification, and both existing exports retained their hashes. |
| Regression verification | Eight JVM tests and 11 offline Android cases passed, with three opt-in cases skipped. The original ordinary APKs exclude experimental V8 and the listing fixtures. |
| Architecture and next approval | Keep QuickJS-NG as the ordinary runtime and investigate the shared EJS preprocessing bottleneck. Propose a separately approved trusted offline format-projection and coordinator replay alongside targeted parser and generator work. Live listing, background behavior, API 29 runtime, actual 16 KB runtime and dependency reachability remain open. The mandatory alpha, optional beta and qualified stable gates still apply. [Decision](LISTING_RUNTIME_ASSESSMENT.md#packaging-restoration-and-next-product-work) |

## Historical Phase 1.2E.11 checkpoint

Phase 1.2E.11 began at `cc8dcce` and landed at `fbc751a`. Earlier checkpoints include `fc78327` (24.24.0 build preparation), `c3f5eeb` (trusted offline runtime comparison), `2620717` (paired lifecycle verification), `385193f` (wall-time diagnosis), `cfc256b` (guarded V8 device checkpoint), `c48ed44` (JNI compile-and-link qualification), `bccea62` (artifact qualification), `897e014` (multi-stream coordination), `b5b6cc6` (integrated media postprocessing), `9ef8d44` (Bellard security gate), `42da639` (alternative runtime feasibility), `f95bf83` (live EJS heap exhaustion), `ea1b1c4` (runtime reassessment), `76f0821` (end-to-end download), `dc48840` (MediaStore publication), `574ddd9` (controlled HTTPS staging), `b90470e` (progressive staging), `dfde999` (evaluator memory diagnosis), `490c9e2` (EJS output optimization), `d345471` (evaluator calibration), `9429e07` (workload diagnosis), `a08a761` (networking compatibility), `a0d26b7` (matched reference), `dd4744c` (anonymous comparison), `3a31cd7` (zero-format diagnosis), `fa1517f` (live format probe), `375559a` (first live metadata), `022274e` (metadata preflight), `ce1287e` (isolated EJS integration), `3548a02` (isolated evaluator build), `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Qualified XT-VM build #10, Node.js **24.24.0**, through the debug-only isolated route on Infinix X6837 (API 33, ARM64, 4 KB). The archive, packaged library and installed library matched the approved hashes. [Artifact identity and device results](V8_DEVICE_QUALIFICATION.md#phase-12e11-nodejs-24240-device-qualification) |
| Verification | Guarded loading, ICU, snapshot startup, trusted JIT-less checks, isolation, allocator cleanup, cancellation, CPU and wall guards, and fresh-worker recovery passed. All 24 paired fixtures matched historical result digests. Binder death, pipe closure and process exit were confirmed for all 40 worker-backed jobs. [Device evidence](V8_DEVICE_QUALIFICATION.md#guarded-startup-isolation-and-retirement) |
| Verified app baseline | Restored both ordinary APKs by digest and USB keep-awake to `0`. Eight JVM tests and 11 offline Android cases passed, with three opt-in cases skipped. Both existing exports retained their digests. [Packaging and restoration](V8_DEVICE_QUALIFICATION.md#packaging-and-restoration) |
| Packaging and size | The build #10 opt-in ARM64 debug APK measured 99,617,103 B and 220,299 KiB readable installed size. The original ordinary ARM64 debug app measured 58,845,348 B and 78,123 KiB. The restored app data measured the original 73,262 KiB. Both restored APKs exclude experimental V8 payloads. |
| Known limitations | Background and interrupted lifecycle, API 29 runtime, actual 16 KB devices, managed heap pressure and bundled dependency reachability remain open. The fixture sample showed higher V8 worker memory on all four inputs, with lower latency on two. Live listing remains locked. [Fixture and architecture results](V8_DEVICE_QUALIFICATION.md#trusted-fixture-comparison) |

## Earlier phases

All December 2026. Each document holds the evidence; commits are on `main`.

| Phase | Outcome | Commits | Evidence |
| --- | --- | --- | --- |
| 1.1 | Project foundation documents | `34a7256`, `e3cfff0` | [Roadmap](ROADMAP.md) |
| 1.2A | Engine dependency research | `17c0f3a` | [Research](ENGINE_RESEARCH.md) |
| 1.2B.1–B.3 | Embedded Python, FFmpeg/FFprobe, QuickJS-NG and OpenSSL on Android | `bcf949a`–`9fb05fa` | [Python](PYTHON_PROBE.md), [FFmpeg](FFMPEG_PROBE.md), [QuickJS](QUICKJS_PROBE.md), [OpenSSL](OPENSSL_PROBE.md) |
| 1.2B.4–B.5 | yt-dlp, EJS, verified HTTPS and an isolated evaluator | `0e51fd6`–`ce1287e` | [Engine](ENGINE_PROBE.md), [security review](JS_SECURITY_REVIEW.md), [isolation](ISOLATION_PROBE.md), [integration](QUICKJS_INTEGRATION.md) |
| 1.2C.0–C.10 | Live metadata, format diagnosis and evaluator limits | `022274e`–`dfde999` | [Preflight](LIVE_METADATA_PREFLIGHT.md), [diagnosis](FORMAT_DIAGNOSIS.md), [budget](EVALUATOR_RESOURCE_BUDGET.md) |
| 1.2D.1–D.4 | Transfer pipeline, HTTPS download, MediaStore publication, first end-to-end file | `b90470e`–`76f0821` | [Staging](CORE_TRANSFER_FOUNDATION.md), [publication](MEDIA_PUBLICATION.md), [end to end](END_TO_END_DOWNLOAD.md) |
| 1.2E.1–E.4 | Runtime reassessment; Bellard QuickJS rejected | `ea1b1c4`–`9ef8d44` | [Reassessment](YOUTUBE_COMPATIBILITY_REASSESSMENT.md), [feasibility](JS_RUNTIME_FEASIBILITY.md), [comparison](BELLARD_QUICKJS_COMPARISON.md) |
| 1.2F.1–F.2 | Merging, audio extraction, multi-stream coordination | `b5b6cc6`, `897e014` | [Postprocessing](MEDIA_POSTPROCESSING.md), [multistream](MULTISTREAM_DOWNLOAD.md) |
| 1.2E.5–E.10 | Node/V8 build and qualification on Android | `6c75462`–`cc8dcce` | [Build](NODE_ANDROID_BUILD.md), [qualification](NODE_ANDROID_QUALIFICATION.md), [bridge](V8_JNI_BRIDGE.md) |
