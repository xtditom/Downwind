# Development status

**Current milestone** — Phase 1.2C.0, controlled live metadata preflight, based on `ce1287e` on `main`. Earlier checkpoints include `3548a02` (isolated evaluator build), `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Identified the reply-to-teardown pipe wait and changed teardown to release the binding before waiting for EOF. Added the locked debug metadata entry point, an isolated-only provider, and a same-origin request policy. Native binaries and dependency pins are unchanged. [Preflight](LIVE_METADATA_PREFLIGHT.md) |
| Verified device results | The Infinix X6837 (Android 13 / API 33, 4 KB) reproduced the slow path. The corrected normal EJS fixtures ran in 415–469 ms. Two full evaluator runs and all existing probes passed. The metadata probe passed synthetic extraction, approval-lock, cancellation and recovery tests. [Timing and tests](LIVE_METADATA_PREFLIGHT.md) |
| Packaging and size | ARM64 debug APK 61,587,488 B, installed directory 80,795 KiB and private app data 73,143 KiB after testing. All 86 packaged ELFs match `ce1287e` by SHA-256 and static 16 KB checks passed. The release merged manifest excludes the debug evaluator. |
| Known limitations | Real YouTube compatibility and the direct HTTPS wire exchange are pending. Python deadlines are cooperative at bytecode and request boundaries. Open upstream source findings and the in-process timer limitation remain. API 29, real 16 KB and optimized release runtime verification remain open. |
| Next approval gate | Review the offline evidence, residual risks and exact public video and approve a single controlled request on the tested device before enabling the live flag. Explicitly confirm the primary-device scope given the earlier offline gate wording. API 29 and real 16 KB remain mandatory for distribution. [Controlled request procedure](LIVE_METADATA_PREFLIGHT.md#security-and-approval) |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
