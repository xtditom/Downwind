# Development status

**Current milestone** — Phase 1.2C.7, offline evaluator workload diagnosis, based on `a08a761` on `main`. Earlier checkpoints include `a0d26b7` (matched reference), `dd4744c` (anonymous comparison), `3a31cd7` (zero-format diagnosis), `fa1517f` (live format probe), `375559a` (first live metadata), `022274e` (metadata preflight), `ce1287e` (isolated EJS integration), `3548a02` (isolated evaluator build), `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Added evaluator stage, process CPU and memory telemetry. Bounded UTF-8 scratch memory and removed the duplicate NUL pass. Existing resource limits and the live lock remain in force. [Evaluator workload diagnosis](EVALUATOR_WORKLOAD.md) |
| Verified device results | The Infinix X6837 (Android 13 / API 33, 4 KB) passed direct and structured fixtures through 4 MiB. Synthetic EJS jobs at 1 MiB and 2,866,721 bytes reproduced `SIGKILL` near 3 seconds of process CPU. Existing evaluator, isolation, offline metadata and JVM regressions passed. All evaluator transactions confirmed pipe cleanup. |
| Packaging and size | The locked ARM64 debug APK is 58,793,846 B, with a 78,067 KiB installed directory and 73,179 KiB private app data. Static 16 KB ELF and ZIP alignment passed. Only the local evaluator JNI shim changed among the 86 native files. The installed digest and lock were verified. |
| Known limitations | The CPU cap is the leading explanation for the synthetic kills. The signal sender and exact cause of the earlier live kill remain unconfirmed. The realistically sized EJS jobs produced no result. API 29, real 16 KB and release qualification remain pending. |
| Next approval gate | Review a bounded offline CPU calibration before any resource change. Another live extraction and a first download remain separately gated. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
