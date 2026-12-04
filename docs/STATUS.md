# Development status

**Current milestone** — Phase 1.2C.1, first controlled live metadata extraction, based on `022274e` on `main`. Earlier checkpoints include `ce1287e` (isolated EJS integration), `3548a02` (isolated evaluator build), `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | The installed debug APK passed the offline metadata probe, then extracted title and duration on the one approved live submission. The source flag is false and the original locked APK and its approval prompt were verified on the device. [Controlled result](LIVE_METADATA_PREFLIGHT.md#phase-12c1-controlled-result) |
| Verified device results | The Infinix X6837 (Android 13 / API 33, 4 KB) extracted 150 seconds of duration metadata in 5,904 ms. The two allowed request classes returned HTTP 200 over verified TLS 1.3. The isolated QuickJS readiness worker exited and closed its pipes. The live extractor did not request a player challenge. |
| Packaging and size | The restored ARM64 debug APK is 61,587,488 B, the installed directory 80,795 KiB and private app data 73,143 KiB. All 86 native entries matched between the trial and locked APKs by SHA-256. Dependency pins are unchanged. |
| Known limitations | Live EJS compatibility remains unverified. Python deadlines are cooperative at bytecode and request boundaries. Open upstream source findings and the in-process timer limitation remain. API 29, real 16 KB and release security qualification remain required before public distribution. |
| Next approval gate | Review the result and separately approve one controlled metadata case that exercises a player challenge. Keep the probe locked until approval. Media downloading and distribution remain outside this milestone. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
