# Integrated media postprocessing

Phase 1.2F.1 started from clean `main` at `9ef8d44`. Downwind can stage and publish a local H.264 video-only MP4 plus an AAC audio-only file as a combined MP4, and extract an existing AAC track as M4A. The initial inputs use the MP4/M4A container family. The current direct HTTPS flow continues through the same transfer, coordinator and publication code.

## Operation and ownership

- `MediaPostprocessRequest.Merge` and `ExtractAudio` borrow regular app-private cache files. The caller keeps the inputs stable through the result callback. `MediaPostprocessor.stage` returns a typed failure or a verified `StagedMedia` that owns its own job directory. Closing it removes only that directory. The output has no dependency on the input files. Progressive staging uses the same ownership and cleanup contract.
- The component invokes installer-managed FFmpeg and FFprobe 8.1.4 directly, with fixed arguments and no shell. FFprobe uses the existing progressive validation rules for local MOV-family media, packet counts and duration, with additional stream role and output brand checks. FFmpeg maps only the intended streams, copies encoded packets, and removes source metadata and chapters. The configured muxers are MP4 and `ipod` (M4A). The bundled build has no network protocols, and inputs use only the `file` protocol with external data references disabled. [Verified native tools](FFMPEG_PROBE.md#verified-artifact) · [FFmpeg progress and file size options](https://ffmpeg.org/ffmpeg.html)
- A job allows up to 32 MiB per input and 64 MiB of verified output, with bounded child output and a 30-second operation deadline. FFmpeg's `-fs` bounds writes, and the final file is independently checked for size, streams and expected duration. The coordinator reports processing separately from publication. Processing progress uses FFmpeg's output media time, with an expected duration when known. It can stay indeterminate during validation or when no reliable timestamp is available.
- The coordinator admits up to its capacity of jobs (one in the ordinary tests, two in the app: [Concurrent downloads](ARCHITECTURE.md#concurrent-downloads)) and routes cancellation through processing and publication. On cancellation, timeout or a reader failure, the runner calls `destroyForcibly()` on a still-running child and allows up to two seconds for exit confirmation. A job whose child could not be reaped reports cleanup failure and retains its directory. The existing MediaStore pending-row copy, readback and commit point are the same for progressive and processed artifacts. Once committed, the published copy can outlive all private files. [Android process API](https://developer.android.com/reference/java/lang/Process) · [Publication contract](MEDIA_PUBLICATION.md#storage-and-ownership)

## Offline fixtures and verification

The tests reuse the locally generated one-second 96×64, 12 fps H.264 pattern and the mono 48 kHz AAC encoding of a 440 Hz tone. The existing [fixture generator](../tools/native-probe/New-MediaFixtures.ps1) creates both. The H.264 MP4 is 15,063 B, SHA-256 `2f511199976bad43d1e169f926adc66cd7b914c8bef22904bc0128ddeb7c0d73`. The AAC M4A is 9,334 B, SHA-256 `63e604e6ee64ce86a17d98514ecf88ad3495dc5acdf28a38c8bd3d891a04620a`. No external media was used.

The Infinix X6837 (Android 13 / API 33, ARM64, 4 KB pages) staged both outputs through the app and published them with the existing coordinator. Both content URIs were readable and decoded on-device after input and output staging cleanup. MediaStore reported the expected MIME types, `IS_PENDING=0` and `Download/Downwind/`. The two earlier Downloads files retained their original digests.

| Published file | On-device FFprobe and URI verification | Bytes | Processing / saved |
| --- | --- | ---: | ---: |
| `Downwind-Merge-Test.mp4` · `content://media/external_primary/downloads/1000066751` | MP4 (`isom`), H.264 video and AAC audio, 1.000 s | 24,289 | 114 / 193 ms |
| `Downwind-Audio-Test.m4a` · `content://media/external_primary/downloads/1000066750` | M4A (`M4A`), AAC audio only, 1.000 s | 9,335 | 87 / 154 ms |

Processing time includes the input and output FFprobe checks. Saved time includes publication and cleanup. The demo process measured 160,351 KiB PSS before and 157,014 KiB after the full test. These are app-process snapshots. Peak FFmpeg RSS and separate child CPU time were not measured.

- **Encoded streams.** Android `MediaExtractor` verified the same 12 H.264 and 47 AAC access units visible through its timeline. Host FFprobe independently checked every packet of the two published files pulled from the device. All 12 H.264 packet hashes and all 48 AAC packet hashes matched their sources in order, including the AAC priming packet. Both operations used stream copy.
- **Decoded audio.** Android `MediaCodec` decoded the source AAC and both published outputs to the same 48,128 mono PCM samples at 48 kHz, with peak magnitude 4,304 of 32,768 and RMS −21.09 dBFS. Container inspection and decoded signal levels are automated. Manual video playback and listening are the owner's check. [Android decoder API](https://developer.android.com/reference/android/media/MediaCodec)
- **Download copies.** The MP4 SHA-256 is `553cc24bc11b005d745ce646f26ccd60fd59ce7b34264ac66c4c1e2a8232c373`. The M4A SHA-256 is `f955b1da0ff9bd1be15902bc2afbdf9ca2248702735913c5149f44f1c7101b49`. From the phone's Files app, open **Downloads → Downwind** and select either file.

## Failures and lifecycle

| Case | Device evidence |
| --- | --- |
| Input and staging errors | Missing file, mismatched stream roles, missing AAC, malformed MP4 and an unavailable staging directory returned their typed failures. The supplied inputs stayed readable. |
| FFmpeg and output failures | An input deliberately made unavailable after validation caused FFmpeg exit 254. An output-path collision caused error output with exit 0 on this build. The component rejected both and removed their staging directories. An initial test incorrectly required a nonzero exit for the collision. The final tests cover stderr rejection and nonzero exit separately. |
| Cancellation and deadline | The instrumentation throttled FFmpeg and waited for actual progress before cancelling. A concurrent start returned `Busy`. Exit was confirmed in 157 ms from cancellation. A 1,000 ms deadline returned in 1,245 ms including cleanup. Both children reported exit 255 and were confirmed dead. These observations do not identify the signal. Neither attempt created a MediaStore row. |
| Publication failure and recovery | A simulated provider write-open error created a real pending row, which MediaStore removed before returning failure. A subsequent merge published successfully. The existing regression suite also verified partial-copy cancellation, duplicate handling and committed-file survival after late cancellation. Only the two verified demos were retained. The app cache was empty after testing. |

Offline Gradle `assembleDebug`, `assembleDebugAndroidTest` and all seven JVM tests passed. On the Infinix, seven offline instrumentation tests passed in 18.045 seconds, followed by the separate demo test and a focused lifecycle repeat. The direct HTTPS policy and end-to-end pipeline were exercised with local fixtures. No live request was in the test selection.

## Packaging and checkpoint

The installed ARM64 debug APK matched local SHA-256 `913e2a53ee051219a1a23d80f8d23df5e9a3526ee977c96cab6181fe91b1d0d4`. It measured **58,766,224 B**, compared with **59,009,148 B** at the prior checkpoint. The installed package directory measured **78,047 KiB** and private app data **73,226 KiB**. The build repackaged DEX files, so the total size difference is not a measure of the feature's code footprint. All 86 native files, the manifest and the wheel archive matched the prior APK. Static 16 KB ZIP alignment passed, and the packaged YouTube approval flag remains false.

Implementation changes cover `MediaPostprocessor`, `NativeMediaTools`, `MediaStaging`, `ProgressiveTransfer`, `MediaPublisher`, `DownloadCoordinator` and its existing debug status display. Device coverage adds `MediaPostprocessingDeviceTest` and `PostprocessedMediaEvidence` and updates the direct coordinator regression. Documentation updates include this report, `STATUS.md` and `ROADMAP.md`. All changes are unstaged at `9ef8d44`.

Production format selection, multi-stream transfer, interrupted-process recovery, manual playback, API 29 device behavior, real 16 KB operation and release packaging remain open. The Node build decision and live YouTube access retain their existing approval gates.
