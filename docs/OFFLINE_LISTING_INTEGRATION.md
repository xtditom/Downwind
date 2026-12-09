# Offline listing integration

Phase 1.2E.13 exercised metadata, format projection, selection, transfer, processing and MediaStore as one offline workflow. The local `main` and `origin/main` refs both pointed to `fbc751ae9caf0acdac9ad0e66719e883e5a6db4a`. The working tree already contained the Phase 1.2E.12 changes, which were preserved. Device coverage used the Infinix X6837 on Android 13 / API 33, ARM64 with 4 KiB pages.

The debug replay sends fixed watch, player and player-script responses through the pinned yt-dlp extractor, the existing metadata request validator and the isolated QuickJS evaluator using the standard anonymous client configuration. The real projection returned a combined H.264/AAC format, separate H.264 and AAC formats, and an Opus/WebM row. The Kotlin instrumentation adapter maps only selected fixture IDs with verified stream roles, compatible codecs and exact length to the existing local fixture URLs. The projected metadata contains no source URLs. A production source selection and authorization adapter remains a separate integration task.

| Selection | Observed plan and result | Published bytes | Job ms |
| --- | --- | ---: | ---: |
| Combined MP4, format 18 | `Progressive` with the combined MP4, byte-identical publication | 24,288 | 210 |
| Separate H.264 and AAC, formats 136 and 140 | `Merge` with sequential transfer, FFmpeg stream-copy merge and MP4 publication | 24,289 | 382 |
| AAC-only, format 140 | `SaveAudio` with M4A passthrough and byte-identical publication | 9,334 | 157 |
| Audio from combined MP4, format 18 | `ExtractAudio` with FFmpeg stream copy into M4A | 9,335 | 321 |

The offline transfer adapter supplies bundled files through the existing yt-dlp transfer path and FFprobe staging validation. The coordinator owns staged inputs, reports transfer progress separately from publication and invokes the existing FFmpeg and MediaStore implementations. Output checks use MediaExtractor for exact encoded access-unit equivalence, MediaCodec for the decoded audio sample count and levels, plus the container brand, stream durations, MIME type, readable content URI, visible-row state and private staging cleanup. [Media fixture provenance](MULTISTREAM_DOWNLOAD.md)

The unavailable SABR-only response and malformed player API JSON both yield zero selectable formats. In the malformed case, the watch fixture can still supply valid title and duration. A restricted player response stops at `player_access_denied`, and a disallowed metadata URL stops at `destination_denied`. The selection test rejects an absent ID and the Opus/WebM row for the existing MP4/AAC plans. A separate mismatched stream exercises validation at the coordinator boundary. All fixtures are local and deterministic. The live approval flag stays false, and this replay establishes the workflow from trusted metadata through publication. It leaves actual YouTube extraction and media endpoint authorization open.

Both replay cases passed on the device in 13.731 s. All five isolated jobs showed Binder death, pipe closure and matching Android process exits. Transfer progress for each plan was monotonic and ended at the sum of the selected source sizes. The merge reached 24,397 transferred bytes. All four published outputs had the expected tracks and approximately one-second duration. Android decoded 48,128 audio samples at 48 kHz with peak magnitude 4,304 and −21.09 dBFS RMS. Cancelling at the second stream cleaned staging and returned `Cancelled`. The off-fixture transfer returned `POLICY_DENIED` for the combined stream, and a combined file submitted as the audio-only leg returned `INVALID_MEDIA`. None of those three attempts published a row. The test removed its four saved rows and confirmed no remaining private staging files from the replay.

On the first run, two assertions expected a single cumulative counter across transfer and publication and a terminal error for malformed player API JSON. The coordinator maintains separate stage counters, and the extractor returned valid watch metadata with zero formats. The assertions were corrected and the instrumentation APK rebuilt. The replay, extractor and coordinator behavior were left as observed.

## Build and reproduction

The diagnostic ARM64 app APK was 58,847,101 B with 78,123 KiB of readable installed package files. It contains the previously verified QuickJS-NG accounting core and JNI shim from Phase 1.2E.12. V8 libraries are absent. Only the opt-in test APK includes the three preprocessing inputs. The ordinary app and original instrumentation APK also exclude these assets and V8. Static 16 KiB APK ZIP alignment passed. No full native build or change to media engine versions was needed.

```powershell
$env:GRADLE_USER_HOME = "$env:USERPROFILE/.gradle"
# Generate the three opt-in inputs as described in the EJS assessment.
.\gradlew.bat --no-daemon --offline -PdownwindEvaluatorDiagnostics=true :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest
$class = 'me.ditom.downwind.MultistreamDownloadDeviceTest'
$runner = 'me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner'
$methods = "$class#offlineListingSelectionTransfersAndPublishesVerifiedMedia,$class#offlineListingRejectsMalformedRestrictedAndDisallowedMetadata"
adb shell am instrument -w -r -e class $methods $runner
```

The recorded build reused the previously verified Phase 1.2E.12 `generated/pythonProbe` tree under `app/build/ejs-diagnostics/generated/` and added `-x :app:prepareDebugPythonProbe`. The local run under `.native-work/ejs-preprocessing-e13/` contains the APK audits, backup and restoration routine, instrumented cases, and process traces. Use the opt-in APK only for the diagnostic device run and reinstall the original packages with in-place updates.

## Handoff

Eight JVM tests and 11 established offline Android cases passed, with three opt-in cases skipped. Both original APKs and USB keep-awake `0` were restored and verified. Private data measured 73,262 KiB before and after. Both existing media exports retained their hashes and no evaluator worker remained.

The final restore encountered stalled Android streamed-install sessions. The stalled sessions were abandoned and both APKs restored with the SDK's non-streaming, non-incremental install path. The installed originals matched SHA-256 `c3f9cb4fe7abed11d5b2d96c6a5e101f8e4fc1b27ce1cbc323daa96cd555d810` and `7ff864ddcf4ea1fc1b76ccb302fd0be1032bbec54d351fcfd841038f6315ce80`.

Keep the offline replay as the contract test for a separately approved source-selection adapter. Resolve how a trusted, policy-validated media source becomes a typed plan while keeping the redacted display projection separate. Continue targeted parser and generator allocation research against the current limits before considering solver changes or another authorized listing. QuickJS-NG remains ordinary and the qualified V8 binary remains experimental. The mandatory alpha, optional beta and qualified stable release gates still apply. [EJS assessment](EJS_PREPROCESSING_ASSESSMENT.md) · [Release roadmap](ROADMAP.md#release-sequence)
