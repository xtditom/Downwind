# Development status

**Current milestone** — Phase 1.2E.26 made `release` the downloader and hardened the build and engine updates.

*What changed.*
- `release` carries the engine: ARM64 only, app-wide R8, no JavaScript engine, probes or fixtures. `internal` is the same build signed with the debug key. Debug keeps the placeholder UI and probes.
- A downloaded engine must solve a known `n` and `sig` challenge in the sandbox before activation, and again after a WebView or app update.
- Gradle verifies dependency signatures and checksums.

*Measured (ARM64).* Release APK 18.0 MB unsigned, from 39.6 MB without R8. Installed code on the Infinix 36,607 KiB, from 57,727. Static 16 KB check passed.

*Evidence.*
- 30 JVM tests passed. `lintDebug` and `lintRelease` each report 21 findings in existing categories. The new APK check passes the release APK and fails the first R8 build.
- Infinix, debug build: the engine check passed the bundled and signed 2026.12.06 engines and rejected a throwing solver, altered answers and the Phase 1.2E.25 strict-mode defect. Engine recovery and sandbox refusal tests passed; one opt-in case was skipped.
- Infinix, release APK with debug-key signature, live: listing, 720p in the background, force-stop and resume, cancel, signed update, recheck after reinstall, 144p and rollback passed. Saved files were byte-identical to earlier exports.
- API 29 emulator (x86_64, WebView 74): listing and update were refused cleanly. The ARM64 engine did not run there.
- Fixed during the phase: app-wide R8 had removed both JNI callbacks while the build still succeeded.

*Device state.* The earlier debug and test APKs and the settings were restored, the 24 earlier exports are unchanged, and three test exports remain in `Downloads/Downwind`. The restored app's Python files come from the test builds.

Not committed. [Release engine](RELEASE_ENGINE.md) · [Engine updates](ENGINE_UPDATES.md) · [JavaScript sandbox](JAVASCRIPT_SANDBOX.md)

**Open release blockers** — signing key, license and notice review, no ARM64 run on Android 10, no 16 KB or Android 14+ device, the prototype UI. [Full list](RELEASE_ENGINE.md#open-blockers)

**Next step** — Owner review of the uncommitted changes. Recommended next milestone, which needs approval: release readiness. Decide signing-key custody, review licenses and add in-app notices, and run the release APK on ARM64 Android 10, a 16 KB environment and Android 17.

Earlier checkpoints are in the [status history](STATUS_HISTORY.md).

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
