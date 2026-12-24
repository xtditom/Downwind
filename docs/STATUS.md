# Development status

**Current checkpoint: Alpha 2 release preparation** (December 24, 2026; owner-approved; **prepared, approved for commit and push; not signed, tagged or published**). The previous checkpoint (in-app app updates, committed up to `fea57f2`) is in the [status history](STATUS_HISTORY.md).

- **Release:** `26.0c.18-alpha.1`, version code 3, the second public Alpha. Application ID and permanent certificate unchanged. `26.0c.12-alpha.1` users install it by hand.
- **Prepared:** the version in [gradle.properties](../gradle.properties), the [changelog](../CHANGELOG.md), the [release text](releases/26.0c.18-alpha.1.md) (the APK SHA-256 is filled in after signing), the [in-app notes](releases/26.0c.18-alpha.1.notes.txt) and the README. The README still links to the published Alpha.
- **Owner decision ([DEC-29](BACKLOG.md#dec--pending-owner-decisions)):** publish unregistered for now; Full Distribution registration deferred after Google refused the package name under a Limited Distribution account ([record](RELEASE_ENGINE.md#android-developer-verification)).
- **Checks on the PC, `fea57f2` plus the version change:** `ReleaseIdentityTest` and `assembleRelease` pass; the APK reports code 3, the new name, API 29 to 37 and `arm64-v8a`; `check_release_apk.py` and the 16 KB check (67 ELF files) pass; unsigned APK 19,148,397 B; release build inputs 10 of 10 verified; a schema 2 manifest was written from a renamed copy of the unsigned APK. The release script's preflight, run without a keystore, failed only on the uncommitted tree and the missing keystore.
- **Reused, not rerun:** the 448 JVM tests, lint and device runs of the app-updates checkpoint. The signing script runs the JVM tests and release lint again. No dependency, pin or packaging rule changed since `26.0c.12-alpha.1`, so the [notices review](../THIRD_PARTY_NOTICES.md) stands.
- **Not verified:** the signed APK; a hand install over `26.0c.12-alpha.1` keeping settings, History and files; [VG-43](BACKLOG.md#vg--verification-gaps).
- **Next:** the owner signs with [Release-Alpha.ps1](RELEASE_SIGNING.md#release-procedure) on the date in the name (otherwise move the date in every file above). Then, each needing approval: install the signed file over the published Alpha; fill in the SHA-256; tag and publish as a draft first; then point the README's download link, checksum, scan report and compatibility table at the new release.

---

**The app today** — `arm64-v8a`, Android 10+. The published Alpha is [`26.0c.12-alpha.1`](https://github.com/xtditom/Downwind/releases/tag/v26.0c.12-alpha.1). Up to two downloads can run at once by preference (one by default). Earlier behaviour is otherwise unchanged.
