# Development status

**Current checkpoint: Alpha compatibility verification** (December 18, 2026; owner-approved plan; **committed locally, not pushed, not tagged, not published**). The previous checkpoint (Release Preparation) is in the [status history](STATUS_HISTORY.md); its commits are on origin/main.

- **Signing key:** created by the owner on December 18, 2026, with two encrypted backups and a tested recovery; one backup is not offline ([VG-38](BACKLOG.md#vg--verification-gaps)). Nobody else has accessed it. No APK is signed with it yet; the certificate fingerprint will be recorded from the first signed APK ([RELEASE_SIGNING](RELEASE_SIGNING.md)).
- **Verified, static:** the release candidate asks for nothing newer than Android 10 (new [`check_native_api_level.py`](../tools/diagnostics/check_native_api_level.py), 67 files).
- **Verified, translated ARM64 emulator, Android 17 only:** offline engine lookup, media, multistream, coordinator and background-service tests, the shortened Android 15 time limit, and one live lookup and 144p download ([results and limits](RELEASE_ENGINE.md#alpha-compatibility-verification-december-18-2026)).
- **Not verified:** nothing ran on a physical device. Android 10 to 12, 14 to 16, native ARM64 on 17, and a real 16 KB kernel (the image emulates 16 KB over 4 KB).
- **Alpha gate** ([DEC-25](BACKLOG.md#closed)): RB-06 and RB-07 passed; RB-04 and RB-05 are accepted limitations. All four need real devices before Beta.
- **Changed:** test-only corrections and a time-limit case in `BackgroundDownloadDeviceTest`; the API check script; documents. No production code. Found and not fixed: [DEF-13](BACKLOG.md#def--unresolved-defects) (P3).
- **Environment:** emulator and image on `D:\Android` ([how](TESTING.md#emulator-on-the-development-pc-translated-arm64)); the emulator is shut down. The owner's phone was not used beyond reading its version, ABI and page size.
- **Next, each needing approval:** push; a clean-tree dry run of `Release-Alpha.ps1`; set the release date; the first signing run; a check of the signed APK on the Infinix; tag and publication. Also open: RB-02 read-through, RB-03 logo wording.

---

**The app today** — `arm64-v8a`, Android 10+. Unpublished; the `release` APK is unsigned. Up to two downloads can run at once by preference (one by default). Earlier behaviour is otherwise unchanged.
