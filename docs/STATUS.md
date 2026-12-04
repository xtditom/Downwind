# Development status

**Current milestone** — Phase 1.2C.6, upstream networking compatibility, based on `a0d26b7` on `main`. Earlier checkpoints include `dd4744c` (anonymous comparison), `3a31cd7` (zero-format diagnosis), `fa1517f` (live format probe), `375559a` (first live metadata), `022274e` (metadata preflight), `ce1287e` (isolated EJS integration), `3548a02` (isolated evaluator build), `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Restored pinned HTTP defaults, scoped anonymous Innertube headers and HTTP/1.1 ALPN within the existing networking boundary. The installed offline fixtures and fresh JVM smoke test passed. The flag is false, and the locked APK digest and approval prompt were verified. [Networking comparison](NETWORK_COMPATIBILITY.md) |
| Verified device results | On the Infinix X6837 (Android 13 / API 33, 4 KB), both default players returned `OK` with the Termux raw counts of 1/7 and 0/8. Four allowed requests returned HTTP 200 over verified TLS 1.3. One real EJS job reached the isolated service and died with `SIGKILL` before returning output. The probe stopped after 5,594 ms. Both evaluator jobs exited and closed their pipes. |
| Packaging and size | The locked ARM64 debug APK is 58,565,326 B, with a 77,843 KiB installed directory and 73,175 KiB private app data. Both APKs passed static 16 KB ZIP alignment and matched all 86 prior native files by SHA-256. Dependency pins are unchanged. |
| Known limitations | The source of the worker kill and its internal execution stage are unconfirmed. Successful live EJS and eligible format projection remain unverified. API 29, real 16 KB and release qualification remain pending. |
| Next approval gate | Review an offline, size-matched evaluator diagnostic that preserves existing limits. Further live work and a first download require separate approval. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
