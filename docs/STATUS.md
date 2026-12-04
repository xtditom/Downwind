# Development status

**Current milestone** — Phase 1.2C.8, offline evaluator CPU calibration, based on `9429e07` on `main`. Earlier checkpoints include `a08a761` (networking compatibility), `a0d26b7` (matched reference), `dd4744c` (anonymous comparison), `3a31cd7` (zero-format diagnosis), `fa1517f` (live format probe), `375559a` (first live metadata), `022274e` (metadata preflight), `ce1287e` (isolated EJS integration), `3548a02` (isolated evaluator build), `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Ran three offline calibrations at 4 CPU seconds and restored the original 3-second ceiling. The installed APK digest and live lock were verified. [Evaluator calibration](EVALUATOR_CALIBRATION.md) |
| Verified device results | On the Infinix X6837 (Android 13 / API 33, 4 KB), the small EJS and structured controls passed all runs. The 1 MiB EJS job returned `OUTPUT_LIMIT` every time, and the 2,866,721-byte job returned `EVALUATION_ERROR` before result encoding. Hard CPU and independent wall termination, isolation, offline metadata, cleanup and the JVM smoke test passed. |
| Packaging and size | The restored ARM64 debug APK is 58,793,846 B, with a 78,067 KiB installed directory and 73,179 KiB private app data. The temporary APK passed static 16 KB ZIP alignment and matched all 86 native binary hashes. |
| Known limitations | Neither large synthetic EJS job returned a solution at 4 CPU seconds. The exact evaluation exception and cause of the earlier live kill remain unconfirmed. API 29, real 16 KB and release qualification remain pending. |
| Next approval gate | Review an offline comparison omitting the unused preprocessed EJS output and classifying the larger evaluation failure. Keep the existing resource limits and live lock pending review. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
