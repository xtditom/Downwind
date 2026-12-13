# Development status

**Current checkpoint** — File management and History reliability, with its owner-requested refinements and the Home layout changes, December 13, 2026, owner-approved. It follows the Experience Profile refinement (`5276f0b`; its checkpoint is in the [status history](STATUS_HISTORY.md#historical-experience-profile-refinement-checkpoint)). **Implemented; JVM tests, builds and lint pass; verified on the Infinix as listed below; reviewed and approved by the owner; the owner commits and pushes.** The approval does not close the gaps under *Not verified*. No permission, dependency or engine pin changed. History gained two optional keys, and FFmpeg now muxes bit-exactly.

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

Earlier checkpoints are in the [status history](STATUS_HISTORY.md). Keep this file to the current one ([how](../AGENTS.md#source-of-truth)).
