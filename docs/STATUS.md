# Development status

**Current milestone** — Phase 1.2B.5B, Android isolated-service feasibility, based on `f33f342` on `main`. Previous checkpoints include `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS), `58f65bd` (media), `bcf949a` (Python) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Added a debug-only isolated diagnostic service, private bounded Messenger protocol, minimal NDK JNI library and **Run Isolation Probe**. The candidate QuickJS revision remains a separate future task. [Isolation probe](ISOLATION_PROBE.md) · [Security decision](JS_SECURITY_REVIEW.md) |
| Verified device results | Both isolation runs passed on the Infinix X6837 (Android 13, API 33, 4 KB). JNI loaded under distinct PIDs and UIDs, app-private fixtures were hidden, and IP socket creation was denied. Bounded IPC, timeout, late-result rejection, cancellation, kernel CPU termination and fresh-worker recovery passed. All existing probes passed between the two runs. [Device results](ISOLATION_PROBE.md#physical-device-results) |
| Packaging and size | The ARM64 debug APK is 61,586,870 bytes (+90). Installed package size is 80,015 KiB (+8) and private data is 73,107 KiB (unchanged). The 83 existing ELFs match the prior APK. The new JNI library is 6,576 bytes. All 84 ELFs and ZIP alignment passed static 16 KB checks. minSdk 29 and targetSdk 37 remain in place. |
| Known limitations | QuickJS-NG `v0.18.0` remains for trusted offline fixtures. Hard wall-clock termination if the entire service is unresponsive, bounded pipe transport and evaluator-level limits remain unverified. API 29 runtime, real 16 KB runtime and optimized release behavior remain untested. |
| Next approval gate | Review this milestone before authorizing the QuickJS candidate build and isolated evaluator integration. Verify independent wall-time termination before any externally sourced script. Controlled live metadata and public distribution require separate approval. [Test gates](JS_SECURITY_REVIEW.md#approval-and-test-gates) |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
