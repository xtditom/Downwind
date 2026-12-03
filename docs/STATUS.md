# Development status

**Current milestone** — Phase 1.2B.5D–E, debug-only isolated QuickJS and EJS integration, based on `3548a02` on `main`. Previous checkpoints include `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Verified the GitHub run #5 artifact for QuickJS-NG `ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed`. Added the debug-only isolated service, JNI, bounded Binder and pipe transport, and a narrow adapter for pinned yt-dlp and EJS. [Artifact and native ABI](QUICKJS_EVALUATOR.md#cloud-artifact-verification) |
| Verified device results | On the physical Infinix X6837 (API 33, 4 KB), two isolated runs passed in one app process. The upstream provider solved both synthetic challenges and matched the trusted CLI. The seven existing actions passed. All 60 evaluator workers exited, and the app confirmed pipe cleanup. CPU, wall limit, cancellation and recovery cases passed. [Device verification](QUICKJS_INTEGRATION.md#device-verification) |
| Packaging and size | ARM64 debug APK 61,587,414 B, installed directory 80,791 KiB, private app data 73,115 KiB. All 86 ELFs and the ZIP passed static 16 KB alignment checks. The evaluator and JNI shim measure 777,776 B and 9,304 B. The release merged manifest excludes the debug evaluator. |
| Known limitations | Private bytecode for compiled-in built-ins remains approved. Open upstream source-level findings and in-process timer limitations remain. End-to-end worker timing varied on the tested device, and its cause remains uncharacterized. API 29, real 16 KB and optimized release runtime tests remain open. Trusted CLI use stays offline. |
| Next approval gate | Owner review of the offline evidence, followed by separate approval for controlled live metadata preparation. Review the live adapter selection, request allowlist, metadata-only behavior, timing bounds and residual risks before processing any external JavaScript. Distribution remains separately gated. [Controlled live metadata gate](QUICKJS_INTEGRATION.md#controlled-live-metadata-gate) |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
