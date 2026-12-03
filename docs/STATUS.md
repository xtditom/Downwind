# Development status

**Current milestone** — Phase 1.2B.5C, isolated QuickJS evaluator preparation, based on `451818f` on `main`. Previous checkpoints include `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Recorded the bundled hybrid architecture. Authenticated QuickJS-NG `ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed`, matched the archive to the signed tree and rechecked 12 fix ancestors. Prepared the separate evaluator workflow and validated a local NDK link without integrating the library. [Evaluator build and interface](QUICKJS_EVALUATOR.md) |
| Verified device results | Both blocked-control tests passed twice on the Infinix X6837 (API 33, 4 KB). Releasing the last named binding killed the worker in 23–27 ms. A one-second kernel timer killed a bound stalled worker in 1,020–1,038 ms. Android process logs confirmed all four exits. Existing isolation and engine probes passed. [Lifecycle evidence](ISOLATION_PROBE.md#phase-12b5c-wall-clock-follow-up) |
| Packaging and size | The debug APK is 61,586,870 bytes, with an 80,015 KiB installed directory and 73,107 KiB private data. The 84 APK ELFs and ZIP alignment passed static 16 KB checks. The 777,928-byte evaluator ELF is a local static link check outside the APK. |
| Known limitations | The candidate retains a private reader for immutable built-in bytecode. Its public interface has no binary input path. Named teardown has no portable timing guarantee, and a native compromise could disarm a timer inside its process. Cross-version termination, pipes and evaluator runtime remain unverified. The existing QuickJS CLI is for trusted offline fixtures only. |
| Next approval gate | Review the private built-in bytecode boundary and approve one `quickjs-evaluator` cloud build. Verify that artifact before approving offline JNI and EJS transport integration. External JavaScript, controlled live metadata and distribution remain separately gated. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
