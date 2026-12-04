# Android Downloads publication

Phase 1.2D.3 starts at `574ddd9` on `main`. `MediaPublisher` accepts a verified `TransferResult.Staged` and a display filename. It returns the published content URI, provider-assigned display name, MIME type and byte count, or a typed failure. It is independent of Python, networking and FFmpeg. Call it off the UI thread.

## Storage and ownership

- The default destination is `Download/Downwind/` on the primary shared volume through `MediaStore.Downloads`. The publisher validates one NFC-normalized filename, bounds its UTF-8 length, and rejects traversal, hidden names and unsupported extensions. The initial names use `.mp4` for video and `.m4a` for audio. The caller supplies a name matching the verified media kind. MediaStore makes the filename unique, and the publisher reads the final name after commit because it can differ from the pending row's name.
- The publisher inserts one new row with `IS_PENDING=1` and verifies that row before opening it for writing. The copy computes SHA-256 while streaming. The publisher closes the writer, reads the pending content back, and verifies both its length and SHA-256 before clearing `IS_PENDING`. Publication uses the app's own MediaStore entry and requires no broad storage permission.
- The caller keeps ownership of the private source, including after success. Keep it open and unchanged while `publish` runs. On failure or cancellation the caller can retry or close the staged artifact. Closing it removes only the private staging directory. The published file is a separate copy.
- The commit point is the successful MediaStore update clearing `IS_PENDING`. Cancellation is checked immediately before starting that update. Once the update begins, cancellation cannot roll back a committed result. If the update outcome is ambiguous, the publisher checks whether the provider already made that row visible. A confirmed commit with unavailable final metadata returns the committed URI so the caller avoids a duplicate retry. A failure filters cleanup to the new URI and a still-pending row. If the provider cannot confirm removal, the failure carries the URI whose cleanup remains unconfirmed.

Cancellation is cooperative during copy and readback, including between chunks. Process death can interrupt cleanup, and a provider failure before returning an inserted URI can leave the app without an ID to reconcile. Stale pending-entry recovery is a later lifecycle requirement. This milestone adds no persistent job records. Staging remains in the app cache, and the Downloads copy lives outside app-private backup storage.

## Device evidence

On December 4, 2026, the Infinix X6837 (Android 13 / API 33, ARM64, 4 KB pages) passed four offline instrumentation tests covering publication, progressive transfer, HTTPS policy fixtures and app context. The separate demonstration test passed. Seven JVM tests passed, including three for filename normalization, rejection and length. The tests staged the locally authored H.264 fixture through the existing offline transfer engine.

| Case | Observed result |
| --- | --- |
| Publication and duplicate | Two new URIs remained readable with their matching bytes after private staging cleanup. The provider appended ` (1)` to the duplicate at commit. The first test run exposed the difference between pending and committed names, and the publisher now reads the name after commit. |
| Invalid name and early cancellation | Traversal and an already-cancelled request returned typed failures before the publisher opened a destination. |
| Partial cancellation | Cancellation fired after 8,192 bytes. The row was still pending and absent from the visible-only query. The call removed the row and the caller could still read the staged source. |
| Write, storage and integrity failures | A simulated write error after 8,192 bytes, a simulated destination-open error and a same-length corruption each removed their actual pending MediaStore row and preserved the source. |
| Recovery and late cancellation | A subsequent publication succeeded. Cancelling its signal after commit left the published file readable. |

All temporary test rows and files were removed. The single retained demonstration is `Download/Downwind/Downwind-Test.mp4`, at `content://media/external_primary/downloads/1000066721`. It is `video/mp4`, `IS_PENDING=0` and exactly 15,063 bytes. Android instrumentation read the content URI after closing the staged source. An independent read from shared storage agreed with the source SHA-256 `2f511199976bad43d1e169f926adc66cd7b914c8bef22904bc0128ddeb7c0d73`. To play it, open the phone's Files app and navigate to **Downloads → Downwind → Downwind-Test.mp4**. Manual playback is for the owner to check.

The ordinary ARM64 debug APK measured 59,009,148 bytes, with a 78,283 KiB installed package directory and 73,226 KiB private data. The offline wrapper reused the prepared native inputs. All 86 native files and the manifest matched the prior APK, static 16 KB ZIP alignment passed, and the installed SHA-256 and live YouTube lock were verified. API 29 and real 16 KB runtime behavior, audio publication on-device, and provider failures during commit or cleanup remain unverified.
