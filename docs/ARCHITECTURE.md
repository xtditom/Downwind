# Proposed architecture

Keep one Gradle module, `:app`. Start with Kotlin packages inside it. Package boundaries are enough to keep the code understandable while the app is small.

| Area | Responsibility |
| --- | --- |
| UI | Compose renders the screen and observes state from a screen ViewModel. User actions such as start and cancel go to the download coordinator. |
| Download management | Validate requests for the supported source. Own the queue and run one job at a time, dispatch work off the UI thread, translate events into user-visible states and coordinate cancellation, file publication and cleanup. |
| Engine management | Initialize the bundled stack on first use. Own version and capability checks, execution, engine-specific output parsing and the stop mechanism. Expose progress, results and failures to the coordinator. |
| Storage | Own private job directories, safe filenames, final export and cleanup. Keep Android storage APIs out of the engine integration. |

Use simple constructor wiring for these components. Introduce persistent job state only once the product needs it. Start the proof of concept without a background service. Before promising that downloads survive leaving the app or process termination, test the chosen Android background mechanism, notifications and recovery behavior across supported versions. [Android data transfer options](https://developer.android.com/develop/background-work/background-tasks/data-transfer-options)

## Download flow and files

The UI sends a request to the coordinator. The coordinator claims the active job and gives the engine a private working directory. The engine reports progress and writes its result locally. The coordinator asks storage to publish the finished file and then reports success. Use an unknown-progress state when the engine cannot provide a reliable percentage. Keep cancellation and failure distinct, and define cancellation behavior at the point where the finished file becomes visible.

Treat URLs and titles as untrusted input. Validate URL schemes and supported hosts, pass structured arguments if using a subprocess, and construct file paths within the job directory. Terminate engine work before deleting its files. Handle interrupted publication and stale temporary files without removing user exports.

Output goes to Downloads/Downwind through `MediaStore.Downloads`. The publisher uses a pending entry during copy and verification, then commits it. Cancellation before commit cleans up the pending entry. The app grants temporary read access to the published URI when the user taps Open file. The screen keeps the URL in memory. The running job belongs to the process-wide download manager: a `dataSync` foreground service with a partial wake lock keeps it running while the app is hidden or the screen is off, shows progress, Pause and Cancel in a notification and posts each job's result. Closing the screen does not cancel a download. Vendor app freezers can still pause it (see the Phase 1.2E.23 evidence). [Android shared media storage](https://developer.android.com/training/data-storage/shared/media)

## Queue, history and recovery

*Ownership (since 1.2E.28).* [DownloadManager](../app/src/main/java/me/ditom/downwind/download/DownloadManager.kt) is the process-wide owner of the queue and history. It lives on the main thread, runs one job at a time and reaches the engine through a `JobRunner`, so tests drive the real queue with fixtures. Plain property files are enough for 50 jobs and 500 history entries; no database was added.

*What is stored.* Each job has a journal in `noBackupFilesDir/jobs/<id>/`: a strictly parsed `job.properties` that is replaced atomically, plus one directory per stream.
- The journal holds the video ID, format, title, output name, queue position and time of the last state change.
- For each stream it holds the itag, exact size, a resource identity (the media URL's `lmt`) and, once complete, the SHA-256, duration and codecs.
- It also holds the state, any pending MediaStore entry and the verified output hash.
- Records written by the single-job builds are still read.
- Signed media URLs are never stored. A listing made for a job that starts at once is reused from memory for at most five minutes.

*States.* Queued, running, paused, interrupted, failed, cancelled, cancelling and publishing. A finished job leaves the journal for `noBackupFilesDir/history/<id>.properties`. Paused and interrupted jobs keep their data; failed and cancelled jobs keep none and can be retried from the start.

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
- On recovery, a committed entry goes to history and is never copied again.
- The job's own pending entry is deleted, guarded by `IS_PENDING=1`.
- An entry created but not yet recorded is matched only by this app's pending rows in `Download/Downwind/` with the job's exact name, or its numbered variant, added after the job started.

*Cleanup.* Kept partial data expires 7 days after the job's last state change, checked at app start; the job stays in the list. Removing a history entry never touches the saved file. [DownloadJournal](../app/src/main/java/me/ditom/downwind/download/DownloadJournal.kt) · [RetainedJob](../app/src/main/java/me/ditom/downwind/download/RetainedJob.kt)

## Engine packaging and updates

The downloader is the `release` build type (since 1.2E.26): ARM64 only, app-wide R8, the engine from the shared `src/engine` source set, UI and manifest from `src/release`, and no probes, fixtures or diagnostic evaluator modes. `internal` is the same build signed with the local debug key for test devices. The debug build carries the same engine beside the probes for device tests. R8 cannot see calls from native code, so the JNI callbacks need [keep rules](../app/src/main/keepRules/rules.keep) and a [check of the built APK](RELEASE_ENGINE.md#r8-and-jni). It uses one Python dispatcher for the pinned CPython, yt-dlp and EJS adapter, and evaluates challenges in AndroidX JavaScriptSandbox, the installed WebView's isolated V8 process ([runtime](JAVASCRIPT_SANDBOX.md)). It packages no JavaScript engine. A device without a capable WebView is refused before any network request. The debug build keeps the former isolated V8 worker and QuickJS-NG as references behind the same `ChallengeRuntime` interface. The Python fixtures and diagnostic entry stay separate from the shared extraction script. The launcher accepts a single-video link and submits the canonical watch URL for its ID. Typed plans carry signed media addresses in memory for one attempt and use the existing coordinator, verified HTTPS transport, FFmpeg/FFprobe and publisher. The picker offers H.264 or AV1 video with AAC in MP4, VP9 video with Opus in WebM, and AAC or Opus audio on its own, always by stream copy ([formats](DOWNLOAD_CAPABILITIES.md#what-can-be-downloaded)). Sources need an approved itag, an exact size and the expected codec and container.

The downloader's transport feeds sequential 10 MiB ranges to the existing staged file writer. It checks the exact range, body length and object total before delivering bytes. A continuation uses the same signed URL, an unchanged strong ETag or a sufficiently old, matching Last-Modified date, and the corresponding If-Range condition. It rejects changed or missing validators on continuation and inconsistent responses. It follows at most three redirects per request, to absolute HTTPS targets only, and every hop repeats URL validation, the per-itag `googlevideo.com` policy, public DNS, peer and TLS checks; metadata requests still refuse redirects. Up to four transient retries per stream start at the next byte and share the existing cancellation and transfer deadline. A small file can still complete with a single validated whole-object response. [HTTP validators and If-Range](https://www.rfc-editor.org/rfc/rfc9110.html#section-13.1.5)

A job caps its combined inputs at 4 GiB. The output budget derives from input size plus muxing headroom. Before staging, Android checks free space for the remaining download, the merged file and its publication copy with a 64 MiB reserve. Source deadlines scale with expected bytes and cap at two hours per stream. The processing and publication allowances grow with size ([limits](DOWNLOAD_CAPABILITIES.md#limits)). Staging remains private until commit. Partial bytes are kept only for a resumable interruption and are discarded on terminal failure or cancellation. The free-space check subtracts bytes already kept.

The ordinary debug launcher uses the standard source set. The ordinary debug probe retains its existing QuickJS-NG configuration and live approval lock. Before publishing, review distribution obligations and the [open release blockers](RELEASE_ENGINE.md#open-blockers). The host admits a player either from a bounded catalog authenticated by the installed APK or when the source is the active engine's solver program, registered by hash before any network request, followed by one strictly formatted data argument. The player must also be one that the job received from YouTube. Anything else fails closed. The reviewed records remain as the exact-match case and need no routine additions. [Admission and updates](ENGINE_UPDATES.md)

The same build can install a newer official yt-dlp release, which carries its EJS scripts. The app verifies the upstream OpenPGP signature with a pinned key, the digest, the version and an offline check that solves known challenges in the sandbox before an atomic switch. It repeats that check after a WebView or app update and falls back to the previous or bundled engine. CPython, FFmpeg and OpenSSL still change only with the APK; V8 changes with WebView. The catalog capture procedure stays available for recording a known-answer review. [Capture and fingerprint tool](../tools/diagnostics/reference_player_profile.py) · [Review procedure](REFERENCE_EXTRACTION.md#review-and-known-answers-after-capture)

- **First proof of concept.** Pin a compatible set of yt-dlp, Python, FFmpeg, FFprobe, a JavaScript runtime and EJS scripts. Keep EJS bundled. Record the source of each artifact and use the [verification rules](../AGENTS.md) before packaging it. Recheck licenses, build options and transitive components, then prove the stack in the app on the target device. [yt-dlp dependencies](https://github.com/yt-dlp/yt-dlp#dependencies) · [Upstream EJS guide](https://github.com/yt-dlp/yt-dlp/wiki/EJS) · [FFmpeg licensing](https://ffmpeg.org/legal.html)
- **Android execution.** Evaluate ways to ship executable code inside the APK and call it from the app. Android restricts direct execution from the app's writable home directory. A successful run from an ADB shell alone cannot verify the same path in the app sandbox. Include alignment and memory page size when choosing native builds. [Android 10 behavior changes](https://developer.android.com/about/versions/10/behavior-changes-10) · [16 KB support](https://developer.android.com/guide/practices/page-sizes)
- **Later updates.** Whole-app updates go through signed APKs, a matching signing identity and Android's confirmation UI. Access release metadata and APKs without embedding credentials. If Android permits independent engine updates, stage each pinned candidate and authenticate it before activation, for example through signed release metadata verified against a trusted key. Verify the digest and compatibility, activate between jobs and keep a known working version available for rollback. If authenticity cannot be established, keep using the working version. [Android app signing](https://developer.android.com/studio/publish/app-signing) · [Android guidance on dynamic code loading](https://developer.android.com/privacy-and-security/risks/dynamic-code-loading)
