# Development status

**Current checkpoint: final Alpha release preparation** (December 18, 2026; owner-requested and approved; **signed and checked on a device; nothing tagged or published**). The previous checkpoint (Alpha compatibility verification, `a3f8566`) is in the [status history](STATUS_HISTORY.md).

- **Version:** `26.0c.12-alpha.1`, code 2 ([release notes](releases/26.0c.12-alpha.1.md), [changelog](../CHANGELOG.md)). If publication moves to another day, the name, notes and changelog move with it.
- **Approved by the owner:** the license and source-distribution review, the FFmpeg source as a release asset, the Licenses page wording and the logo wording (RB-02, RB-03, DEC-03 closed).
- **Added with the approval:** the full GPL-3.0 text in the APK (About, Licenses) and as a release asset, and exact source links and digests in the [release notes](releases/26.0c.12-alpha.1.md) and [THIRD_PARTY_NOTICES](../THIRD_PARTY_NOTICES.md#source-distribution-requirements).
- **Signed release (the owner's run, December 18):** `ea79025`, APK 19,072,189 B, SHA-256 `c02ff3dd2414c55a94fcc2bece34121bcb02780917fa058a7e5eece2b8e8b60b`; certificate SHA-256 `9c11f56c…0a42` ([RELEASE_SIGNING](RELEASE_SIGNING.md)). Every file in `build/release/26.0c.12-alpha.1/` matches `SHA256SUMS.txt`; the manifest matches the APK; signature v2 and v3, one signer; `check_release_apk.py`, the 16 KB check (67 ELF files) and the API-29 check pass on the signed file. RB-01 closed.
- **Physical device check (owner-approved, physical ARM64):** Realme C25s (RMX3195), Android 13, 4 KB pages, no earlier Downwind install. The installed `base.apk` had the same SHA-256. Passed: first launch and Alpha acknowledgement; profile choice (Advanced), kept after a forced restart with no repeated notice; version, code and date on About and Extras; Privacy page; Licenses page (GPL text identical to `LICENSE`; certifi, yt-dlp and libffi texts opened); live lookup and one 144p download of `jNQXAC9IVRw` (505,929 B, merged); all frames decode on the PC; the file played in the system player (picture seen, audio track running, sound not heard). No crash in logcat.
- **Not covered:** update, pause, cancel, queue, background and share on this build; audio-only; Simple and Full screens; the in-app links to the full documents (they point to the release tag, which does not exist yet).
- **Device left as:** the release APK installed, notifications allowed, one History entry and one new file in `Download/Downwind`.
- **Before this run:** 403 JVM tests, `assembleRelease` and `lintRelease` passed on this source.
- **Next, awaiting the owner's final approval:** commit and push these records; tag `v26.0c.12-alpha.1` on `ea79025`; push the tag; publish the GitHub pre-release.

---

**The app today** — `arm64-v8a`, Android 10+. Unpublished; the signed `26.0c.12-alpha.1` APK is in `build/release/`. Up to two downloads can run at once by preference (one by default). Earlier behaviour is otherwise unchanged.
