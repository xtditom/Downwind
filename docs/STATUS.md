# Development status

**Current milestone** — Phase 1.2C.9, EJS output optimization and evaluation diagnosis, based on `d345471` on `main`. Earlier checkpoints include `9429e07` (workload diagnosis), `a08a761` (networking compatibility), `a0d26b7` (matched reference), `dd4744c` (anonymous comparison), `3a31cd7` (zero-format diagnosis), `fa1517f` (live format probe), `375559a` (first live metadata), `022274e` (metadata preflight), `ce1287e` (isolated EJS integration), `3548a02` (isolated evaluator build), `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Omitted the unused preprocessed EJS result and added fixed, redacted exception categories. Restored the 3-second CPU ceiling and verified the locked APK. [Evaluator optimization](EVALUATOR_OPTIMIZATION.md) |
| Verified device results | On the Infinix X6837 (Android 13 / API 33, 4 KB), the 1 MiB compact fixture returned both expected solutions in 119 B at 4 CPU seconds, compared with 1,216,324 B before. The 2,866,721-byte fixture threw JavaScript `null` before encoding. Existing evaluator, isolation, offline metadata and JVM regressions passed, with complete worker and pipe cleanup. |
| Packaging and size | The locked ARM64 debug APK is 58,574,938 B, with a 77,855 KiB installed directory and 73,183 KiB private app data. Static 16 KB alignment passed. Only the local evaluator JNI shim changed among 86 native binaries. |
| Known limitations | The larger result is consistent with allocation failure, with no attribution to the 64 MiB heap cap. Both realistic fixtures died at the restored CPU ceiling. Live EJS, API 29, real 16 KB and release qualification remain unverified. |
| Next approval gate | Review bounded engine allocation telemetry under the existing heap limit. Keep live extraction and resource changes separately gated. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
