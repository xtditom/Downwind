# Development status

**Current milestone** — Phase 1.2B.2, embedded Python feasibility. The offline probe passed. Phase 1.2A was approved at `17c0f3a` on `main`. The original app baseline is `34a7256`.

| Area | Checkpoint |
| --- | --- |
| Completed work | Verified the CPython 3.14.10 ARM64 release with Cosign and built the offline debug probe with NDK r28c and the full cached Temurin JDK 25. The repeat Gradle build reused its configuration cache with all 37 tasks up to date. [Probe build and provenance](PYTHON_PROBE.md) |
| Verified functionality and tests | Automated ADB UI testing on the Infinix X6837 (Android 13, API 33, ARM64, 4 KB pages) passed twice in one app process. JNI loaded, Python initialized on the worker and evaluated `6 * 7` to 42, and the subprocess import and APK-installed helper passed. Both runs captured separate streams, returned exits 0 and 7, reaped the timed-out child with exit -9, then launched another successfully. The app displayed both passes. No owner-run tests were used. |
| Packaging and size | The ARM64-only debug APK is 50,860,256 bytes, up 21,197,703 bytes from the engine-free ARM64 control with matching native packaging (29,662,553 bytes). The original four-ABI debug APK was 29,730,070 bytes. The installed package directory was 62,119 KiB, with 60,217 KiB of extracted Python data measured separately. All 74 inspected ELFs had 16 KB LOAD alignment, and APK alignment verification passed. |
| Known limitations | The device run covered the offline probe on one Android 13 device. API 29 device behavior, a 16 KB device run and release behavior remain untested. No download or media engine has been integrated. |
| Next approved task | Phase 1.2B.2 covered the offline feasibility probe only. The next engine compilation stage and any live network tests await owner approval. The OpenSSL update remains separate. [Engine research](ENGINE_RESEARCH.md) |

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
