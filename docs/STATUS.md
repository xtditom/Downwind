# Development status

**Current milestone** — Phase 1.2B.3C.1, QuickJS-NG cloud build preparation, based on `58f65bd` on `main`. The approved Python probe is at `bcf949a`, and the original app baseline is `34a7256`.

| Area | Checkpoint |
| --- | --- |
| Completed work | Prepared the separately selectable QuickJS-NG `v0.18.0` cloud job, pinned source and NDK verification, Android CMake build, ELF checks and artifact layout. Inspected the pinned yt-dlp and EJS compatibility requirements and recorded upstream advisories and provenance gaps. [Native build details](NATIVE_BUILD.md#quickjs-ng-source-and-build) |
| Preparation checks | Bash syntax, workflow YAML, dispatch isolation and failure upload paths passed. QuickJS and FFmpeg ELF-checker fixtures passed, including the expected rejections. Source digests, upstream build options, license inputs, Git ignore and LF checks passed. No QuickJS compilation or device execution has taken place. |
| Verified device baseline | In Phase 1.2B.3B, both app buttons passed twice in one process on the Infinix X6837 (Android 13, API 33, ARM64, 4 KB). Direct and Python launches of FFmpeg and FFprobe 8.1.4, offline processing and the CPython regression passed. APK minSdk 29 and targetSdk 37 were verified, with no INTERNET permission. [Prior device evidence](FFMPEG_PROBE.md#physical-device-results) |
| Packaging and size | The ARM64 debug APK is 53,185,192 bytes, up 2,324,936 bytes from Python-only. The installed package directory is 68,767 KiB, up 6,648 KiB. Private app data was 60,301 KiB, including the separately measured 60,272 KiB Python home. All 82 APK ELFs passed the static 16 KB LOAD check, and APK ZIP alignment passed. |
| Known limitations | QuickJS binary size, actual ELF output and Android behavior await the first approved build and offline probe. The QuickJS source tag has no verified publisher signature or attestation. Open upstream reports for `0.18.0` development snapshots need review before externally sourced scripts are used. API 29 runtime, real 16 KB Android and optimized release behavior remain untested. |
| Next approval gate | Review the prepared pipeline and approve a single manual `quickjs` build. Artifact verification and offline Android integration require subsequent approval. EJS, yt-dlp, OpenSSL work and live media tests remain separate. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
