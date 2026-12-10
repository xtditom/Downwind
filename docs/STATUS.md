# Development status

**Current milestone** — Phase 1.2E.25 replaced the internal build's `libnode` V8 runtime with AndroidX JavaScriptSandbox 1.1.1, which runs challenges in the installed WebView's isolated sandbox.

*Result.* Qualified on the Infinix X6837 (WebView 160). The internal ARM64 APK fell from 74.7 MB to 39.9 MB, and installed code from 195,095 to 57,955 KiB. Player evaluation fell from about 4.8 s to 1.2–1.4 s.

*Evidence.*
- Offline: eight fixtures, including three real-player replays, gave the same answers as the V8 worker. Timeout, cancellation and heap limit ended the sandbox and the next job recovered.
- Live: listing, 720p download, force-stop and resume, signed update to yt-dlp 2026.12.06, 144p download and rollback passed. Saved files were byte-identical to earlier exports.
- Fixed during the phase: the sandbox compiles in strict mode, which broke EJS 0.9.0 on the updated engine. Source now runs through an indirect `eval`.

*Trade-offs.* The app no longer controls JIT or the V8 version, and there is no CPU limit or second admission check inside the runtime process. Devices without a capable WebView are refused; none was tested.

Not committed. [Evidence](JAVASCRIPT_SANDBOX.md) · [Release engine](RELEASE_ENGINE.md)

**Next step** — Owner review of the uncommitted changes, including the security trade-offs. Recommended next milestone, which needs approval: the release path. Give `release` the engine with an ARM64 filter and R8 rules, add an offline solve to the engine compatibility check, and test API 29 and an unsupported WebView. Still open: signing and license review, live `sig` challenges, actual 16 KB runtime and Android 14+ foreground-service limits.

Earlier checkpoints are in the [status history](STATUS_HISTORY.md).

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
