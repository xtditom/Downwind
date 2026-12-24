# Development status

**Current checkpoint: Alpha 2 published** (December 24, 2026; owner-approved; **published as a GitHub pre-release**). The previous checkpoint (in-app app updates) is in the [status history](STATUS_HISTORY.md).

- **Release:** [`26.0c.18-alpha.1`](https://github.com/xtditom/Downwind/releases/tag/v26.0c.18-alpha.1), version code 3, seven assets. The tag is on `13d0791`, the commit the APK was built from. Application ID and permanent certificate unchanged.
- **APK:** 19,158,205 B, SHA-256 `a557f7c568ab658c23aec03d95ff064706b83f5cd918800042a584983606cc9b` ([record](RELEASE_SIGNING.md)). The owner signed it; nothing was rebuilt, re-signed or re-tested for publication.
- **Publication checks:** as a draft, every asset's size and SHA-256 on GitHub equalled the local file, and the manifest matched the APK, certificate, version and tag commit. Once public, the page and all seven files downloaded without signing in, and the releases feed listed the tag.
- **Upgrade on the Infinix, passed before publication:** over the first Alpha with ADB, keeping settings, History and the saved file ([method and limits](TESTING.md#signed-release-upgrade)).
- **Open:** [DEF-19](BACKLOG.md#def--unresolved-defects), the first link check after installing fails; a known issue in the release text.
- **Not verified:** [VG-44](BACKLOG.md#vg--verification-gaps) (installing by hand, playback, the update check after publication), [VG-43](BACKLOG.md#vg--verification-gaps) (an in-app update needs the next release), [VG-42](BACKLOG.md#vg--verification-gaps) and the device runs [RB-04 to RB-07](BACKLOG.md#rb--release-blockers).
- **Registration:** unregistered for now; Full Distribution deferred ([DEC-29](BACKLOG.md#dec--pending-owner-decisions), [record](RELEASE_ENGINE.md#android-developer-verification)).
- **Next:** no milestone is started; each needs the owner's approval.

---

**The app today** — `arm64-v8a`, Android 10+. The published Alpha is [`26.0c.18-alpha.1`](https://github.com/xtditom/Downwind/releases/tag/v26.0c.18-alpha.1). Up to two downloads can run at once by preference (one by default). Earlier behaviour is otherwise unchanged.
