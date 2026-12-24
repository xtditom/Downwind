# Controlled live YouTube compatibility

## Post-Alpha refusals of public videos

December 22, 2026; owner-approved. Later the same day the owner reported that the three videos below still failed in the test copy built from `34da4bf`, with "This video is not available here. Private, age-restricted and live videos are not supported."

**Installed build.** Byte-identical (SHA-256) to the `internal` APK built from `34da4bf`, bundled engine yt-dlp 2026.11.23, the audio-track fix present. Infinix X6837, Wi-Fi without VPN, IPv4 only.

**The owner's session.** The app's own log lines had rotated out. The system event log showed nine sandbox starts in about four and a half minutes, four of them within 17 seconds: that many look-ups.

**Reproduction** through the same copy and its Check URL button, about two minutes apart, no download, four of eight approved look-ups used:

| Video | Formats extracted | Audio tracks / mark | Result | Time |
| --- | --- | --- | --- | --- |
| `QdL3iA5MfMA` (Short) | 68 | 9 / original | found | 11.2 s |
| `79u1ZBY8wQo` | 45 | 2 / original | found | 10.6 s |
| `J-DrOcZfI0U` | 127 | 20 / original | found | 23.3 s |
| `aqz-KE-bpKQ` (control) | 40 | 1 / none | found | 10.5 s |

**What it shows.** For a video that is not live, only the playability check gave that message, so YouTube answered the owner's look-ups with a status other than `OK` (or marked the video private or age-restricted, which these are not). Build, engine and videos were unchanged between the two sessions. **Which status it was, and why, is unknown**: the app discarded it. Temporary limiting after quick look-ups is the leading explanation and is not proven; the look-ups made from the same connection while testing earlier that day may have contributed. Four successes do not show reliability ([VG-42](BACKLOG.md#vg--verification-gaps)).

