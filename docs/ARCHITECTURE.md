# Architecture

Keep one Gradle module, `:app`, with Kotlin packages inside it. Package boundaries are enough to keep the code understandable while the app is small.

| Area | Responsibility |
| --- | --- |
| UI | Compose renders the screen and observes state from a screen ViewModel. User actions such as start and cancel go to the download coordinator. |
| Download management | Validate requests for the supported source. Own the queue and run one job at a time, dispatch work off the UI thread, translate events into user-visible states and coordinate cancellation, file publication and cleanup. |
| Engine management | Initialize the bundled stack on first use. Own version and capability checks, execution, engine-specific output parsing and the stop mechanism. Expose progress, results and failures to the coordinator. |
| Storage | Own private job directories, safe filenames, final export and cleanup. Keep Android storage APIs out of the engine integration. |

Components are wired with simple constructors. Background and recovery behavior has been tested on Android 13 only; test it across supported versions before promising more. [Android data transfer options](https://developer.android.com/develop/background-work/background-tasks/data-transfer-options)

## Decisions and reasons

| Decision | Why | Detail |
| --- | --- | --- |
| All processing on the device; no backend | Privacy, and no service to run or fund for a non-commercial app. | [Requirements](REQUIREMENTS.md#product-vision) |
| Embedded official CPython running pinned yt-dlp and EJS, behind a small C bridge | Follows upstream extraction instead of rewriting it. | [Engine research](ENGINE_RESEARCH.md) |
| Own FFmpeg and OpenSSL builds | Control over the native files, features and licenses. | [Native build](NATIVE_BUILD.md) |
| Stream copy only | No quality loss, and little time or battery. | [Capabilities](DOWNLOAD_CAPABILITIES.md) |
| Executables shipped as extracted `lib*.so` | Android blocks execution from the app's writable storage. | [Python probe](PYTHON_PROBE.md) |
| Challenges run in AndroidX JavaScriptSandbox; no packaged JavaScript engine. Downloads are refused without a capable WebView | Isolated and updated with WebView. The bundled V8 build could not be kept patched or reproduced and was half the APK. | [Sandbox](JAVASCRIPT_SANDBOX.md), [release engine](RELEASE_ENGINE.md#javascript-runtime) |
| Players are admitted by shape and origin and anything else fails closed | Removes per-revision review; the sandbox is what contains the code. | [Engine updates](ENGINE_UPDATES.md) |
| Engine updates need the upstream signature and an offline known-answer check, and keep a rollback | A checksum alone does not authenticate, and a release can be incompatible. | [Engine updates](ENGINE_UPDATES.md) |
| One job at a time, owned by one process-wide manager, stored in property files | Simple recovery rules; no database is needed for 50 jobs and 500 entries. | [Queue](#queue-history-and-recovery) |
| Nothing starts by itself after a restart; a cancel is recorded before anything stops | A download never resumes without the user, and a cancelled one cannot come back. | [Queue](#queue-history-and-recovery) |
| Publish through a pending MediaStore entry | No partial file appears as finished, without storage permissions. | [Publication](MEDIA_PUBLICATION.md) |
| `release` is the downloader; `internal` is it with the debug key; `debug` keeps the probes | Probes and fixtures cannot leak into the shipped build. | [Release engine](RELEASE_ENGINE.md) |
| Shares and notification taps only change what is shown; backups hold preferences only | No action without review, and no private state leaves the device. | [Application layer](#application-layer-and-platform-boundary) |
| Hand-rolled navigation and vector icons | Two destinations and a panel do not justify a new dependency. | [Application layer](#application-layer-and-platform-boundary) |
| Experience profiles are presentation rules in one package | One place to decide visibility, and no way for a profile to change what a download does. | [Design system](DESIGN_SYSTEM.md#profiles-implemented) |
| The repository is the single source of truth; open issues live in one register; build inputs outside Git are inventoried by digest and archived privately | A new contributor or session can continue from the repository alone. A build input that exists once on one machine is a risk, and an unrestricted copy of third-party player code is a legal and security risk, so that code never leaves the machine. | [Backlog](BACKLOG.md), [Build inputs](BUILD_INPUTS.md) |

*Superseded.* QuickJS-NG was first chosen as the evaluator; it could not finish the larger workloads within its limits. Bellard QuickJS failed a security review. A source-built Node/V8 replaced them in the internal build until 1.2E.25. The QuickJS-NG and V8 code that remains is debug reference only. Player-by-player review gave way to bounded admission in 1.2E.21, and the single resumable job to the queue in 1.2E.28.

## Application layer and platform boundary

*Shell (since 1.2E.30A, `app/src/release`).* Two destinations, Home and Downloads (Queue and History tabs), a left panel (Extras) and two screens opened from it (Settings, About), behind a floating dock or a side rail. [Behaviour](DESIGN_SYSTEM.md#screens-implemented). Each area has an activity-scoped view model; the destination, tab, open panel and the link text are saved across process death. A listing is not, because it holds signed media addresses. Navigation and icons use existing dependencies and vector drawables. Settings is a directory of pages (`SettingsCategory`); where Settings is, and what Back does, is a plain value (`SettingsNav`, in `presentation`, so it is unit-tested): a page opened from the directory returns to it, a page opened from Extras or the Status Center returns to the screen below. The two reset operations (`resetAppearance`, `resetExperience` in `AppPreferences`) each own a fixed key list and are tested against a preference file holding non-default values in every key; Reset experience rewrites the profile as Simple instead of removing it, so onboarding stays complete. The Reset action lives in the shell's top app bar, so the shell holds which reset dialog is open and the pages only draw it. Profile-aware wording is chosen by `forProfile` (pure, in `presentation`, tested) through the release-only `profileText` helper. The Download Engine page is drawn from plain values: what the engine snapshot, the update status, the offered actions and the Recovery panel say come from `engineSnapshot`, `updateState`, `engineActions` and `recoveryState` ([`EnginePresentation.kt`](../app/src/engine/kotlin/me/ditom/downwind/presentation/EnginePresentation.kt), tested), which only restate what `EngineViewModel` already holds (the installed and bundled version, the stored last check, the version found in this session, busy and downloading); nothing in them reads a file or the network. A stored "newer version" that this session cannot install is a separate state (found earlier, Check again), never an Install button, and no state means "up to date": the page shows only what the last check did and when. About, Privacy Policy and Licenses never read the profile. The shared parts of these pages (`DocumentParts.kt`: panels, word pills, link rows) are release-only.

*Presentation rules (since 1.2E.30A).* What a profile shows, how formats are grouped and preselected, the status state, the default tab and the motion level are plain Kotlin in [`presentation`](../app/src/engine/kotlin/me/ditom/downwind/presentation) with no Compose or string dependency, so JVM tests cover them. They live in `app/src/engine` because they read engine types and debug unit tests cannot see `app/src/release`. A profile only changes presentation: it reaches no engine, queue or storage code.

*Status (since 1.2E.30A, reactive since the Status Center refinement).* One pure `StatusReport` ([StatusReport.kt](../app/src/engine/kotlin/me/ditom/downwind/presentation/StatusReport.kt), no Compose) turns four local facts into the three rows (Network, Download Engine, Downwind MD), the overall level and the actionable issues: the network snapshot, the engine's checking and changing flags, the installed version and the last user-started check. `ConnectivityMonitor` (`ACCESS_NETWORK_STATE`) listens to Android's default-network callback only while the activity is started and re-reads on resume and on Refresh; it neither polls nor sends anything. The engine's stored files are read again on resume (no Python, no request; only the first read counts as checking). The shell derives one report from these observable states, so the Home indicator and the popup always agree and recompose only when the report changes. The app row is always unknown and never an issue: there is no app update check. The result of a user-started engine update check is kept in `shared_prefs/status.xml`, which is not backed up.

*Interface layer (since 1.2E.30C).* Theme, tokens and colour maths are in [ui/theme](../app/src/main/java/me/ditom/downwind/ui/theme); reusable components (dock parts, segmented control, branch tree, accent picker, surfaces, haptics) in `app/src/release/.../ui/components`. Motion durations and the motion level mapping are Compose-free ([MotionSpec](../app/src/engine/kotlin/me/ditom/downwind/presentation/MotionSpec.kt)), as is the rule for when the active-download strip shows. Haptics go through Compose's haptic feedback, so Android's own setting applies and no permission is needed.

*Thumbnails (store since 1.2E.30C Stage 2, shown on Home and in the review sheet since Stage 3, and in Queue and History rows since Stage 4).* The only YouTube-specific part is the address rule ([YouTubeThumbnails](../app/src/engine/kotlin/me/ditom/downwind/engine/YouTubeThumbnails.kt): an 11-character video ID becomes one `i.ytimg.com` image address). The generic store in `app/src/main/.../thumbnails` takes a key, address and host from the caller and knows nothing about YouTube: HTTPS to the one allowed host, no redirects, a 256 KiB cap, image types only, a decoded-size limit before pixels are allocated, memory and 10 MiB disk caches, de-duplicated requests, backoff for temporary failures, permanent failures remembered, a pause after repeated failures, and cancellation when the user switches thumbnails off. It uses the platform decoder and `HttpsURLConnection`, with no new dependency. Images are never fetched in the background, only for a composed screen (the listing and the review sheet; Queue and History follow in Stage 4), and **Show thumbnails** off refuses new requests and cancels running ones. `i.ytimg.com` is now a network destination; the privacy text must state it (the Privacy page is Stage 4, the switch hint names it now). The channel name travels the same way as the title: `youtube_metadata.py` reads `channel` (else `uploader`) from the info it already extracted, `YouTubeEngine` cleans it (control and bidirectional characters, 100 characters) and it lives in memory only, so no journal or history format changed. After a listing, the review sheet is local to Home and starts a job through the same `HomeViewModel` path as before.

*Intake.* [SharedLink](../app/src/engine/kotlin/me/ditom/downwind/engine/SharedLink.kt) is the one recognizer for pasted and shared text. It accepts one supported video link, rebuilt from its ID. [LaunchRequests](../app/src/main/java/me/ditom/downwind/LaunchRequests.kt) takes each share or notification intent once, and such an intent only changes what is shown. A shared link never replaces other input without asking. `MainActivity` is `singleTask`.

*Stale results.* `LookupGate` drops the result of a superseded lookup. A listing carries the `EngineGeneration` it was read under and cannot be queued after the engine changed or while it is changing.

*Preferences and backup.* `AppPreferences` stores the theme, experience profile, quality presentation, motion choice, tips, haptics and thumbnail switches, the appearance settings, the [download preferences](#download-preferences), the navigation choices (and the destination last shown, for "Last used"), the completion-notification switch, the initial state of the keep-for-redownload box and the update-check choice in `shared_prefs/preferences.xml`. All are enums, switches or one validated colour: no link, file name or identifier. Unknown or wrongly typed values read as defaults, every default is the earlier behaviour, and each Reset (appearance, preferences, experience) removes only its own fixed key list (tested). The one migrated value is [quality presentation](DESIGN_SYSTEM.md#format-selection-and-download-review): while its key `quality_presentation` is absent, the old `terminology` key is read (absent: Automatic; friendly: Friendly badges; technical: Normal text). Reading writes nothing, so a restored older backup migrates too; the first explicit choice stores the new key and removes the old one, and Reset experience removes both. The backup and data-extraction rules include that file alone, so a restored backup also restores an opted-in update check. The time of the last update check stays in a separate file that is not backed up. Never store private data in the preferences.

*What must stay true.*
- `DownloadManager`, queue, history, transfer, media and storage code (`src/main`) has no engine or Compose-screen dependency.
- Screens act through view models. A redesign replaces composables and may reshape view models, without changing the engine or download management.
- A platform supplies link recognition, listing, format choices, a way to run a job and its own failure wording. Input, queue, history and settings screens stay shared.

*Still YouTube-specific.* To be separated by the first milestone that adds a platform, not before:
- Journal and history records identify content by video ID and format name, with no platform field. Add one, reading a missing value as YouTube.
- Home, its view model, the format picker, the shared format labels and the `presentation` package use `YouTubeEngine`, `YouTubeListing` or `YouTubeFormat`.
- `SharedLink` and `EngineJobRunner` rebuild YouTube URLs from a video ID.
- Some wording names YouTube, including `notStartedMessage` in `DownloadManager`.

### Download preferences

A preference decides only what is selected when a listing arrives ([`preferredChoice`](../app/src/engine/kotlin/me/ditom/downwind/presentation/FormatPresentation.kt), pure and tested). The snapshot is read once per listing and reused for the first Video/Audio switch; a later settings change does not reselect, manual choices are remembered per kind, and Redownload tries the exact saved format first. Priority is compatibility, then quality, then frame rate, then file format:

- **Eligible videos** are the playable ones when **Avoid unplayable presets** is on (the default), otherwise all of them. With it on a video marked unplayable is never selected automatically; with none eligible nothing is selected and the screen says so, and the preferred kind is never swapped for the other.
- **Quality first.** Automatic takes the highest eligible height: no 1080p ceiling, and the Recommended flag only orders variants within a quality ([DEF-07](BACKLOG.md#closed) is closed by this). A set quality takes that height if an eligible video has it, else the highest eligible one below it, and only when nothing is lower the lowest above (which Home reports).
- **Then frame rate, then file format**, within that height: the highest rate, or with Standard the one at 30 or lower, else the lowest; a file format only among the variants of that height and rate. The tie-break is playable, Recommended, codec, audio, so a playable variant wins even with the switch off and the result never depends on the engine's order ([tests](../app/src/test/java/me/ditom/downwind/FormatPreferenceTest.kt), including a seeded property test over random listings).
- Audio only: M4A means AAC-LC then HE-AAC, OGG means Opus, otherwise the earlier default. The audio preference never changes the audio paired with a video.

## Support and diagnostics

Settings > Support & Diagnostics reads local state on request and sends nothing ([design](DESIGN_SYSTEM.md#support--diagnostics)). Three boundaries keep it from touching the download path:
- **The report has no access to personal content.** `renderReport` takes a `DiagnosticFacts` of enums, booleans, bounded numbers and four version strings. The only place a stored job is read for support is `journalFacts`, which keeps its phase, failure code and time; `parseReason` recognises the code against the failure enums and anything else becomes `OTHER`. The presentation files import no download, history, storage or Android type. Privacy therefore rests on where the data comes from; the alphabet filter and the size cap are a second line.
- **Look-up failures are not persisted.** `LastLookup` holds the last `ListingFailure` category and a time in one `@Volatile` field, set when Home shows a failed check and cleared by a successful one. It is lost with the process and never holds a link, title or message. A saved history needs a retention design and approval ([IMP-25](BACKLOG.md#imp--improvements-and-deferred-features)).
- **Android's answers are asked, never changed.** Notifications, battery optimisation, background restriction, the app's standby bucket and free space are read with calls that need no permission; the actions open Android's screens. The app never asks for a battery-optimisation exemption (a restricted permission) and cannot see vendor freezers.

## Download flow and files

The UI sends a request to the coordinator. The coordinator claims the active job and gives the engine a private working directory. The engine reports progress and writes its result locally. The coordinator asks storage to publish the finished file and then reports success. Use an unknown-progress state when the engine cannot provide a reliable percentage. Keep cancellation and failure distinct, and define cancellation behavior at the point where the finished file becomes visible.

Treat URLs and titles as untrusted input. Validate URL schemes and supported hosts, pass structured arguments if using a subprocess, and construct file paths within the job directory. Terminate engine work before deleting its files. Handle interrupted publication and stale temporary files without removing user exports.

Output goes to `Download/Downwind` through `MediaStore.Downloads`. `MediaPublisher` is the one place that names that folder: `FOLDER` for text shown to people, `DESTINATION` for MediaStore. The publisher uses a pending entry during copy and verification, then commits it. Cancellation before commit cleans up the pending entry. The app grants temporary read access to the published URI when the user opens or shares it. The running job belongs to the process-wide download manager: a `dataSync` foreground service with a partial wake lock keeps it running while the app is hidden or the screen is off, shows progress, Pause and Cancel in a notification and posts each job's result. Closing the screen does not cancel a download. Vendor app freezers can still pause it (see the Phase 1.2E.23 evidence). [Android shared media storage](https://developer.android.com/training/data-storage/shared/media)

**Choices and their identity.** `listingChoices` ([YouTubeEngine](../app/src/engine/kotlin/me/ditom/downwind/engine/YouTubeEngine.kt)) turns a listing's sources into the offered choices: one picture for each quality tier, named frame rate (48, 50 and 60 apart; 30 and below as one) and codec, paired with each audio codec that shares its container. It is free of Android and JSON so that it is tested on the JVM. A choice is identified by the name it is saved under (`filenameSuffix`), which the queue record and History keep; a later run or a Redownload takes the choice with exactly that name or none.

## Queue, history and recovery

*Ownership (since 1.2E.28).* [DownloadManager](../app/src/main/java/me/ditom/downwind/download/DownloadManager.kt) is the process-wide owner of the queue and history. It lives on the main thread, runs one job at a time and reaches the engine through a `JobRunner`, so tests drive the real queue with fixtures. Plain property files are enough for 50 jobs and 500 history entries; no database was added.

*What is stored.* Each job has a journal in `noBackupFilesDir/jobs/<id>/`: a strictly parsed `job.properties` that is replaced atomically, plus one directory per stream.
- The journal holds the video ID, format, title, output name, queue position and time of the last state change.
- For each stream it holds the itag, exact size, a resource identity (the media URL's `lmt`) and, once complete, the SHA-256, duration and codecs.
- It also holds the state, any pending MediaStore entry and the verified output hash.
- Records written by the single-job builds are still read.
- Signed media URLs are never stored. A listing made for a job that starts at once is reused from memory for at most five minutes.

*States.* Queued, running, paused, interrupted, failed, cancelled, cancelling and publishing. A completed download leaves the queue and appears in History (`noBackupFilesDir/history/<id>.properties`). Every other job stays manageable in Queue: paused and interrupted jobs keep their data; failed and cancelled jobs keep none and can be retried from the start or removed.

*Which job runs next.*
- Only queued jobs start by themselves, and only while the user's queue is running. After a process restart nothing starts until the user asks.
- Pausing the running job keeps its data and stops the queue. Pausing a waiting job holds only that job.
- Cancelling deletes the job's data, then the queue continues.
- A failure that keeps data (network, storage, engine) stops the queue, because the next job would likely meet it too. A terminal failure of one video does not.
- The same video and format cannot be queued twice.

*Threads and engine changes.* A transfer blocks its Python thread for as long as it runs, so lookups, listings and engine operations use a second thread of the same interpreter. The native bridge already takes the interpreter lock per call and keeps transport state per thread. Installing or rolling back an engine is refused while a job runs, and the post-update recheck waits. A paused job resumed on another engine still has to match its source identity.

*How a partial stream is resumed.* Next to each partial stream file (`.part`), the Python writer keeps a sidecar file holding its HTTP validator and a durable checkpoint. The checkpoint is fsynced every 10 MiB.
- A resumed request re-fetches the last 64 KiB and compares it with the bytes on disk.
- The request carries `If-Range` with the stored validator. If the reply is a full 200 instead of a range, or the validator or overlap differs, that stream restarts from zero.
- Bytes are reused only for the same itag, size and `lmt`. When `lmt` is missing, the stream gets a random identity, so its bytes are never reused.
- After a reboot, the stream is cut back to the durable checkpoint.
- Resume lists the video again and matches the same format. If both streams are complete and their hashes still match, the merge and publication run without network.

*Interruption versus cancellation.*
- Pause, process death, Android's time limit (`interrupt()`) and transient network, TLS, storage or engine failures keep the job.
- A user cancel is written to the journal before anything stops, so neither a later failure nor process death can revive the job. The job's data and its own pending entry are then deleted.

*Publication recovery.* Publication records each step in the journal: it is starting, the pending entry it created, and the verified hash.
- The history entry is keyed by the job ID and written before the journal record is deleted, so recovery can repeat that step without duplicating anything.
- On recovery, a committed entry goes to history and is never copied again. If MediaStore gives no answer, the publication stays recorded for the next start.
- The job's own pending entry is deleted, guarded by `IS_PENDING=1`.
- An entry created but not yet recorded is matched only by this app's pending rows in `Download/Downwind/` with the job's exact name, or its numbered variant, added after the job started.

### Saved files and History integrity

*Identity.* History records the MediaStore item of a saved file, its name, its size and the SHA-256 of what was published. Android keeps the item identity through renames and moves, gives it to a file moved onto the saved one, and keeps the old size column after an overwrite (measured on the Infinix, API 33). So the identity alone says neither "this is the file" nor "the file is where it was".

*Fingerprint.* The SHA-256 is the one [MediaPublisher](../app/src/main/java/me/ditom/downwind/storage/MediaPublisher.kt) computes from the staged file and checks against the pending copy before committing; it reaches History through the job record, also in recovery. It is an optional `sha256` key. **An entry without it is never deleted by the app**, and none is made later: hashing the file then would trust whatever is there.

*State* (`savedFileState`, [SavedFileRemoval](../app/src/main/java/me/ditom/downwind/storage/SavedFileRemoval.kt)). The row is read, then the file is opened.

| State | When | Card |
| --- | --- | --- |
| Available | Opens with the saved name, folder and size | Normal |
| Changed | Opens, but one of them differs | "Changed outside Downwind"; no Delete from device |
| Unavailable | No row, cannot be opened, or in the bin | "File unavailable"; never called deleted |
| Unknown | MediaStore gave no answer | What was known before stays |

It is checked when History changes, on returning to the app, and again at Open and Share. There is no observer for changes while History stays on screen; the tap-time and delete-time checks cover actions.

*Deletion* requires the Available conditions and the recorded SHA-256. The size is read from the opened file, not from the row; it is not compared for an entry recovery could not verify. The whole file is read off the main thread, only at deletion, never to draw History. The read is refused if the file's device, inode, size or modification time differ afterwards or on a second open, and the row is checked once more before the delete. The status-change time is not compared: Android's media storage moves it by itself after publication or a rename. A change between the last check and the delete itself cannot be excluded, and where Android asks for consent (not reachable with today's permissions, as far as known) it deletes without another check.

*Redownload.* Starting one from a "File deleted" entry records the new job's id on that entry (`redownload`), once the job is queued and only for the same source and format. When History writes the entry of that job, and source, format and SHA-256 are equal, it removes the old entry and logs `REPLACED`. The new entry is written first, so an interrupted publication, completed by recovery, can leave both entries but never neither. A failed or cancelled job writes nothing.

*Bit-exact muxing.* FFmpeg runs with `-fflags +bitexact`. Without it the Matroska and Ogg muxers write random identifiers, so no WebM or Opus redownload could ever match ([device test](../app/src/androidTest/java/me/ditom/downwind/MediaPostprocessingDeviceTest.kt)). The same source streams now give the same file; if YouTube serves a different encoding, the SHA-256 differs and both entries stay.

*Event log.* `history/events.log` in `noBackupFilesDir` records when entries were added and why they left (times and random entry ids only), trimmed to the latest 2,000 lines. An entry that was added, never removed and is gone counts as unexplained ([DEF-01](BACKLOG.md#def--unresolved-defects)). Unreadable entry files are kept, hidden and counted. Writing the log is best effort and never blocks a removal.

*Cleanup.* Kept partial data expires 7 days after the job's last state change, checked at app start; the job stays in the list. Removing a history entry never touches the saved file. [DownloadJournal](../app/src/main/java/me/ditom/downwind/download/DownloadJournal.kt) · [RetainedJob](../app/src/main/java/me/ditom/downwind/download/RetainedJob.kt)

## Engine packaging and updates

The downloader is the `release` build type (since 1.2E.26): ARM64 only, app-wide R8, the engine from the shared `src/engine` source set, UI and manifest from `src/release`, and no probes, fixtures or diagnostic evaluator modes. `internal` is the same build signed with the local debug key for test devices. The debug build carries the same engine beside the probes for device tests. R8 cannot see calls from native code, so the JNI callbacks need [keep rules](../app/src/main/keepRules/rules.keep) and a [check of the built APK](RELEASE_ENGINE.md#r8-and-jni). It uses one Python dispatcher for the pinned CPython, yt-dlp and EJS adapter, and evaluates challenges in AndroidX JavaScriptSandbox, the installed WebView's isolated V8 process ([runtime](JAVASCRIPT_SANDBOX.md)). It packages no JavaScript engine. A device without a capable WebView is refused before any network request. The debug build keeps the former isolated V8 worker and QuickJS-NG as references behind the same `ChallengeRuntime` interface. The Python fixtures and diagnostic entry stay separate from the shared extraction script. The launcher accepts a single-video link and submits the canonical watch URL for its ID. Typed plans carry signed media addresses in memory for one attempt and use the existing coordinator, verified HTTPS transport, FFmpeg/FFprobe and publisher. The picker offers H.264 or AV1 video with AAC in MP4, VP9 video with Opus in WebM, and AAC or Opus audio on its own, always by stream copy ([formats](DOWNLOAD_CAPABILITIES.md#what-can-be-downloaded)). Sources need an approved itag, an exact size and the expected codec and container.

The downloader's transport feeds sequential 10 MiB ranges to the existing staged file writer. It checks the exact range, body length and object total before delivering bytes. A continuation uses the same signed URL, an unchanged strong ETag or a sufficiently old, matching Last-Modified date, and the corresponding If-Range condition. It rejects changed or missing validators on continuation and inconsistent responses. It follows at most three redirects per request, to absolute HTTPS targets only, and every hop repeats URL validation, the per-itag `googlevideo.com` policy, public DNS, peer and TLS checks; metadata requests still refuse redirects. Up to four transient retries per stream start at the next byte and share the existing cancellation and transfer deadline. A small file can still complete with a single validated whole-object response. [HTTP validators and If-Range](https://www.rfc-editor.org/rfc/rfc9110.html#section-13.1.5)

A job caps its combined inputs at 4 GiB. The output budget derives from input size plus muxing headroom. Before staging, Android checks free space for the remaining download, the merged file and its publication copy with a 64 MiB reserve. Source deadlines scale with expected bytes and cap at two hours per stream. The processing and publication allowances grow with size ([limits](DOWNLOAD_CAPABILITIES.md#limits)). Staging remains private until commit. Partial bytes are kept only for a resumable interruption and are discarded on terminal failure or cancellation. The free-space check subtracts bytes already kept.

The ordinary debug launcher uses the standard source set. The ordinary debug probe retains its existing QuickJS-NG configuration and live approval lock. Before publishing, review distribution obligations and the [open release blockers](RELEASE_ENGINE.md#open-blockers). The host admits a player either from a bounded catalog authenticated by the installed APK or when the source is the active engine's solver program, registered by hash before any network request, followed by one strictly formatted data argument. The player must also be one that the job received from YouTube. Anything else fails closed. The reviewed records remain as the exact-match case and need no routine additions. [Admission and updates](ENGINE_UPDATES.md)

The same build can install a newer official yt-dlp release, which carries its EJS scripts. The app verifies the upstream OpenPGP signature with a pinned key, the digest, the version and an offline check that solves known challenges in the sandbox before an atomic switch. It repeats that check after a WebView or app update and falls back to the previous or bundled engine. CPython, FFmpeg and OpenSSL still change only with the APK; V8 changes with WebView. The catalog capture procedure stays available for recording a known-answer review. [Capture and fingerprint tool](../tools/diagnostics/reference_player_profile.py) · [Review procedure](REFERENCE_EXTRACTION.md#review-and-known-answers-after-capture)

**Packaging rules.** Pin each engine, record its source and apply the [verification rules](../AGENTS.md#engineering) before packaging it. A run from an ADB shell does not prove that the same path works in the app sandbox. Include alignment and page size when choosing native builds. [16 KB support](https://developer.android.com/guide/practices/page-sizes)

**App updates (not implemented).** Whole-app updates go through signed APKs with a matching signing identity and Android's confirmation, using release metadata and APKs without embedded credentials. [Android app signing](https://developer.android.com/studio/publish/app-signing)
