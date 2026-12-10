# Development status

**Current milestone** — Phase 1.2E.24 makes internal-build downloads recoverable.

*What happens now.* A job interrupted by process death, Android's time limit or a transient failure keeps its verified partial data in a private journal. When the app is reopened, it offers **Resume** or **Discard**.
- Partial bytes are reused only when itag, size, `lmt`, the HTTP validator and a 64 KiB overlap all match; otherwise that stream restarts.
- A user cancel is sticky and removes the job's data and its own pending entry.
- Publication recovery never makes a second copy and touches only the job's own entries.
- No signed URLs are stored.

*Evidence.*
- Offline: device tests passed for interruption, cancellation, a changed source, publication recovery and process death during transfer, processing and publication.
- Live: on the Infinix, the approved 720p video was force-stopped at 18.3 MB through the internal build and resumed from that offset with fresh URLs. The saved file was byte-identical to the earlier export.

*Release assessment.* `libnode` is not suitable for public release. Qualify JavaScriptSandbox next. The other engines are current. The release build lacks an ABI filter, signing and app-wide R8.

Not committed. [Evidence](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e24-persistent-download-recovery) · [Release engine](RELEASE_ENGINE.md)

**Next step** — Owner review of the uncommitted changes. Recommended next milestone, which needs approval to add the `androidx.javascriptengine` dependency: qualify JavaScriptSandbox as the release JavaScript runtime with offline fixture parity and one live challenge, then measure size without `libnode`. Still open: release path and signing, live `sig` challenges, Android 10 runtime, actual 16 KB runtime and Android 14+ foreground-service limits.

Earlier checkpoints are in the [status history](STATUS_HISTORY.md).

Future coding agents must read this checkpoint before starting milestone work and update it when completing each approved milestone. Record actual results, limitations and the next task's approval status. See the [roadmap](ROADMAP.md) for acceptance criteria and the [testing guide](TESTING.md) for verification steps.
