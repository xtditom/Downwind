# Multi-stream download coordination

Phase 1.2F.2 started from clean `main` at `b5b6cc6`. The owner confirmed playback of both [Phase 1.2F.1 demonstrations](MEDIA_POSTPROCESSING.md). This milestone joins the existing `ProgressiveTransfer`, `MediaPostprocessor` and `MediaPublisher` in `DownloadCoordinator`.

| Typed plan | Source roles | Final artifact |
| --- | --- | --- |
| `Progressive` | Combined H.264 and AAC | Verified MP4, published directly |
| `Merge` | H.264 video-only, then AAC audio-only | MP4 after stream-copy merge |
| `SaveAudio` | AAC audio-only | Verified M4A bytes if already compatible, otherwise a stream-copy remux to M4A |
| `ExtractAudio` | Combined H.264 and AAC | AAC stream copied into M4A |

The new plans receive sources from the trusted adapter. The existing direct HTTPS path keeps its endpoint approval and legacy staging contract. The offline adapter allows exact fixture URLs only and hands each response through the existing yt-dlp `HttpFD` staging and FFprobe validation path. FFprobe checks packets and codecs, reports the container's major brand for M4A passthrough, and Kotlin checks the requested role and expected byte count. The original video and tone files are unchanged. The fixture generator creates `combined.mp4` and `aac.mp4` from the same encoded streams using stream copy. [Fixture generator](../tools/native-probe/New-MediaFixtures.ps1) · [Direct HTTPS path](END_TO_END_DOWNLOAD.md)

## Coordination and ownership

One admitted job owns one cancellation handle and a shared monotonic deadline with a maximum of 30 seconds. Preparation and each sequential transfer and validation consume that budget. Processing and publication check the same deadline, and individual component limits still apply. State transitions identify the current stream and its progress, then processing and publication separately. Transfer progress reports actual bytes per stream. Aggregate bytes are cumulative and its total stays indeterminate until every stream size is trusted or is known from completed staging. Publication progress counts final output bytes separately.

The 32 MiB per-source, 64 MiB processed-output and 30-second job bounds remain prototype policies. The deadline is cooperative at adapter, native-runner and provider checkpoints. An in-flight platform call or teardown can finish after its deadline. Publication honors a commit once the provider update has started.

The coordinator closes owned inputs after processing or recoverable failure. A directly publishable staged artifact transfers to the final publication step. A confirmed MediaStore commit takes precedence over a late cancel or deadline and returns a saved outcome. A failure with an unconfirmed pending-row cleanup preserves its URI for reconciliation. If native termination cannot be confirmed, the coordinator reports that outcome, leaves the inputs and work directory in place, and declines more jobs on that instance. [MediaStore commit and cleanup](MEDIA_PUBLICATION.md#storage-and-ownership)

## Physical device results

The Infinix X6837 (Android 13 / API 33, ARM64, 4 KB pages) ran the actual offline adapter, FFprobe, processing and MediaStore paths. Every verified output was one second long and readable through its committed content URI after private staging cleanup.

| Operation | Transferred bytes | Published bytes | Job time in the successful run |
| --- | ---: | ---: | ---: |
| Merge separate streams, known lengths | 15,063 video + 9,334 audio | 24,289 MP4 | 236 ms |
| Merge separate streams, no audio response length | 15,063 video + 9,334 audio | 24,289 MP4 | 205 ms |
| Save verified M4A | 9,334 audio | 9,334 M4A | 75 ms |
| Remux AAC-only MP4 | 9,354 audio | 9,335 M4A | 160 ms |
| Extract AAC from combined MP4 | 24,288 combined | 9,335 M4A | 157 ms |
| Save combined progressive MP4 | 24,288 combined | 24,288 MP4 | 86 ms |

With trusted source sizes, the monotonic aggregate reached 24,397 of 24,397 B. The second run withheld the audio length and kept the aggregate total indeterminate until the audio file passed staging validation. Device `MediaExtractor` matched the source hashes of all 12 H.264 and 47 AAC access units exposed through its timeline. Device `MediaCodec` decoded the same 48,128 mono PCM samples at 48 kHz with **−21.09 dBFS RMS** and peak magnitude 4,304 of 32,768. The direct M4A and progressive MP4 also matched their source files byte-for-byte. Generation of the two extra fixtures and all required postprocessing used stream copy. The test observed four FFmpeg launches for six successes, including two merge runs. `SaveAudio` on M4A and combined progressive publication skipped FFmpeg.

## Failure and cleanup evidence

| Boundary | Observed result |
| --- | --- |
| First and second transfer | The adapter returned a deliberately short response in each case. `INTERRUPTED` identified the correct role. The first source was present when the second started, then discarded on failure. A mismatched audio-only request also failed validation. |
| Cancellation and admission | Cancellation before the second transfer skipped its adapter call. Cancellation after its first real progress update cleaned both inputs. A concurrent request was rejected as `Busy`. |
| Overall deadline | With an injected clock, the first transfer consumed 4,900 ms of a 5,000 ms budget and the second stopped at 5,000 ms despite its longer individual limit. A separate expiry during MediaStore copy returned the typed publication deadline and removed the pending row. These cases use actual transfer and provider calls with simulated time. |
| Processing | Cancellation after actual FFmpeg progress confirmed child exit 255 before cleaning both inputs. An injected output-path collision produced FFmpeg stderr and a processing failure despite exit 0. A simulated unconfirmed process exit retained both inputs and the work directory, set the cleanup flag and prevented further admission on that coordinator. The test reclaimed those files after verifying retention because the child was a fake process. |
| MediaStore and recovery | A simulated write-open failure and an actual copy cancellation both removed the pending row. The cancelled copy was hidden from the visible-only query. A subsequent merge saved successfully. Cancelling after its result left the committed URI readable. |

## Build, packaging and Git

Offline Gradle `assembleDebug`, `assembleDebugAndroidTest` and all eight JVM tests passed. The four multi-stream Android tests and seven existing offline regressions passed on the Infinix. The first instrumentation run waited for the locked device to return to the foreground. Recorded job times exclude that wait. Only local fixtures were selected. The test suite removed its published rows and test files. ADB confirmed an empty cache, no FFmpeg or FFprobe child, and byte-identical checksums for the four existing Downloads files.

The installed ordinary ARM64 debug APK matched local SHA-256 `c3f9cb4fe7abed11d5b2d96c6a5e101f8e4fc1b27ce1cbc323daa96cd555d810`. It measured **58,845,348 B**, up 79,124 B from Phase 1.2F.1, with a **78,123 KiB** installed package directory and **73,262 KiB** private app data. Static 16 KB APK alignment passed. All 86 native files, the manifest, the bundled wheel archive, and the metadata approval asset match the prior ordinary APK byte-for-byte. Allocation diagnostics are disabled and the packaged live YouTube approval flag is false. The build reused the verified native engines.

The working tree changes cover the plan, coordinator and deadline, the existing transfer, postprocessing and publication adapters, fixture assets and their preparation scripts, JVM and instrumentation tests, and this report, `STATUS.md` and `ROADMAP.md`. All changes are unstaged at `b5b6cc6`.

Production source discovery and selection, live multi-stream transfer, interrupted-process recovery, API 29 device coverage, actual 16 KB operation and release qualification remain open. The runtime and live YouTube approval gates are unchanged. [Roadmap](ROADMAP.md)
