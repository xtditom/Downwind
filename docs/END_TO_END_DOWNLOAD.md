# First end-to-end download

Phase 1.2D.4 starts at `dc48840` on `main`. The foreground download coordinator joins the existing `ProgressiveTransfer` and `MediaPublisher`. Endpoint selection stays in the debug adapter. [Core staging](CORE_TRANSFER_FOUNDATION.md) · [HTTPS transport](CORE_HTTPS_TRANSFER.md) · [Media publication](MEDIA_PUBLICATION.md)

## Lifecycle

- An accepted job reserves the coordinator before work is scheduled. A concurrent start returns `Busy` without scheduling a job. The coordinator emits preparation, transfer, validation and publication updates, then releases the active slot and reports one terminal result. Transfer and copy progress come from measured bytes. The validation event occurs before digest and FFprobe work.
- One cancellation handle signals both the transfer and publication. Transfer failures and publication failures remain distinguishable. The coordinator owns every successfully staged source and closes it after publication, including after a failed or cancelled publication. A later try starts over. Failure to remove staging is reported separately from the saved or failed outcome.
- MediaStore owns the publication commit point. A file whose pending flag was cleared remains saved even if cancellation arrives afterward. Publication can also report a committed URI when provider metadata is unavailable. Pending-row cleanup remains the publisher's responsibility.
- The debug action and optional controlled instrumentation both use the same fixed MDN configuration and atomically create the same one-use marker in app-private `noBackupFilesDir` before preparing Python. This marker persists across a process restart and app update. A cancelled or failed accepted attempt that reaches the marker does not rearm the gate. Clearing app data removes the local marker. The older live instrumentation entry point now uses this same coordinator instead of a separate staging-only path.
- The debug panel displays the reference name, pending stage, progress, result and saved name. Closing the activity requests cancellation, and disposed screens discard later callbacks. A saved result can be opened through Android's view action with a temporary content URI read grant.

## Offline verification

Seven JVM tests and five Android instrumentation tests passed. The Infinix X6837 (Android 13 / API 33, ARM64, 4 KB pages) ran the coordinator with the local fixture and actual MediaStore operations. The test covered a short transfer before publication, transfer cancellation after progress, a rejected concurrent start, publication cancellation after 8,192 bytes, a simulated write-open failure, and successful recovery. The successful job emitted all four stages in order and returned one saved result. The committed file remained readable after late cancellation and private staging cleanup. Failed and cancelled jobs left neither private staging directories nor pending rows. Test publications were removed. The existing progressive transfer, HTTPS policy and MediaStore suites passed alongside the coordinator test.

## Single controlled request

On December 4, 2026, the same device ran the live job once through **Controlled Download and Save**. Before starting, the installed package hash and live YouTube approval lock were verified. The run made one GET with verified TLS 1.3, public DNS, matched connected peer and HTTP/1.1 ALPN. HTTP 200 returned `video/mp4` with a declared length of 1,128,375 bytes. The staged bytes matched the approved SHA-256. FFprobe accepted H.264 and AAC at 5,055 ms.

The job reported one saved result for `Download/Downwind/flower.mp4` at `content://media/external_primary/downloads/1000066732`. A separate MediaStore query returned `video/mp4`, `IS_PENDING=0` and 1,128,375 bytes. Reads through both the content URI and the shared file path after private staging cleanup matched the staged SHA-256 `0cd83d944a6ca7822b4a8306cecc60a36e859b041f6702c6a1ad9ead78924451`. The cache was empty. The Downloads directory contained only the new `flower.mp4` and the owner's existing `Downwind-Test.mp4`, whose checksum was unchanged. The panel displayed the saved result and **Open Saved File**, and the start button was disabled with the one-use marker present. Manual playback is left to the owner.

| Observation | Elapsed from start |
| --- | ---: |
| Preparation began | 5 ms |
| Transfer stage began | 3,329 ms |
| First downloaded bytes | 6,200 ms |
| Validation began | 8,181 ms |
| Publication began | 8,240 ms |
| Saved result after cleanup | 8,387 ms |

The transfer emitted 276 progress events, ending at 1,128,375 bytes. The HTTP transfer and socket close took 2,400 ms. SHA-256 took 2 ms, FFprobe took 54 ms, and publication with staging cleanup took 147 ms. Stage timings also include embedded Python startup and adapter overhead. Interruption, failure and cancellation were exercised offline. The live job completed on its first attempt.

The ordinary ARM64 debug APK measured 59,009,148 bytes, with a 78,283 KiB installed package directory and 73,226 KiB of private data. All 86 native files, the manifest, the wheel archive and the metadata gate asset matched the previous APK. Static 16 KB ZIP alignment passed. API 29, actual 16 KB runtime behavior, interrupted-process cleanup, release qualification and live YouTube compatibility remain open. The next owner review concerns YouTube compatibility under the existing isolation and resource controls.
