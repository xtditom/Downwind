# Development status

**Current milestone** — Phase 1.2D.1, production foundation and controlled transfer, based on `dfde999` on `main`. Earlier checkpoints include `490c9e2` (EJS output optimization), `d345471` (evaluator calibration), `9429e07` (workload diagnosis), `a08a761` (networking compatibility), `a0d26b7` (matched reference), `dd4744c` (anonymous comparison), `3a31cd7` (zero-format diagnosis), `fa1517f` (live format probe), `375559a` (first live metadata), `022274e` (metadata preflight), `ce1287e` (isolated EJS integration), `3548a02` (isolated evaluator build), `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Added a typed private staging lifecycle with progress, cancellation and FFprobe verification. Reused the pinned yt-dlp HTTP downloader via an offline fixture opener. Default debug builds now use the verified cloud evaluator. Allocation tracing is opt-in. [Core transfer](CORE_TRANSFER_FOUNDATION.md) |
| Verified device results | On the Infinix X6837 (Android 13 / API 33, 4 KB), the app staged a byte-identical 15,063 B H.264 fixture and recovered after tested failures and cancellation. Four JVM and two Android tests passed. Both evaluator variants passed the offline isolated suite. The default build also passed isolation, offline metadata, and approval lock checks. |
| Packaging and size | The locked ARM64 debug APK is 59,008,848 B, with a 78,283 KiB installed directory and 73,198 KiB private data. Both variants passed static 16 KB APK alignment. |
| Known limitations | External transfer, export, API 29, real 16 KB and release qualification remain unverified. The larger benign EJS fixture remains outside tested budgets. Keep live YouTube locked and the evaluator at 3 CPU seconds / 64 MiB. [Resource budget](EVALUATOR_RESOURCE_BUDGET.md) |
| Next approval gate | Approve one direct HTTPS source, exact permitted endpoints and expected artifact. Implement the bounded HTTPS opener and verify the staged artifact on the Infinix before adding export or enabling live YouTube. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
