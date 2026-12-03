# Development status

**Current milestone** — Phase 1.2B.3C.2, QuickJS-NG debug integration and offline verification, based on workflow source `418f69b` on `main`. The prior media checkpoint is `58f65bd`, the initial Python probe is `bcf949a`, and the original app baseline is `34a7256`.

| Area | Checkpoint |
| --- | --- |
| Completed work | Verified GitHub Actions run #2, both archive layers, all 19 manifest entries and the actual ARM64 ELF. Added the debug-only QuickJS executable, archived license notices and a separate **Run JavaScript Probe** action. [QuickJS artifact and integration](QUICKJS_PROBE.md) |
| Verified device results | The ARM64 debug build and install passed on the Infinix X6837 (Android 13, API 33, 4 KB). Direct and Python subprocess launches of QuickJS-NG 0.18.0 both passed twice in one app process, including exact `--script` execution, error handling, timeout, reaping and recovery. The Python and FFmpeg/FFprobe regression buttons also passed in that process. |
| Packaging and size | The QuickJS executable is 893,464 bytes. The APK is 53,858,424 bytes, up 673,232 bytes. The installed package is 70,307 KiB, up 1,540 KiB. Private app data is 60,305 KiB, up 4 KiB. APK minSdk 29 and targetSdk 37 were verified, with no INTERNET permission. All 83 APK ELFs and the APK ZIP alignment passed static 16 KB checks. |
| Known limitations | Upstream QuickJS publisher signature and attestation verification remain unavailable. The generator fix for issue #1910 is downstream of the pinned source, and other audit paths remain open for review. The trusted offline success does not clear the gate for externally sourced scripts or live extraction. API 29 runtime, real 16 KB devices and optimized release behavior remain untested. [Security gate](QUICKJS_PROBE.md#security-gate) |
| Next approval gate | Owner review of this offline milestone and separate approval before OpenSSL work. The QuickJS security decision, EJS and yt-dlp integration, and live media tests remain separate. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
