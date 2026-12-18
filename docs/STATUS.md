# Development status

**Current checkpoint: final Alpha release preparation** (December 18, 2026; owner-requested; **committed locally, not pushed; nothing signed, installed, tagged or published**). The previous checkpoint (Alpha compatibility verification, `a3f8566`, pushed December 18 with approval) is in the [status history](STATUS_HISTORY.md).

- **Version:** `26.0c.12-alpha.1`, code 2 ([release notes](releases/26.0c.12-alpha.1.md), [changelog](../CHANGELOG.md)). If publication moves to another day, the name, notes and changelog move with it.
- **License review:** added the missing notices for the libraries built into CPython and attached the FFmpeg source to the release ([THIRD_PARTY_NOTICES](../THIRD_PARTY_NOTICES.md)). Licenses page wording updated. **Awaiting the owner's confirmation** (RB-02, RB-03).
- **Signing procedure corrected:** only the signed APK itself, with its application ID and signature, can be tested ([RELEASE_SIGNING](RELEASE_SIGNING.md#release-procedure)).
- **Checks on this tree:** 402 JVM tests, 0 failures; `assembleRelease` and `lintRelease` pass (15 warnings, 1 hint); `check_release_apk.py`, the 16 KB check (67 ELF files) and the API-29 check pass; 10 of 10 release inputs verify. Unsigned APK 19,050,244 B, SHA-256 `8e7f07e3…9f8e`.
- **Not verified:** this build has not been installed or run anywhere, so the changed Licenses page has not been seen on a screen. The emulator results belong to the earlier candidate.
- **Next, each needing approval:** confirm the review and wording; push; dry run on the pushed tree; the owner's signing run; test the signed APK; tag and publication.

---

**The app today** — `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned. Up to two downloads can run at once by preference (one by default). Earlier behaviour is otherwise unchanged.
