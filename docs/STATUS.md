# Development status

**Current milestone** — Phase 1.2C.2, live format extraction and EJS verification, based on `375559a` on `main`. Earlier checkpoints include `022274e` (metadata preflight), `ce1287e` (isolated EJS integration), `3548a02` (isolated evaluator build), `451818f` (isolation), `f33f342` (runtime security review), `0e51fd6` (engine stack), `9fb05fa` (OpenSSL), `00168d4` (QuickJS) and `34a7256` (app baseline).

| Area | Checkpoint |
| --- | --- |
| Completed work | Added bounded, redacted format metadata to the debug probe. The locked and trial APKs passed the offline format and request-policy tests. The flag is false, and the restored locked APK and approval prompt were verified on-device. [Format probe](LIVE_FORMAT_PROBE.md) |
| Verified device results | Three approved submissions on the Infinix X6837 (Android 13 / API 33, 4 KB) returned titles and durations in 5,818–5,971 ms. All six requests returned HTTP 200 over verified TLS 1.3. All three isolated readiness workers exited and closed their pipes. The live extractor returned zero eligible formats and invoked no player challenges. |
| Packaging and size | The locked ARM64 debug APK is 58,557,910 B, with a 77,835 KiB installed directory and 73,147 KiB private app data. Both APKs passed 16 KB ZIP alignment and matched all 86 native files from the prior checkpoint. Dependency pins are unchanged. |
| Known limitations | Positive format enumeration is verified with synthetic input. The cause of the empty live format lists is unresolved, and live EJS compatibility remains unverified. API 29, real 16 KB and release security qualification remain required before distribution. |
| Next approval gate | Review a narrowly scoped diagnostic for the zero-format responses. A first media download requires an eligible live format and separate owner approval. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
