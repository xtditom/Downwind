# Live format probe

Phase 1.2C.2 started from the clean `375559a` checkout. The owner approved at most one metadata and format attempt for each of three public videos on the Infinix X6837 (Android 13 / API 33, ARM64, 4 KB pages). This uses the debug metadata probe, pinned Web client, and same HTTPS and isolated QuickJS policies as Phase 1.2C.1. [Previous live result and request policy](LIVE_METADATA_PREFLIGHT.md)

## Format data

The extractor returns the video ID, title, duration and a bounded projection of the pinned yt-dlp format list. It counts video-only, audio-only, combined and unknown entries separately. Storyboards with both streams absent are excluded. It includes up to 40 rows and up to 32 distinct values per resolution, container or codec summary. Counts reflect the full audio/video list. The result marks truncation separately for rows and summaries.

Each row reports the format ID, stream type, width, height, frame rate, container, codecs, total bitrate in kbps and byte size when available. The container comes from yt-dlp's reported extension. The size is marked exact when yt-dlp supplies a byte count, estimated when it supplies an approximation, and null when unavailable. The projection leaves missing or malformed values null. It omits media URLs, headers, fragments and session data, and redacts links in titles. Format rows describe metadata supplied by the extractor. They do not verify stream availability.

## Offline verification

The locked APK built offline, passed the existing debug unit test and installed on the Infinix. The on-device probe passed in the locked APK before trial enablement and again in the trial APK before submission.

- The pinned extractor returned the synthetic combined MP4 format `18` at 640 × 360 and 30 fps, with an exact fixture size of 1,234,567 bytes, after solving the fixture's challenge in the isolated evaluator.
- Projection tests covered video-only, audio-only, combined and unknown entries, exact and estimated sizes, invalid fields and removal of signed URLs and headers. A 100-row fixture confirmed the row and summary caps and truncation markers.
- The existing probe confirmed isolated provider selection, rejection of CLI fallback, media requests, downloader calls, redirects and credentials, enforcement of request limits, and DNS cancellation.

Both debug APKs passed 16 KB ZIP alignment, and all 86 native entries matched the previous verified APK by SHA-256. The locked APK's minSdk is 29, targetSdk is 37, and its native ABI is ARM64. The runtime tests used 4 KB pages.

## Controlled results

On December 4, 2026, the installed trial submitted each approved video once. ADB interrupted the sequence after case 1 and before case 2. Case 1 cleanup was already confirmed. The locked APK was restored before the trial resumed with only cases 2 and 3.

| Video ID | Title returned | Duration | Formats, video-only / audio-only / combined / unknown | Extraction |
| --- | --- | ---: | --- | ---: |
| `e8laLiWolGg` | Arhbo featuring Ozuna & GIMS \| FIFA World Cup 2022™ Official Soundtrack | 226 s | 0, 0 / 0 / 0 / 0 | 5,818 ms |
| `vrY1THC_NQE` | IShowSpeed - World Cup (Champions) [Official Music Video] | 298 s | 0, 0 / 0 / 0 / 0 | 5,971 ms |
| `xvT1jH8B9AM` | KALYANI (with Shreya Ghoshal) OFFICIAL MUSIC VIDEO \| ARJN \| KDS \| FIFTY4 \| RONN \| SHREYA GHOSHAL \| | 287 s | 0, 0 / 0 / 0 / 0 | 5,929 ms |

Every video used only `GET /watch` and `POST /youtubei/v1/player`. All six requests passed the unchanged policy and returned HTTP 200 over TLS 1.3 with certificate-chain and hostname verification. The largest response body was 1,847,373 bytes. No player source, manifests, media URLs or download endpoints were requested. The session policy continued to exclude cookies, credentials, plugins, remote EJS and runtime fallback.

Each attempt ran one isolated readiness expression. The client confirmed Binder death and pipe closure for all three jobs, and ActivityManager confirmed all three exits. Only the main app process remained after each attempt and the cache stayed empty. Extraction times include evaluator readiness. No attempt invoked a player challenge, so live EJS compatibility remains unverified.

The pinned Web extractor returned an empty eligible audio/video list for each live case. There were therefore no representative live entries, resolutions, containers, codecs, bitrates or sizes to report. No endpoint denial occurred. The redacted trace did not capture enough information to distinguish upstream stream availability from format filtering within yt-dlp. The local synthetic format remains the positive verification of the structured output.

## Restoration

The source flag is false. The installed locked APK matched the saved SHA-256, passed the focused offline format and request-policy probes again, and displayed the owner-approval lock with a synthetic URL. After restoration, only the main app process remained, with an empty cache and crash buffer. The temporary enabled APK was removed. The locked ARM64 debug APK measured 58,557,910 B, the installed package directory 77,835 KiB and private app data 73,147 KiB.

## Readiness

The first media download still needs a verified eligible live format and separate owner approval. The next useful milestone is to diagnose zero-format responses with redacted counters at the extractor boundary under an approved test, keeping the current endpoint policy and download lock. A challenge-bearing live case and platform release qualification remain open.