**App defects confirmed**, offline with made-up answers (and by reading the queue code): every refusal got the message for private and live videos; HTTP 429 asked the user to check the connection and a redirect suggested an engine update; the queue went on to the next job after a refusal, sending more requests; neither the status nor the refused request was recorded ([DEF-15](BACKLOG.md#def--unresolved-defects), [DEF-16](BACKLOG.md#def--unresolved-defects)). The behaviour that stops at a refusal is unchanged; [what a refusal is now](ARCHITECTURE.md#refusals-by-youtube).

**Verified with the fix** (same day, from the uncommitted tree):

- PC, offline: `check_listing_rules.py` passes 13 audio-track shapes and 20 refusal shapes; 19 of the latter failed before the change. 421 JVM tests, including the queue hold with two downloads; debug and release builds and lint; `check_release_apk.py`.
- Infinix, offline, in a separate throwaway copy: `HttpsTransferDeviceTest#offlineMetadataPolicyAndQualifiedFormats` (1 test) and `MultistreamDownloadDeviceTest` (6 tests) passed.
- Infinix, the test copy updated in place (empty Queue and History): with its network blocked, a link check ended `network_error`; after a restart, Support & Diagnostics and the report still showed it (`Last link check: NETWORK (network_error)`).
- **One live look-up, and it was refused**, so the check stopped there (one of four planned): the Short, at 14:32, ended `player_request_refused` at `watch.login_required` after 5.0 s. The screen showed "YouTube refused this request…", and after a restart the report showed `Last link check: REFUSED (watch.login_required)`.

**What preceded that refusal.** The development tools made no request to YouTube after 14:04. The system event log shows about seven sandbox starts between 14:13 and 14:23 (look-ups made in the test copy, results no longer in the log), and a found Short was on screen at about 14:27. The refusal came roughly ten minutes after that run. This fits temporary limiting and does not prove it; if it is limiting, "a few minutes" may be optimistic.

**What it adds.** The watch page itself demanded sign-in, so no player client was asked. That stop is Downwind's own check; whether a client would have answered is unknown ([DEC-28](BACKLOG.md#closed)). The queue hold and the later-success mark were not exercised on the phone.

**Afterwards (December 24).**

- **Owner observation:** the Short failed once and then succeeded on an immediate manual retry. The message and code of that failure were not noted, so it is not known to have been a refusal. It argues against assuming that a wait is always needed. Temporary rate limiting is **not** a confirmed cause, and [VG-42](BACKLOG.md#vg--verification-gaps) stays open.
- **The test copy's kept record**, read on the phone (no request made): `REFUSED (watch.login_required)`, more than a day old, with a later check working. Whether that is the failure the owner saw is not known.
- **Owner decisions:** keep stopping at an explicit sign-in demand (DEC-28); a refused Home link check also holds the queue (IMP-38).
- **Offline on the Infinix:** `ConcurrentDownloadsDeviceTest` gave the real queue a refused check while two fixture downloads ran and a third waited: both finished, the third stayed until Start queue. A throwaway copy built with a temporary, uncommitted stand-in for the listing script (no request for any link) went through the normal screens: a refused check showed the refusal message; after a forced stop, Support & Diagnostics and the report still showed `REFUSED (watch.login_required)`; a later successful check, and another forced stop, showed "A later check worked" and `; a later check worked`, and the link-check help topic no longer applied.

## Post-Alpha videos with several audio tracks

December 22, 2026; owner-approved. The owner reported that three videos which work in standard yt-dlp showed "This video has no formats supported by this build." in `26.0c.12-alpha.1`.

**Cause.** yt-dlp's extractor returns one row per audio track under the same itag. Standard yt-dlp tells them apart in a later step that Downwind skips, and `reference_pair` refused any itag that did not occur exactly once. Every audio row was dropped, and every choice needs audio. The pinned engine was not at fault.

**Live look-ups**, metadata only, from the development PC with the production script and pinned yt-dlp 2026.11.23, anonymous; no media, cookies or player JavaScript (the `n` value was removed from the unused addresses before extraction):

| Video | Audio tracks | Formats extracted | Video / audio streams accepted before the fix |
| --- | --- | --- | --- |
| `79u1ZBY8wQo` | Bangla (original), English | 45 | 22 / 0 |
| `J-DrOcZfI0U` | English (original) and 19 others | 127 | 22 / 0 |
| `QdL3iA5MfMA` (Short) | not seen | none | the watch page redirected; later refused by the playability check |

Every stream of the first two had an exact size and a direct address. In `79u1ZBY8wQo` both clients listed the original and the rows were not merged, so one track can appear twice; the reason is unknown. A second round was stopped after two requests because YouTube refused playability even for a video that had just listed, as [seen before](DOWNLOAD_CAPABILITIES.md#realme-c25s-qualification) after quick repeats.

**Fix** ([behaviour](DOWNLOAD_CAPABILITIES.md#what-can-be-downloaded)): one language per listing, chosen before the audio itags are matched; the first valid row of a track listed twice. Video rules, size, address and codec checks are unchanged. The listing log line now gives the number of languages and `original`, `default` or `none`.

**Verified on the PC**, offline: `tools/diagnostics/check_listing_rules.py` (13 shapes; all failed before the change).

**Verified on the Infinix X6837** (API 33), December 22, 2026, owner-approved, from the uncommitted tree in copies with their own application ID (`me.ditom.downwind.fixture`):
- Debug copy: `HttpsTransferDeviceTest#offlineMetadataPolicyAndQualifiedFormats` passed, including the new multi-track case.
- `internal` copy, bundled engine 2026.11.23, each link shared into the app and looked up with Check URL; no download was started:

| Video | Formats extracted | Audio tracks / mark | Choices offered | Time |
| --- | --- | --- | --- | --- |
| `79u1ZBY8wQo` | 45 | 2 / original | 39 | 13.3 s |
| `J-DrOcZfI0U` | 127 | 20 / original | 39 | 20.6 s |
| `QdL3iA5MfMA` (Short), third attempt | 68 | 9 / original | 30 | 12.3 s |
| `aqz-KE-bpKQ` (control) | 40 | 1 / none | 42, as before | 12.6 s |

The Short's first attempt ended `redirect_denied` after 5.2 s and its second `network_error` after 10.2 s ([VG-39](BACKLOG.md#vg--verification-gaps)). Its nine tracks put it under the same defect; the old build was not run on it here. On it, 1080p H.264 and VP9 were marked as maybe not playable while AV1 was not ([VG-40](BACKLOG.md#vg--verification-gaps)).

The phone's Downwind and test packages, the three files in `Download/Downwind` (SHA-256) and the stay-awake setting matched their earlier state afterwards; the test copies were uninstalled.

**Saved audio verified** (same day, owner-approved). Video: [`2jb6D2yhdis`](https://www.youtube.com/watch?v=2jb6D2yhdis), "How to evaluate your WebMCP tools", Chrome for Developers, 2:24. Permission: YouTube shows it as "Creative Commons Attribution license (reuse allowed)". In a fresh `internal` copy it listed 128 formats, 21 audio tracks and `original`; **144p · MP4** was downloaded through the app (`144p-aac-lc.mp4`, 2,825,289 B; H.264 256×144 and AAC-LC, 143.8 s; full decode on the PC passed).

The file's audio was compared with reference tracks fetched on the PC (itag 234, AAC-LC, from HLS; ADTS headers removed):

| Reference track | Identical audio packets | Decoded waveform correlation |
| --- | --- | --- |
| English (US), marked original | 6193 of 6193 | 1.0000 |
| Arabic | 2 of 6193 | 0.007 |
| German | 2 of 6193 | -0.001 |
| Spanish (US) | 2 of 6193 | 0.019 |

The saved file therefore holds the original track. The export and the copy were removed afterwards, the phone matched its earlier state again, and the downloaded media was deleted from the PC.

**Limits** ([VG-41](BACKLOG.md#vg--verification-gaps)): one video, one audio format (AAC-LC, itag 140). Its original is also YouTube's default, so this download does not tell the two marks apart; the offline check does. HE-AAC and Opus were not downloaded, and nobody listened to the file.

Also seen: standard yt-dlp 2026.12.12 on the PC got HTTP 403 for this video's direct audio addresses from its `visionos` client, so the references came from HLS. The app's own download succeeded. The cause was not investigated.

## Phase 1.2E.24 persistent download recovery

Started at `5449ca0`. Device: Infinix X6837, Android 13 / API 33, ARM64, 4 KiB pages, December 11, 2026. Not committed. The design is described in [Architecture](ARCHITECTURE.md#download-flow-and-files) and the release assessment in [Release engine](RELEASE_ENGINE.md).

### What changed

| Area | Change |
| --- | --- |
| Journal | New [DownloadJournal](../app/src/main/java/me/ditom/downwind/download/DownloadJournal.kt): one job directory in `noBackupFilesDir/jobs/`, strict atomic properties, no signed URLs, 7-day expiry, one retained job. The retention rules and the sticky user cancel live there. |
| Resumable streams | Ranged transfers write to `.part` with a `.state` sidecar (key `itag-lmt`, exact total, validator, fsynced checkpoint every 10 MiB, boot count). A continuation re-checks a 64 KiB overlap and sends `If-Range`. A full 200 reply or any mismatch restarts the stream from zero. A completed stream is reused only after its SHA-256 is re-hashed. [downwind_transfer.py](../tools/native-probe/downwind_transfer.py) |
| Job wiring | [RetainedJob](../app/src/main/java/me/ditom/downwind/download/RetainedJob.kt) records each stage. `MediaPublisher` reports starting, pending and verified steps. [MediaStorePublications](../app/src/main/java/me/ditom/downwind/storage/MediaStorePublications.kt) checks and removes only this job's entries. The service's Android time limit now interrupts instead of cancelling. |
| Internal UI | When the app reopens, it reports a kept job with **Resume** and **Discard**. A new download is blocked until one is chosen. Nothing resumes on its own. |

### Verification

| Check | Result |
| --- | --- |
| Host Python, yt-dlp stub | Passed: 6 resumable writer checks (same boot, other boot, changed validator/overlap, other key/size/malformed state, completed reuse, cancellation) and the continuation and offline HTTPS checks. |
| JVM unit tests | 28 passed, including 6 new journal tests. |
| `HttpsTransferDeviceTest#offlineTransportPolicy` | Passed in 24 s. The device's CPython ran the same resumable checks. |
| `DownloadRecoveryDeviceTest`, V8 debug build | 6 passed: interruption kept 4,000+ B and resume produced a file identical to a fresh run; user cancel during transfer and publication left no data or pending entry; a changed validator restarted the stream; an interrupted publication was removed and published once; a committed entry was reported without a second copy; an unrecorded pending entry was matched only by this job's name and time. |
| Process death (opt-in, two steps) | Killed during transfer (audio at 2,000 B or more), processing and publication (after the pending entry). Each recovered as `PROCESS_STOPPED` with no pending entry left and resumed to the same SHA-256 as a fresh run. |
| Regression | `MultistreamDownloadDeviceTest` (6), `BackgroundDownloadDeviceTest#notificationCancelStopsTheJobAndCleansUp`, `MediaPublicationDeviceTest` and `MediaPostprocessingDeviceTest` passed. Their opt-in demonstration cases were skipped. |
| Builds | `lintDebug` and `lintInternal` gave 0 errors and 19 warnings; the three new warnings in changed code were fixed. `assembleInternal` and `assembleRelease` passed. [16 KB static check](RELEASE_ENGINE.md#16-kb-page-size-static) passed. |

The first device run failed on two test-harness errors: a coordinator with a 30 s cap was given a 90 s job, and a row assertion counted the baseline export. Only the test was changed.

**Live, internal build, through the app.** The video was the approved `aqz-KE-bpKQ` at 720p AAC-LC.
1. The listing took about 16 s.
2. A temporary 256 KiB/s ingress limit was set and the download started. At about 70 s, with 17 MB shown, the app was force-stopped. The limit was then removed.
3. On reopen, the app showed "This download stopped when Downwind closed… Resume to continue." with Resume and Discard. The log showed `retained=true kept_bytes=18349952 phase_reason=PROCESS_STOPPED`.
4. Resume listed the video again with fresh URLs. The video stream logged `resume=continued`, `resumed_from=18349952`, 9 range requests, 76,472,680 B received, 0 retries and 0 redirects. The audio stream downloaded in full.

Result: saved, 105,397,360 B, about 27 s of job time. The SHA-256 `db360702…34a3` is identical to the Phase 1.2E.22 export. For this video, the validator and `lmt` held across a new listing.

### Limits

- The live check is one video, one interruption and the same boot. A reboot is covered only by the offline checkpoint tests. A changed source is restart-tested only offline.
- Android 14+ foreground-service time limits, other vendors and API 29 are unverified. Resume needs the same format to still be listed. Otherwise the job stays kept and the user can discard it.
- One retained job only. A new download is blocked until it is resumed or discarded.

### Restoration

- The original app and test APKs were reinstalled and verified by SHA-256 (`c3f9cb4f…d810`, `7ff864dd…ce80`).
- Notification permission was revoked. The original APK does not declare it, so the revoke ran under the internal build before the final reinstall.
- The ingress limit is back to -1. `stay_on_while_plugged_in` (0) and the screen timeout were unchanged.
- The app's `no_backup` holds only its two earlier entries, and test rows were removed.
- The new export `Downwind-aqz-KE-bpKQ-720p-aac-lc (3).mp4` was kept. Existing downloads were not touched.

## Phase 1.2E.23 application integration and background downloads

Started at `effa046`. Infinix X6837, Android 13 / API 33, ARM64, 4 KiB pages, December 10, 2026. Not committed.

### What changed

| Area | Change |
| --- | --- |
| Media redirects | The range downloader follows up to three HTTP 301/302/303/307/308 redirects per request. A target must be an absolute `https://` URL. Every hop repeats URL validation, the `googlevideo.com` `/videoplayback` and itag policy, public-only DNS, peer check, verified TLS, phase deadlines and cancellation. The same GET, Range and If-Range are sent. Relative, plaintext, other-host, other-itag, `s`/`range`/`pot`, credential, port, fragment, non-ASCII, missing or duplicated `Location` targets are refused before DNS; a fourth redirect fails and is not retried. Metadata requests still refuse every redirect. [downwind_https.py](../tools/native-probe/downwind_https.py) · [downwind_media.py](../tools/native-probe/downwind_media.py) |
| Internal build | New `internal` build type: `.\gradlew.bat :app:assembleInternal`. Non-debuggable, signed with the local debug key, versionName `1.0-internal`, application ID unchanged. It contains the engine, the updater and the internal launcher only. The opt-in `-PdownwindInternalDownloader` flag is retired. |
| Separation | Engine sources and scripts moved from `src/debug` and `src/internal` to a shared [src/engine](../app/src/engine) set used by debug and internal. The JNI holder is now `engine.PythonRuntime`; `probe.PythonProbe` keeps its probe API and delegates. The production transfer entry `downwind_media.py` serves only listed range downloads; debug scenarios moved behind it into `downwind_transfer_fixture.py`, which the internal build does not package. A non-debuggable build's isolated evaluator admits only the two live V8 modes, with no fixtures or tracing. |
| Background | A process-wide controller owns the single job, so it outlives the activity. A `dataSync` foreground service shows stage, bytes and determinate progress where known, with a Cancel action, plus a result notification that opens the saved file. It holds a partial wake lock, stops itself when the job ends and is not sticky. The screen asks for notification permission before a download; the download runs whatever the answer. Closing the screen no longer cancels a download. |

### Internal APK contents

The internal APK has no probe activity, isolation probe service, probe scripts, TLS/JavaScript/media/V8 fixtures, QuickJS CLI, probe child or isolation library, controlled or fixture transfer modules, and no CPython `test`, `idlelib`, `turtledemo` or `tkinter` packages (34 MB extracted). Components: `MainActivity`, `DownloadService`, `IsolatedEvaluatorService`. Permissions: INTERNET, FOREGROUND_SERVICE, FOREGROUND_SERVICE_DATA_SYNC, POST_NOTIFICATIONS, WAKE_LOCK. Native: CPython, OpenSSL, FFmpeg/FFprobe, QuickJS-NG evaluator, XT-VM build #10 `libnode.so` and its JNI bridge. Some file names keep their history (`libdownwind_python_probe.so`, `libdownwind_v8_device_probe.so`, `python-probe/` assets, the `probe` package of the evaluator classes) because native symbols and verified build steps bind them.

| ARM64 APK | Bytes |
| --- | --- |
| Internal (`app-internal.apk`) | 74,659,993 |
| Ordinary debug | 59,034,950 |
| V8 debug (probe build) | 99,807,407 |
| Release, unsigned | 1,576,585 |

Installed internal code directory: 195,011 KiB as reported by `du` (the `oat` directory was unreadable to the shell). App data, including the extracted Python runtime, was not measured.

### Verification

- 17 offline transport checks passed in the device's embedded CPython 3.14 (3 new redirect tests: valid redirects for all five statuses, the three-hop limit, 20 unsafe or malformed targets, private DNS on a permitted name, cancellation between hops and TLS failure on a hop). The same tests passed on the host with a yt-dlp stub.
- Device regression on the V8 debug build: 10 passed: multistream (6), recovery (2), offline metadata policy and transport policy.
- `BackgroundDownloadDeviceTest.notificationCancelStopsTheJobAndCleansUp` passed: determinate progress in the notification, Cancel from the notification action, cancelled result, service stopped, no published row and no staging left.
- JVM unit tests (22), `lintDebug`, `lintInternal` (no new findings) and the release build passed.
- **Live, internal build, through the app:** `aqz-KE-bpKQ` listed in 13.1 s with 720p offered. A 720p download started with a visible activity. The service was in the foreground with its progress notification. Home was pressed at 4 s and the screen turned off at 16 s. The job kept going for about 24 s with the screen off, through both streams, the merge and publication: Saved, 105,397,360 B in 40.0 s, SHA-256 identical to the Phase 1.2E.22 export. The result notification was posted. The vendor freezer froze the app 44 s after the job and service ended, not before.
- No redirect occurred in the live run (`redirects=0`). Redirect handling is verified offline only.

### Limits and open items

- **Vendor freezer.** With the screen off, the Infinix `Hiber` freezer froze the *instrumented* test process about 4 s in, although the foreground service and wake lock were active. The test then hangs, so the screen-off device test is opt-in (`-e backgroundScreenOff true`). This was seen only under instrumentation: the internal build was not frozen during any of the three observed jobs (below).
- A job does not survive process death or the Android 15+ data-sync time limit (the service cancels cleanly on `onTimeout`). Jobs are capped at about 32 minutes by existing deadlines.
- Other vendors and Android 14+ (foreground-service type rules) are unverified. So are jobs longer than about 7 minutes, a physically unplugged phone, network changes during a job and natural (not forced) deep Doze.

### Longer screen-off and forced-Doze runs

Added the same day with the same internal APK, on Wi-Fi. A temporary system ingress limit of 256 KiB/s (`ingress_rate_limit_bytes_per_second`) made the jobs long enough to observe, and `dumpsys battery unplug` made Android treat the USB-connected phone as on battery. Listings were fetched before the limit applied. Each download was started from the app with a visible screen, then Home was pressed and the screen turned off. Progress was sampled from the notification.

| | Screen off | Forced deep Doze |
| --- | --- | --- |
| Video, 720p AAC-LC | `aqz-KE-bpKQ` | `eRsGyueVLvQ` |
| Screen off / Doze | Off at 7 s | Off, `force-idle deep` at 11 s; `IDLE` in every later sample |
| Job time | 425 s | 297 s |
| Saved bytes (SHA-256 identical to the earlier export) | 105,397,360 | 73,564,448 |
| Range retries / redirects | 0 / 0 | 0 / 0 |
| Foreground service and wake lock during job | Held | Held |
| Freezer froze the app | 50 s after the job ended | 28 s after the job ended |

Progress advanced at the limited rate in every sample until publication. The service had stopped by the first sample after each save, and no download wake lock was held after the Doze run. No application failure occurred, so no vendor-specific workaround was added.

### Restoration

The owner's original app and test APKs were reinstalled and verified by SHA-256 (`c3f9cb4f…d810`, `7ff864dd…ce80`). Notification permission was revoked before restoring. `stay_on_while_plugged_in` (0), screen timeout and Doze state were unchanged. After the longer runs the ingress limit (-1), battery reporting, Doze state and the 64 KiB log buffer (raised briefly while setting up) were restored, and the app APK hash was verified again. The new exports `Downwind-aqz-KE-bpKQ-720p-aac-lc (1).mp4` and `(2).mp4` and `Downwind-eRsGyueVLvQ-720p-aac-lc (1).mp4` were retained in Downloads/Downwind; existing downloads were not touched.

## Phase 1.2E.22 general videos and recovery

Started at `b0d57a1`. Infinix X6837, Android 13 / API 33, ARM64, 4 KiB pages, internal debug build, driven through the app on December 10, 2026. The owner approved four videos in addition to the reference.

The internal build now accepts any single-video link (`watch`, `youtu.be`, `shorts`, mobile and music hosts). [YouTubeUrl](../app/src/engine/kotlin/me/ditom/downwind/engine/YouTubeUrl.kt) keeps only the video ID, and each job stays bound to that ID by the same request policy. Private, age-restricted, live and past-livestream videos are still refused.

| Video | Offered video heights | Downloaded and saved |
| --- | --- | --- |
| `FaX-uawBMJw` (reference) | 144, 360, 720, 1080 | 1080p, 32,782,331 B, byte-identical to the 1.2E.20 export |
| `aqz-KE-bpKQ` (Big Buck Bunny, 60 fps, 10:35) | 144–720 | 720p, 105,397,360 B in 35.7 s |
| `eRsGyueVLvQ` (Sintel, widescreen, 14:48) | 144–720 | 720p, 73,564,448 B in 26.9 s |
| `jNQXAC9IVRw` (Me at the zoo, 0:19) | 144–360 on 2026.12.06, 144–240 bundled | 240p, 744,361 B; HE-AAC, 117,349 B |
| `hCVBSsjjyUo` (widescreen, 4:47) | 144–720 | 720p, 55,122,103 B in 17.4 s on the second attempt |

The five new outputs passed a host FFmpeg decode of every track to the end. Playback in a device player was not repeated for them.

### Defects found and fixed

| Observed | Cause | Change |
| --- | --- | --- |
| Sintel and `hCVBSsjjyUo` offered audio only | Video was accepted only at exactly 144, 240, … 1080 pixels high | The itag alone fixes the quality tier |
| Any stream over 32 MiB failed at once with `INVALID_INPUT` | The download and merge guards never matched the build's own 96 MiB stream and 112 MiB input limits | Both limits are parameters; only the internal range download raises them |
| Listings sometimes timed out after about 6 s (twice, then reproduced as a DNS stall) | A 5 s request budget was too short; the likely cause is Android retrying a lost DNS query after about 5 s | 10 s per request, 45 s per listing. 12 consecutive listings then succeeded; the slowest first listing seen was 26.7 s |

From code review, not reproduced: a listing that fell back from a broken engine and succeeded still showed the updated engine as active. It now reports the fallback. Transfer failures now log their reason name.

### Open

- **Media redirects fail the download.** (Addressed in Phase 1.2E.23.) The first `hCVBSsjjyUo` attempt got HTTP 302 for its first video range and ended as "unexpected media response". A new listing and download succeeded. The range downloader rejects every redirect by design; following a bounded number of them, each checked against the same `googlevideo.com` rules, is the proposed fix and needs approval.
- Long or high-bitrate videos lose their larger qualities without saying why (1080p was not offered for Sintel or Big Buck Bunny).
- 60 fps (itags 298 and 299), VP9, AV1, Opus and alternate audio-track IDs are not offered. Multi-audio videos were not tried.
- Whether any of these jobs carried a live `sig` challenge was not recorded; it remains unverified.
- The test device froze the app process when no activity was visible (seen during instrumentation). A download that continues in the background is unverified.

Checks: 22 JVM tests, lint, the ordinary and internal debug builds and the release build passed. Device tests: 9 recovery, admission and multistream tests passed before the size-limit change (the network case passed in a separate earlier run), and 8 multistream and merge tests passed on the final code, with one opt-in demonstration skipped. Internal ARM64 debug APK 99,837,577 B, 220,887 KiB installed code; ordinary ARM64 debug APK 58,955,080 B; unsigned release APK 1,576,585 B.

The original app and test APKs were restored by hash, the downloaded engine was removed, and keep-awake, Wi-Fi and mobile data were returned to their earlier settings. The new exports were retained in `Downloads/Downwind`.

## Phase 1.2E.20 reviewed player catalog and HD qualification

Started at `5a95af4`. The initial approved host capture returned `98ec7f09-tv` with the existing player and executable digests. The Infinix X6837 received `b6fad11a-tv` and rejected its different executable digest before evaluation. The Phase 1.2E.17 trace also records `b6fad11a` for an earlier rejection. A fresh app session received `98ec7f09-tv` again and listed nine formats and ten download choices. This establishes coexistence of both revisions. The upstream selection rule is unknown.

Verified HTTPS retrieval and a subsequent run of the new capture tool reproduced the phone's exact `b6fad11a-tv` player and executable digests. The pinned parser-only review treated that player as data. It found no imports or Node module specifiers and no additions to tracked host call sites compared with the previous review. XT-VM's authenticated Node.js 24.24.0 reference verified its isolated UID, separate network namespace, IPv4 denial, inaccessible host file and read-only runtime. It generated two independent `n` answers for the exact executable using two previously reviewed test inputs in 3,006 ms wall time, with 254,972 KiB peak RSS. The isolated Android worker matched both answers. The catalog keeps both exact profiles and is independently verified in the app and worker. [Catalog and activation procedure](ARCHITECTURE.md#engine-packaging-and-updates)

The final internal launcher exported all three requested MP4s for the approved video on the Infinix X6837, Android 13 / API 33, ARM64 with 4 KiB pages. One listing stopped at the upstream playability check before player execution. The subsequent metadata-only diagnostic and launcher runs succeeded with the existing client and access policy. The specific upstream reason for the earlier denial was unavailable.

| Selected output | Video dimensions | Published MP4 | Encoded video packet bytes |
| --- | --- | ---: | ---: |
| 1080p + AAC-LC | 1920×1080 | 32,782,331 B | 29,061,487 B |
| 720p + AAC-LC | 1280×720 | 18,829,201 B | 15,109,855 B |
| 144p + AAC-LC | 256×144 | 5,111,115 B | 1,387,066 B |

All three contained H.264 and 44.1 kHz stereo AAC-LC, lasted 220.055510 s, played from **Open file** in AI Gallery, and passed a host FFmpeg decode of both tracks to EOF. Device and pulled hashes matched. The 144p MP4 also matched the Phase 1.2E.18 reference hash. Both HD video payloads exceeded 10 MiB before container overhead.

For the logged 1080p run, the app listed metadata in 18.938 s using `98ec7f09-tv`. It transferred 29,145,605 video bytes in three completed HTTP 206 ranges in 15.177 s at 1.92 MB/s, followed by 3,562,598 audio bytes in one range in 1.143 s at 3.12 MB/s. Continuations used the same Last-Modified validator. Four retries occurred before GET dispatch. The trace retained their count and the successful requests, so the reason for each earlier retry is unknown. Tap-to-save time, including inspection, merge and publication, was 18.241 s. The listing job sampled 329,400 KiB peak isolated worker RSS and 253,842 KiB main-process PSS at reply. The 720p and 144p per-leg timing samples aged out of the device log before retrieval.

Two JVM catalog tests and three focused Android tests passed, including the `b6fad11a-tv` answer comparison. Package verification reused V8 build #10. The internal ARM64 debug APK measured 99,744,368 B and 220,423 KiB installed. The ordinary ARM64 debug APK measured 58,893,515 B and the unsigned release APK measured 1,576,585 B. Both exclude the catalog, internal UI and V8. Device verification used the internal debug build.

The original app and test APKs were restored by hash. Private app data size, all 2,901 cached Python hashes, Wi-Fi, USB keep-awake and the four earlier downloads matched their baselines. All three new exports were retained and matched their verified hashes. The six launcher evaluator workers exited and cache staging was clear. Local evidence is in `.native-work/player-compatibility-e20/`.

## Phase 1.2E.19 bounded ranges and recovery

Started at `c156f52`. The internal launcher now projects eligible H.264 sources through 1080p with AAC-LC or HE-AAC and uses sequential 10 MiB ranges with exact framing and an unchanged resource validator across responses. It retries transient interruptions a maximum of four times per source, beginning at the next accepted byte. The existing small-object request shape and H.264/AAC FFmpeg pipeline remain available. [Limits and admission policy](ARCHITECTURE.md)

The live launcher test on the Infinix X6837 (Android 13 / API 33, ARM64, 4 KiB pages) submitted the approved reference URL. The first listing timed out before challenge evaluation. On validated Wi-Fi the retry reached the admission check and returned the unsupported player or challenge status. Only the V8 startup worker ran on each attempt, and both exited. No live media requests or exports occurred. The player pin was kept, so 720p, 1080p, the live small-file regression and CDN throughput remain unverified in this phase. A fresh authorized capture and review are needed to establish what changed.

With Wi-Fi disabled, the final Android test generated playable H.264 and AAC fixtures from bundled media. Its deterministic sockets served an 11,375,298-byte video over two ranges of up to 10 MiB each. The first connection ended after 12,345 bytes, and the second request resumed at that offset with the same validator. Three requests delivered the exact video SHA-256 with strictly increasing progress. A 6,679,435-byte AAC stream completed in one range with its exact bytes. The same staging and FFmpeg components merged the streams into an 18,167,227-byte MP4 and committed it through MediaStore. The encoded track digests matched their sources, Android decoded a video frame and non-silent AAC, and the test removed its temporary export. The 14 local transport cases took 3.730 s and the complete Android test took 22.562 s. These are fixture run times.

Nine JVM tests and nine focused Android regressions passed. The final internal ARM64 debug APK measured 99,735,653 B and 220,415 KiB installed. The ordinary ARM64 debug APK measured 58,888,455 B, and the unsigned engine-free release APK measured 1,576,585 B. Package inspection confirmed that both excluded the internal launcher and V8, and the release manifest excluded Internet permission. Device verification used the internal ARM64 debug build and the existing XT-VM build #10 artifact. Both original APKs were restored by hash. All 2,901 cached Python files and all four existing downloads matched their pre-test digests, and the app data size, Wi-Fi and USB keep-awake matched the baseline. Local evidence is in `.native-work/app-integration-e19/`.

## Phase 1.2E.18 internal launcher integration

Started at `ed98cba`. Build the internal launcher with `-PdownwindInternalDownloader=true`. The app uses the packaged XT-VM build #10 V8 library, the unchanged reviewed `98ec7f09-tv` executable and wrapper pin, and the existing isolated-worker controls. Only the approved reference URL is admitted through this entry point. The launcher test used taps and text input on the Infinix X6837 (Android 13 / API 33, ARM64, 4 KiB pages). The diagnostic ticket was absent.

The launcher rejected an unsupported URL and fetched real metadata for the reference. It displayed a duration of **3:40** and two supported options out of nine projected formats. Selecting AAC audio and switching back to 144p MP4 changed the active choice. The MP4 job showed byte progress and Cancel. Itag 160 transferred 1,471,181 B in 528 ms and itag 140 transferred 3,562,598 B in 1,101 ms. Both returned verified HTTP 206 over TLS 1.3. FFprobe accepted both legs, FFmpeg merged the streams and MediaStore saved `Download/Downwind/Downwind-FaX-uawBMJw.mp4`.

Open file played the new export in AI Gallery. FFprobe measured a 256×144 H.264 and 44.1 kHz stereo AAC MP4 of 5,111,115 B lasting 220.055510 s. Host FFmpeg decoded both tracks to the end. The device and pulled file had matching SHA-256 `25d96c1cc6387a30a022ce20a4413eca3e147283d2e831c0e117c6796624dcc7`. Both evaluator worker exits were logged, and there was no remaining staging directory or temporary metadata script. The live run exercised MP4 publication. Offline Android regressions covered the audio plan, cancellation and cleanup.

Nine JVM tests and nine focused Android tests passed. Debug lint completed with zero errors and 14 warnings, including a skipped AndroidX lifecycle lint registry. The internal ARM64 debug APK measured 99,720,753 B and 220,399 KiB installed package files. The ordinary ARM64 debug build measured 58,882,719 B. The unsigned, engine-free release APK measured 1,576,585 B with its existing AndroidX native libraries for four ABIs. APK inspection confirmed the ordinary and release builds exclude the internal path and V8, and the release manifest has no Internet permission. The rebuilt ordinary debug and unsigned release APKs were inspected without installing them.

Both original APKs were restored and verified by hash. The original ordinary ARM64 debug package measured 78,123 KiB installed. The five replaced generated Python cache assets were restored from the original APK and verified. The three earlier exports retained their digests, Wi-Fi and USB keep-awake returned to their starting settings, and the new MP4 was kept. Local test evidence is in `.native-work/app-integration-e18/`.

## Phase 1.2E.17 bounded V8 live integration

Started clean at `93dc94f`. The owner authorized live metadata and one download, merge and local publication for `FaX-uawBMJw`. The debug reference path requires the opt-in installed V8 library and an app-private one-use ticket for this exact URL. It uses the existing pinned Python, yt-dlp and EJS adapter, bounded V8 startup and the exact approved assembled digest as the player gate. The ordinary live gate stays locked. The reference transport allows four forwards at most, using the canonical watch query, two anonymous player profiles and one `tv` player fetch. It denies other requests and sends no media or manifest requests.

The offline transport checks passed for canonical watch construction, duplicate client denial, endpoint and player-variant denial, and the four-request cap. The debug APKs were built offline using the existing native binaries and passed static 16 KiB ZIP alignment. The live test first cancelled before dispatch and verified that this left the one-use ticket intact. The foreground attempt then consumed it.

On the Infinix X6837, API 33, ARM64, every request returned HTTP 200 over verified TLS 1.3. Both player profiles returned `OK`, each with eight raw direct URLs and zero signature ciphers or DRM-marked rows. These counts precede eligibility checks. Metadata elapsed time was 3,394 ms. The evaluator received one live EJS handoff, with the same player revision `98ec7f09-tv` and source length of 2,910,283 B as the reviewed workload. The assembled SHA-256 comparison failed before the player could run. The probe returned `evaluator_input_denied`. The differing bytes were not retained, so the cause of the mismatch remains unverified. No title, duration, resolution list or codec projection completed. Selection, download, merge, publication and playback were therefore outside the executed path.

V8 startup succeeded with the bounded profile and used 60 ms evaluation wall time. Binder death, both closed pipes and the matching ActivityManager exit were confirmed. The network thread exited and neither the ticket nor the temporary script remained. The opt-in ARM64 app APK measured 99,953,455 B and 220,627 KiB installed package files. Both original APK hashes matched after restoration. USB keep-awake returned to `0`, private app data measured 73,262 KiB before and after, and both existing export hashes matched. The focused instrumentation test failed at its metadata-completion assertion as expected for this observed outcome.

This initial attempt stopped at the whole-workload digest. The owner subsequently approved the data-only input path below.

### Phase 1.2E.17 data-only live listing and transfer

The live mode accepts one canonical `n` request with one to eight distinct quoted values. Values are limited to 128 ASCII alphanumeric, underscore, dot, tilde or hyphen characters. The main process and isolated worker independently hash all bytes outside that one array's contents against the reviewed player and EJS wrapper. The focused Android regression accepted changed `n` values and rejected executable changes, signature requests, escaping, injected syntax, duplicate or oversized inputs and output-mode changes. The fresh live payload passed this comparison before V8 loaded, confirming that its bytes outside the data region matched the reviewed capture. The earlier rejected payload was unavailable for byte comparison.

The live probe returned nine formats for *YourDynamicDashboard V2: The Ultimate Privacy-First New Tab Extension (2026 Walkthrough)*, duration **220 s**. Available resolutions were 144p, 360p, 720p and 1080p. The listing included H.264/MP4 and VP9/WebM video, AAC-LC and HE-AAC in M4A, and Opus/WebM audio. On the download attempt, all four metadata requests returned 200 over verified TLS 1.3, the live EJS worker completed in 4,818 ms evaluation wall time with 330,472 KiB peak RSS, and V8 reported zero machine-code events. Both startup and solve workers retired with Binder death, pipe closure and matching Android process exits.

The authorized merge test passed the two exact HTTPS sources in memory to the existing coordinator. It selected video-only H.264 itag 160 (1,471,181 B in the observed listing) and audio-only AAC-LC itag 140 (3,562,598 B). Focused offline checks passed for the CDN hostname and path, wrong or repeated itag, unauthorized query fields and the ordinary transfer's existing query denial. The live transfer uses the existing public-DNS, pinned-peer, TLS, response and size checks. The job returned `TransferFailed(DEADLINE, VIDEO_ONLY)` without a completed video leg. The trace does not place the expiry within DNS, connection, headers or body. The sequential coordinator did not reach audio transfer, FFmpeg merge, publication or playback. No new export was present and the staging cleanup check passed.

Both offline APK builds reused cached native engines. The final opt-in ARM64 debug APK measured 99,958,631 B and 220,631 KiB in readable installed package files. Both original APKs and both changed cached Python modules were restored by exact hash. USB keep-awake returned to `0`, private app data measured 73,262 KiB after restoration, both prior exports matched, and no evaluator worker remained. Local evidence is in `.native-work/live-reference-data-e17/` and `.native-work/live-reference-download-e17/`.

### Phase 1.2E.17 media transfer follow-up

Started clean at `78d3b84`. Each measured run selected itag 160 and received HTTP 200 over verified TLS with `video/mp4` and `Content-Length: 1471181`. Timing and byte counts are from the Infinix X6837 app path. TTFB and headers are relative to sending the GET. Average throughput includes connection setup.

| Limits used | DNS / TCP / TLS (ms) | TTFB / headers (ms) | Body received | Elapsed | Average | Result |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| 30 s overall, 5 s body idle | 3,075 / 8 / 23 | 64 / 66 | 294,912 B | 30,018 ms | 9,825 B/s | Overall deadline in body |
| 199.588 s video, 5 s body idle | 6 / 1,056 / 34 | 75 / 77 | 458,752 B | 40,605 ms | 11,298 B/s | Inactivity deadline in body |
| 199.588 s video, 30 s body idle | 5 / 475 / 789 | 3,385 / 3,388 | 442,368 B | 35,239 ms | 12,553 B/s | Incomplete body, `INTERRUPTED` |

The debug reference transfer gets 20 s plus the verified length at 8 KiB/s, bounded to 30–900 s per leg. The observed audio allowance was 454.888 s and the combined allowance was 684.476 s, including 30 s for merge and publication. The media body gets a fresh 30 s inactivity timer per read. DNS remains at 4 s and TCP, TLS, request write and headers at 5 s each. Ordinary callers retain their existing limits. Telemetry reports timing, framing and byte counts without recording media URLs. The last interruption occurred before both revised limits. Its upstream cause remains unknown. The measured CDN throughput gives no measurement of the owner's line speed.

The retry aimed at H.264 itag 134 stopped before transfer with `evaluator_input_denied`. The assembled EJS workload was 2,918,850 B, up 8,567 B from the last accepted workload. The maximum allowed variable challenge region is 1,054 B, so bytes outside that region changed. The pinned executable check prevented execution and the reference selection remains itag 160. Resuming the live test requires owner approval for a capture-only run and security review of the fresh executable before any pin update. Audio transfer, FFmpeg merge, publication and playback remain unverified.

Five focused JVM transfer tests and nine offline HTTPS checks passed. Android instrumentation compiled with the cached engines. The failed transfer runs closed their sockets and cleared staging. Both original APKs and three cached Python modules were restored by SHA-256. Private app data remained at 73,262 KiB, both prior exports matched, USB keep-awake returned to `0`, and no evaluator process remained. Sanitized run evidence is in `.native-work/live-reference-{timing,budget,idle,alt}-e17/`.

### Phase 1.2E.17 matched transfer comparison

Started clean at `82d49c5`. A four-request anonymous capture returned HTTP 200 for each request. The `98ec7f09-tv` player was byte-identical to the previous review. The reconstructed workload had two valid data-only `n` values, and the executable hash matched the existing pin. The pin stayed unchanged. The first Android retry stopped before metadata because the handset had no default network and DNS failed for YouTube and a control hostname. Reconnecting to the saved Wi-Fi restored resolution and the live extract passed.

| Same handset, Wi-Fi and formats | H.264 itag 160 | AAC-LC itag 140 |
| --- | --- | --- |
| Downwind full GET | 1,471,181 B in 117.443 s, 12,527 B/s, HTTP 200, media inspection passed | HTTP 302 in 140 ms, 0 B, stopped at response validation |
| Pinned standard yt-dlp in Termux, owner run | 1.40 MiB, 881.11 KiB/s, CLI elapsed 00:01 | 3.40 MiB, 1.38 MiB/s, CLI elapsed 00:02, M4A fixup completed |
| Downwind bounded range | 1,471,181 B in 419 ms, 3,509,893 B/s, HTTP 206 | 3,562,598 B in 1,004 ms, 3,550,018 B/s, HTTP 206 |

The earlier MDN control delivered 1,128,375 B in 4.010 s using Downwind's transport. The Termux comparison used the same video, player pin, client selection and format IDs, with separately acquired signed endpoints. The successful Termux transfer rules out a general handset or Wi-Fi throughput ceiling. Downwind's HTTP 302 rejection explains its audio failure. The pinned upstream `HttpFD` starts these YouTube formats with a 10 MiB HTTP range and permits retry and resume for short bodies. Downwind's previous single GET sent no `Range` and rejected redirects. [MDN transfer evidence](CORE_HTTPS_TRANSFER.md)

The debug reference path now matches the initial upstream range for expected objects up to 10 MiB. It validates HTTP 206 against the exact full-object `Content-Range` and `Content-Length`, or accepts a full HTTP 200 with the expected size. It sends one request and rejects redirects, unsolicited partial responses, inconsistent totals and incomplete bodies. The ordinary transfer keeps its full GET. Ten focused offline transport tests passed.

The ranged run verified TLS and peers for both legs. DNS/TCP/TLS took 6/10/14 ms for video and 5/4/9 ms for audio. TTFB and headers took 58/59 ms and 41/42 ms respectively. Both sockets closed and FFprobe accepted both legs. With the upstream request shape in place, the HTTP 302 did not recur and no redirect or retry was needed. The CDN's internal decision is unknown.

FFmpeg merged and MediaStore committed `Download/Downwind/Downwind-Reference-FaX-uawBMJw.mp4`, 5,111,115 B. The file had 256×144 H.264 video and 44.1 kHz stereo AAC, lasting 220.055510 s. Its SHA-256 was `25d96c1cc6387a30a022ce20a4413eca3e147283d2e831c0e117c6796624dcc7` on-device and after pulling for independent verification. Host FFmpeg decoded both tracks to EOF. The live instrumentation reached the saved-file assertion and cleared staging, then hit a fixture-oriented mono-only assertion during audio decoding. Two evaluator workers retired, confirmed by Binder death, pipe closure and Android process exits.

The playback verifier now decodes a bounded sample for the stereo reference while keeping existing mono fixture checks. The focused offline Android replay opened the existing MediaStore export and passed. It read both encoded tracks, decoded a video frame and decoded 352,800 PCM samples across both audio channels with a nonzero peak. Original app and test APKs matched their SHA-256 backups. Cached assets were restored from the original app APK, private app data returned to 73,262 KiB, both earlier exports matched, and the published file was retained. Wi-Fi and USB keep-awake returned to their initial settings. Local logs are in `.native-work/live-reference-wifi-e17/` and `.native-work/live-reference-range-e17/`.

## Historical Phase 1.2E.2 live result

Phase 1.2E.2 began from clean `main` at `ea1b1c4`. The owner approved one metadata and HTTPS format-listing operation for the prior reference video `FaX-uawBMJw` on the Infinix X6837 (Android 13 / API 33, ARM64, 4 KB pages). The direct HTTPS transfer and publication path was outside this test. [Compatibility reassessment](YOUTUBE_COMPATIBILITY_REASSESSMENT.md) · [Prior Termux reference](REFERENCE_EXTRACTION.md)

The temporary build reused the authenticated QuickJS-NG allocation diagnostic core and reproduced the previous 5-second CPU / 96 MiB shim. It kept the 6.5-second independent wall timer, 5-second bind budget, 7-second parent job budget, 30-second operation deadline, 512 KiB stack, and 8 MiB source and 256 KiB result ceilings. The existing pinned yt-dlp and bundled EJS ran with the compact result adapter, without the offline timing wrapper. The two evaluator libraries matched the Phase 1.2E.1 upper profile by SHA-256. The APK passed static 16 KB ZIP alignment. The manifest, bundled wheels and the other 84 native files matched the ordinary APK.

The ordinary live flag stayed false. Only the temporary probe could admit the approved video by consuming an app-private one-use ticket. The unarmed build returned the approval lock. Before arming, the device passed the isolated evaluator and resource suite, including a deliberate rejection at the 96 MiB heap ceiling, the small trusted CLI comparison, the separate isolation probe and the offline metadata and endpoint-policy checks. The temporary logger records numeric worker stages and projected format fields, without raw player source, challenge answers or media URLs.

## Single live result

The app stopped after **10,938 ms** with `evaluator_failed`. The isolated readiness job returned successfully. The extractor dispatched **one** actual EJS job and received `EVALUATION_ERROR` with **zero result bytes**. It entered the first HTTPS candidate, retained zero rows and stopped before final format projection. Eligible format count was unavailable, and the app returned no format IDs, codecs, resolutions, containers or sizes. The direct URL fields below are raw response counts and do not establish eligibility.

| Response | HTTP / playability | Formats / adaptive | Direct URLs | Signature / legacy cipher | HLS / DASH reference |
| --- | --- | ---: | ---: | ---: | --- |
| Web watch page | 200 / `OK` | 0 / 7 | 0 | 0 / 0 | No / No |
| `tv_samsung` player API | 200 / `OK` | 1 / 7 | 8 | 0 / 0 | No / No |
| `visionos` player API | 200 / `OK` | 0 / 8 | 8 | 0 / 0 | Yes / No |

The fourth response was the default `tv` player script, also HTTP 200. All four requests passed the existing policy and used verified TLS 1.3 with HTTP/1.1 ALPN. The same-video anonymous POSTs used the existing origin and visitor-header policy. The HLS reference was counted in the response and never opened. No access denial, unexpected destination, redirect, retry, remote component, fallback runtime or media request occurred.

## Worker evidence

The actual player job ran in PID `7559`, isolated UID `99349`. The source was **2,866,722 B**. JNI setup took 3 ms, pipe read 9 ms and UTF-8 validation 11 ms. `JS_Eval` returned after **4,196 ms wall time** and **4,350 ms of additional process CPU**. Cumulative CPU was 4,901 ms at the exception and 4,921 ms when the worker sent its result. Total job wall time including binding and teardown was 4,624 ms. The worker sent its result 4,241 ms after arming, with about 79 ms of CPU allowance and 2,259 ms on the independent wall timer remaining.

QuickJS recorded **four heap-ceiling rejections and zero underlying allocator failures** during `JS_Eval`. The first rejection was an 88-byte allocation at 100,663,230 B against the 100,663,296 B ceiling. Peak engine allocation was 100,663,286 B, 10 B below the ceiling. The account fell to 1,348,831 B after the call returned and 1,348,567 B at the final snapshot. Peak process RSS was 227,388 KiB and final worker PSS was 135,470 KiB. The main app separately sampled 260,848 KiB PSS. These are different measurements and do not establish a concurrent peak total.

The engine reported `exception_unknown_null` before result encoding. The allocation telemetry confirms a heap-ceiling failure in this live attempt. The exact EJS statement remains unknown. Source transport, CPU termination, an underlying allocator failure and an Android kill during evaluation were not the observed failure path. Android logged both workers as `ISOLATED NOT NEEDED` after unbind. ActivityManager recorded both deaths and the client confirmed pipe closure for both jobs. The network worker had returned. This outcome does not identify the sender of the earlier Phase 1.2C.6 `SIGKILL`. [Earlier live result](NETWORK_COMPATIBILITY.md#single-live-result)

## Engineering decision

The pinned isolated QuickJS stack remains useful as the small Android reference and the known-answer offline control. The actual reference listing exhausted the approved 96 MiB profile before producing output. The trace found no transport, output-encoding or cleanup defect that accounts for the failure. Keep the current product pipeline and ordinary evaluator defaults. The next approval should cover a bounded comparison against one authenticated Android V8-based runtime candidate in equivalent isolation. Node.js on the same Infinix through Termux is the prior functional reference for the EJS workload. An Android candidate still needs a verified build and runtime contract. Skip another ceiling ladder with the same QuickJS build.

| Approach | Trade-off and gate |
| --- | --- |
| Current isolated QuickJS-NG | Small, verified ARM64 evaluator with an established source-only interface, lifecycle and cleanup checks. Its live result fell short at the approved budget. Retain it as the comparison control and revisit a targeted integration correction if a trace demonstrates one. |
| One Android V8-based candidate | Use the same pinned EJS, result contract and parent networking policy. Establish provenance, reproducible Bionic ARM64 builds, API 29 and 16 KB support, APK and installed sizes, cold-start and evaluation CPU, whole-process memory, file and network denial, hard timeout, cancellation and pipe cleanup before deciding whether to adopt it. A Termux result does not qualify an app build. |
| Packaging patterns from existing Android tools | Use YTDLnis's independently versioned companion packages as a distribution reference, Seal as an example of consuming a wrapper from the UI, and youtubedl-android's installed-binary lifecycle as a packaging reference. Their different payloads and process permissions do not provide comparable APK sizes or establish Downwind's isolated boundary. A wrapper replacement alone would not identify or resolve the measured evaluator bottleneck. [Prior engine research](ENGINE_RESEARCH.md) · [Runtime security review](JS_SECURITY_REVIEW.md) |

## Restoration

The ordinary ARM64 debug APK was reinstalled and matched its local SHA-256. The metadata screen displayed the owner approval lock, the cached metadata script matched the checked-in source, and the one-use ticket and diagnostic APK were removed. The permanent evaluator remains at 3 CPU seconds and 64 MiB, with allocation diagnostics opt-in. Only the main app process remained, with an empty cache. The two existing Downloads files matched their earlier checksums. The ordinary APK measured 59,009,148 B and its installed directory 78,283 KiB. The temporary diagnostic measured 58,705,498 B and 77,987 KiB installed. These are APK-profile measurements, with no new runtime size estimate. One live operation occurred, with no media download, repeat or production code change.
