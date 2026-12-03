# Development status

**Current milestone** — Phase 1.2B.4, Python package integration and secure HTTPS verification, based on `9fb05fa` on `main`. Previous checkpoints are `00168d4` (QuickJS), `58f65bd` (media), `bcf949a` (Python) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Verified the official yt-dlp 2026.11.23, EJS 0.8.0 and certifi 2026.11.20 wheel digests, publisher attestations and RECORD entries. Staged the verified package files in the debug APK and added **Run HTTPS Probe** and **Run Engine Probe**. [Engine probe](ENGINE_PROBE.md) |
| Verified device results | The ARM64 debug build and update passed on the Infinix X6837. Both new probes passed twice in one process. yt-dlp resolved both native media executables, merged and extracted local fixtures, and ran the verified EJS scripts through QuickJS. HTTPS returned HTTP 200 on both allowlisted sites with TLS 1.3 and explicit certifi trust. Python, FFmpeg/FFprobe, media, JavaScript and offline TLS regression probes passed. [Device results](ENGINE_PROBE.md#physical-device-results) |
| Packaging and size | The ARM64 debug APK is 61,586,780 bytes (+4,883,520). Installed package size is 80,007 KiB (+4,772) and private app data is 73,107 KiB (+12,794). All 83 native files match the prior APK byte for byte. Static 16 KB and ZIP alignment checks passed. minSdk 29 and targetSdk 37 remain in place. INTERNET is present in debug and absent from the merged release manifest. |
| Known limitations | Live extraction, API 29 runtime, real 16 KB runtime and optimized release behavior remain untested. The QuickJS security decision for externally sourced JavaScript remains open. [QuickJS security gate](QUICKJS_PROBE.md#security-gate) |
| Next approval gate | Review this milestone and resolve the QuickJS security gate before approving live YouTube extraction or further native changes. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
