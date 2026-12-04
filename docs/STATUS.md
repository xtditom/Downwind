# Development status

**Current milestone** — Phase 1.2C.10, evaluator memory diagnosis and bounded calibration, based on `490c9e2` on `main`. Earlier checkpoints include `d345471` (evaluator calibration), `9429e07` (workload diagnosis), `a08a761` (networking compatibility), `a0d26b7` (matched reference), `dd4744c` (anonymous comparison), `3a31cd7` (zero-format diagnosis), `fa1517f` (live format probe), `375559a` (first live metadata), `022274e` (metadata preflight), `ce1287e` (isolated EJS integration), `3548a02` (isolated evaluator build), `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Added numeric allocation diagnostics to a local offline debug build of the pinned evaluator. Tested 4 s / 64 MiB, 4 s / 96 MiB and 5 s / 96 MiB under the approved gates. Restored 3 s / 64 MiB and verified the installed live approval lock. [Resource budget](EVALUATOR_RESOURCE_BUDGET.md) |
| Verified device results | On the Infinix X6837 (Android 13 / API 33, 4 KB), the 1 MiB EJS fixture passed all five calibration runs, returning both solutions in 119 B. The 2,866,721-byte fixture reached the heap ceiling at 4 s / 64 MiB and 5 s / 96 MiB, with zero underlying allocator failures. At 4 s / 96 MiB, `SIGKILL` followed the 3,979 ms process CPU sample. Evaluator, isolation, offline metadata and JVM regressions passed, with complete worker and pipe cleanup. |
| Packaging and size | The locked ARM64 debug APK is 58,575,510 B, with a 77,855 KiB installed directory and 73,183 KiB private app data. Static 16 KB alignment passed. Only the evaluator core and JNI shim changed among 86 native files. |
| Known limitations | No tested budget completed the larger fixture. Both realistic fixtures died at the restored CPU ceiling. These synthetic results do not resolve the earlier live failure. Live EJS, API 29, real 16 KB and release qualification remain unverified. |
| Next approval gate | Owner review of stage-level EJS preprocessing profiling under the current isolation model. Keep the 3 s / 64 MiB permanent limits and live approval lock. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
