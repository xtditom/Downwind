# Development status

**Current milestone** — Phase 1.2A, media engine dependency research. Research is complete. Phase 1.1 was approved and recorded at `e3cfff0` on `main`. The original app baseline is `34a7256`.

| Area | Checkpoint |
| --- | --- |
| Completed work | Compared upstream engines, wrappers and Android packaging options. Recorded candidate versions, published sizes, provenance and licensing gaps, and an incremental proof of concept in [engine research](ENGINE_RESEARCH.md). |
| Verified functionality and tests | The owner previously built, installed and launched the starter debug app on an Infinix Hot 40 Pro (X6837) running Android 13 (API 33), `arm64-v8a`, with 4 KB pages. Phase 1.2A reviewed source and metadata and produced no new build or device test results. |
| Known limitations | The app shows the starter Compose screen. Media engines have yet to be integrated or tested. Downloads, a custom theme selector and in-app updates are future work. |
| Unresolved decisions | Validate the proposed pins, CPython/OpenSSL linkage and Python-launched child processes in the Android app. Dependency notices, project licensing, backup rules, private release access and 16 KB compatibility remain open. |
| Next approved task | Phase 1.2A was the latest approved task. The proposed next approval is for offline integration and capability checks (stages A–B). Live authorized-media testing comes after review of those results. |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
