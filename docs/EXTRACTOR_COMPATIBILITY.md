# Standard extractor compatibility

Phase 1.2C.4 started from clean `main` at `3a31cd7` on December 4, 2026. It compares the pinned extractor's anonymous player selection with the [forced Web result](FORMAT_DIAGNOSIS.md) for the same public video on the Infinix X6837 (Android 13 / API 33, ARM64, 4 KB pages).

## Configuration and policy

The diagnostic leaves `player_client` unset. The pinned yt-dlp `2026.11.23` checks `is_available()` on its challenge providers when selecting anonymous clients. With a provider it selects `tv_samsung` and `visionos` in that order. Its JavaScript-free default is `visionos` alone. Downwind requires its sole provider, the isolated QuickJS evaluator backed by bundled EJS `0.8.0`, to pass a readiness job and be available. A provider failure stops extraction. The Web profile still supplies the initial watch page. [Pinned client selection](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/_video.py#L2979) · [Pinned client definitions](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/_base.py#L313)

Expected request classes were `GET watch`, `POST player_api`, and, when needed, `POST next_api`, `GET iframe_api` or `GET player_source`. Both selected profiles use the existing `www.youtube.com` player endpoint and neither has a separate client-config URL in this pin. The existing policy still limits the exact method, host, path, parameters and video target. It stops on any other shape and records the request class and denial code. The probe also stops at an explicit playability denial and refuses any extra player profile upstream tries to append. [Pinned player dispatch](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/_video.py#L3039) · [Pinned client-config destinations](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/_base.py#L1030)

HLS, DASH, media probing and downloading stayed disabled, and the format projection excludes DRM-marked rows. Existing certifi chain and hostname checks, credential and token restrictions, local-only EJS, request and execution budgets, redaction, and isolated-worker teardown remained in force.

## Single live result

The comparison stopped with `player_access_denied` after **1,929 ms**, including evaluator readiness. The `tv_samsung` player returned `LOGIN_REQUIRED`. The app stopped before contacting `visionos`. HTTP transport succeeded and the response body carried the playability denial.

| Response | Playability | `streamingData` | Raw formats / adaptive | Direct URLs / signature ciphers / legacy ciphers | SABR | HLS / DASH |
| --- | --- | --- | ---: | ---: | --- | --- |
| Web watch page | `OK` | Yes | 0 / 26 | 0 / 0 / 0 | Yes | No / No |
| `tv_samsung` player API | `LOGIN_REQUIRED` | No | 0 / 0 | 0 / 0 / 0 | No | No / No |

Both responses had zero DRM-marked entries. The run stopped before format enumeration and projection. HTTPS candidate and retention counters stayed at zero, and both final format counts were unavailable. No title, duration or eligible rows were returned by this attempt. There were no categorized upstream warnings before the stop. The watch counters reproduced the prior Web/SABR response. This test establishes the access denial for the first default profile under this policy. The other default profile and the cause of the server's `LOGIN_REQUIRED` remain unverified.

The only requests were `GET watch` and `POST player_api`. Both stayed within policy and returned HTTP 200 over verified TLS 1.3. No endpoint was denied. The network worker was gone at completion. Player challenge requests and player evaluation jobs were both zero. The isolated readiness job succeeded, its pipes closed, and ActivityManager confirmed its exit. Only the main app process remained, with an empty app cache. Live EJS compatibility remains open.

Since December 22, 2026 the app reports such an answer, a `LOGIN_REQUIRED` marking neither age nor privacy, as `player_request_refused` with `tv_samsung.login_required`, apart from `player_access_denied` for an unavailable video ([architecture](ARCHITECTURE.md#refusals-by-youtube)). The policy of stopping there is unchanged, and was kept by owner decision on December 24 ([DEC-28](BACKLOG.md#closed)). The record above keeps the code of its day.

## Verification and next approval

- The installed locked and trial debug APKs passed the offline fixtures through the app UI. The new synthetic case exercised both pinned profiles, projected one combined 360p MP4 and solved an EJS challenge through the isolated worker. The fixtures also passed denial handling, request and TLS guard checks, disabled manifests and downloads, protected-row exclusion, and failure with an unavailable provider or the old CLI substituted.
- The fresh debug JVM smoke test passed. Both APKs built offline, passed static 16 KB ZIP alignment, and matched the 86 baseline native files by SHA-256. The locked ARM64 debug APK measured 58,562,666 B, the installed app directory 77,839 KiB and private app data 73,163 KiB. The trial APK measured 58,578,906 B. API 29, real 16 KB and release verification remain pending.
- The source flag is false. The reinstalled locked APK matched the local SHA-256 and displayed the approval lock for a synthetic URL. The enabled trial APK was removed.

Keep media downloads locked. Before approving a first download, require a separately approved metadata-only test with a source expected to offer conventional, authorized anonymous playback under the existing policy. That test must return eligible formats. If the same access requirement persists on supported anonymous paths, record the limitation and review documented upstream support before proposing another change. The trial provides no basis to retry the denied video with another profile, widen endpoints or add authentication and token machinery.
