# Development status

**Current milestone** — Phase 1.2C.5, matched reference extraction, based on `dd4744c` on `main`. Earlier checkpoints include `3a31cd7` (zero-format diagnosis), `fa1517f` (live format probe), `375559a` (first live metadata), `022274e` (metadata preflight), `ce1287e` (isolated EJS integration), `3548a02` (isolated evaluator build), `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Matched the pinned default TV script variant and tested its exact HTTPS path. Both installed APKs passed the offline fixtures, including isolated EJS, and the fresh JVM smoke test passed. The live flag is false, and the restored APK digest and approval prompt were verified on the device. [Matched reference extraction](REFERENCE_EXTRACTION.md) |
| Verified device results | On the Infinix X6837 (Android 13 / API 33, 4 KB), one approved attempt stopped at `LOGIN_REQUIRED` from `tv_samsung` after 1,934 ms. The watch page had seven SABR-only adaptive entries. Both requests returned HTTP 200 over verified TLS 1.3. The readiness worker exited with its pipes closed. The probe reached neither format projection nor player EJS. |
| Packaging and size | The locked ARM64 debug APK is 58,563,566 B, with a 77,839 KiB installed directory and 73,167 KiB private app data. Both APKs passed static 16 KB ZIP alignment and matched all 86 prior native files by SHA-256. Dependency pins are unchanged. |
| Known limitations | The owner observed nine HTTPS formats with Termux on the same video. The reference did not provide individual playability statuses. Eligible HTTPS formats and live isolated EJS remain unverified in Downwind. API 29, real 16 KB and release qualification remain pending. |
| Next approval gate | Review a redacted per-player comparison with the Termux reference before approving further live work. A first download requires eligible formats and separate approval. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
