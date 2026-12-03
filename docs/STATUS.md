# Development status

**Current milestone** — Phase 1.2B.5A, JavaScript runtime security review, based on `0e51fd6` on `main`. Previous checkpoints are `9fb05fa` (OpenSSL), `00168d4` (QuickJS), `58f65bd` (media), `bcf949a` (Python) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Reviewed the exact QuickJS pin against the upstream audit, advisory and fix history, compared runtime options and planned Android containment. The proposed candidate is QuickJS-NG `ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed` in a source-only isolated evaluator. The fallback is trusted offline use while waiting for a stable release containing the reviewed fixes. [Security decision](JS_SECURITY_REVIEW.md) |
| Verified device results | The ARM64 debug build and update passed on the Infinix X6837. Both new probes passed twice in one process. yt-dlp resolved both native media executables, merged and extracted local fixtures, and ran the verified EJS scripts through QuickJS. HTTPS returned HTTP 200 on both allowlisted sites with TLS 1.3 and explicit certifi trust. Python, FFmpeg/FFprobe, media, JavaScript and offline TLS regression probes passed. [Device results](ENGINE_PROBE.md#physical-device-results) |
| Packaging and size | The ARM64 debug APK is 61,586,780 bytes (+4,883,520). Installed package size is 80,007 KiB (+4,772) and private app data is 73,107 KiB (+12,794). All 83 native files match the prior APK byte for byte. Static 16 KB and ZIP alignment checks passed. minSdk 29 and targetSdk 37 remain in place. INTERNET is present in debug and absent from the merged release manifest. |
| Known limitations | The installed QuickJS-NG `v0.18.0` pin is unchanged and approved only for trusted offline fixtures. The candidate still has unresolved source findings. Android isolated execution, termination and resource limits remain unproven. API 29 runtime, real 16 KB runtime and optimized release behavior remain untested. |
| Next approval gate | Approve the exact candidate, isolated-service feasibility work and separate cloud build. Controlled live metadata testing and public distribution each have separate acceptance criteria and approval gates. [Test gates](JS_SECURITY_REVIEW.md#approval-and-test-gates) |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
