# Development status

**Current checkpoint: final Alpha release preparation** (December 18, 2026; owner-requested and approved; **stopped before permanent signing: nothing signed with the release key, installed, tagged or published**). The previous checkpoint (Alpha compatibility verification, `a3f8566`) is in the [status history](STATUS_HISTORY.md).

- **Version:** `26.0c.12-alpha.1`, code 2 ([release notes](releases/26.0c.12-alpha.1.md), [changelog](../CHANGELOG.md)). If publication moves to another day, the name, notes and changelog move with it.
- **Approved by the owner:** the license and source-distribution review, the FFmpeg source as a release asset, the Licenses page wording and the logo wording (RB-02, RB-03, DEC-03 closed).
- **Added with the approval:** the full GPL-3.0 text in the APK (About, Licenses) and as a release asset, and exact source links and digests in the [release notes](releases/26.0c.12-alpha.1.md) and [THIRD_PARTY_NOTICES](../THIRD_PARTY_NOTICES.md#source-distribution-requirements).
- **Pipeline rehearsal (debug key, on `43b59b1`):** the whole `-Execute` path passed, including the build, signing, APK checks and the copies of the engine ZIPs, FFmpeg source and `LICENSE`; output in `build/release/REHEARSAL-26.0c.12-alpha.1/`, not a release. The clean-tree dry run passed on the pushed tree.
- **Signing procedure:** only the signed APK itself, with its application ID and signature, can be tested ([RELEASE_SIGNING](RELEASE_SIGNING.md#release-procedure)).
- **Checks:** 403 JVM tests, 0 failures; `assembleRelease` and `lintRelease` pass (15 warnings, 1 hint); `check_release_apk.py`, the 16 KB check (67 ELF files) and the API-29 check pass; 10 of 10 release inputs verify, 59 build-input tests pass; the APK's GPL text is byte-identical to `LICENSE`. Unsigned APK 19,062,761 B, SHA-256 `98b2a86a…5b22`.
- **Not verified:** this build has not been installed or run anywhere, so the changed Licenses page has not been seen on a screen. The emulator results belong to the earlier candidate.
- **Next:** the owner's dry run and signing run; then, each needing approval, testing the signed APK, the tag and publication.

---

**The app today** — `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned. Up to two downloads can run at once by preference (one by default). Earlier behaviour is otherwise unchanged.
