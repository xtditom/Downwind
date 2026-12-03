# Development status

**Current milestone** — Phase 1.2B.3B, offline FFmpeg and FFprobe debug integration. The workflow source is `21362e6` on `main`. The approved Python probe is at `bcf949a`, and the original app baseline is `34a7256`.

| Area | Checkpoint |
| --- | --- |
| Completed work | Verified GitHub build #1 and all 39 internal digests, independently checked the signed FFmpeg source and audited the eight ARM64 ELFs. The debug APK bundles FFmpeg and FFprobe 8.1.4, retains both upstream license notices and adds a separate media test action. [Artifact and integration evidence](FFMPEG_PROBE.md) |
| Verified functionality and tests | Gradle and ADB install passed. Both app buttons passed twice in one process on the Infinix X6837 (Android 13, API 33, ARM64, 4 KB). Direct and Python launches reported FFmpeg and FFprobe 8.1.4. MP4/WebM merge, M4A extraction and encoding, Matroska remux, JSON validation, controlled failures, timeout recovery and cleanup passed. The embedded Python regression passed. APK minSdk 29 and targetSdk 37 were verified, with no INTERNET permission. |
| Packaging and size | The ARM64 debug APK is 53,185,192 bytes, up 2,324,936 bytes from Python-only. The installed package directory is 68,767 KiB, up 6,648 KiB. Private app data was 60,301 KiB, including the separately measured 60,272 KiB Python home. All 82 APK ELFs passed the static 16 KB LOAD check, and APK ZIP alignment passed. |
| Known limitations | API 29 runtime, a real 16 KB device, an optimized release build, playback and live media remain untested. A startup Logcat message reported a missing `libmagtsync.so`, which is absent from the FFmpeg dependency graph. The probes passed. [Device evidence](FFMPEG_PROBE.md#physical-device-results) |
| Next approval gate | Review Phase 1.2B.3B and approve a separate QuickJS-NG build and offline executable probe. EJS, yt-dlp, OpenSSL work and live media tests remain separate approval gates. [Engine research](ENGINE_RESEARCH.md) |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
