# Development status

**Current checkpoint: Alpha 2 signed and upgrade-checked** (December 24, 2026; owner-approved; **signed by the owner; not tagged or published**). The previous checkpoint (in-app app updates, committed up to `fea57f2`) is in the [status history](STATUS_HISTORY.md).

- **Release:** `26.0c.18-alpha.1`, version code 3, the second public Alpha. Application ID and permanent certificate unchanged. `26.0c.12-alpha.1` users install it by hand.
- **Signed APK:** built from `13d0791a99f020f175b10eee3c387bb22789738a` (pushed), SHA-256 `a557f7c568ab658c23aec03d95ff064706b83f5cd918800042a584983606cc9b`, 19,158,205 B; checksums, signer, version and source commit verified ([record](RELEASE_SIGNING.md)). The files are in `build/release/26.0c.18-alpha.1/`, which is not in Git.
- **Upgrade on the Infinix, passed:** over the published Alpha with ADB, keeping settings, History and the saved file; update check, lookup and download worked ([method and limits](TESTING.md#signed-release-upgrade)). The phone now holds only the signed release.
- **Found:** the first link check after each install failed with `network_error` and a later try got past it ([DEF-19](BACKLOG.md#def--unresolved-defects), both Alphas). Added to the release text as a known issue.
- **Owner decision ([DEC-29](BACKLOG.md#dec--pending-owner-decisions)):** publish unregistered for now; Full Distribution registration deferred ([record](RELEASE_ENGINE.md#android-developer-verification)).
- **Not verified:** installing by hand from a file manager, with Play Protect; playback; [VG-43](BACKLOG.md#vg--verification-gaps).
- **Next, each needing approval:** commit and push these records; tag `v26.0c.18-alpha.1` on `13d0791` (the manifest's source commit, not a later one); publish the [release text](releases/26.0c.18-alpha.1.md) as a draft first, with every asset; then point the README's download link, checksum, scan report and compatibility table at the new release.

---

**The app today** — `arm64-v8a`, Android 10+. The published Alpha is [`26.0c.12-alpha.1`](https://github.com/xtditom/Downwind/releases/tag/v26.0c.12-alpha.1). Up to two downloads can run at once by preference (one by default). Earlier behaviour is otherwise unchanged.
