# Development status

**Current checkpoint: first public Alpha published** (December 18, 2026; owner-approved). [`26.0c.12-alpha.1`](https://github.com/xtditom/Downwind/releases/tag/v26.0c.12-alpha.1), version code 2, is a public GitHub **pre-release**. The previous checkpoint (release preparation, signing and the device check) is in the [status history](STATUS_HISTORY.md).

- **Source:** tag `v26.0c.12-alpha.1` on `ea79025`, the commit the signed APK was built from. The APK was not rebuilt or re-signed.
- **Assets:** the APK, `SHA256SUMS.txt`, `release-manifest.json`, the two engine ZIPs, the FFmpeg source and `LICENSE`. APK SHA-256 `c02ff3dd2414c55a94fcc2bece34121bcb02780917fa058a7e5eece2b8e8b60b`; certificate SHA-256 in [RELEASE_SIGNING](RELEASE_SIGNING.md).
- **Verified after publication, without signing in:** the page and the source archive load; all seven assets download; the five files in `SHA256SUMS.txt` match; `SHA256SUMS.txt` and the manifest are byte-identical to the local ones; the downloaded APK carries the release certificate; the tag resolves to `ea79025`; every link in the release text returns 200, and so do the repository's `main` Privacy Policy (the in-app link) and third-party notices.
- **Device evidence for this exact APK:** one physical phone, Android 13 (see the history entry for what ran and what did not).
- **Known limits of the Alpha:** RB-04 and RB-05 device runs, and physical Android 14+ and 17 runs, are pre-Beta requirements ([DEC-25](BACKLOG.md#closed)); the second offline key copy is VG-38.
- **Next:** nothing is approved. Collect reports from Alpha users, then plan the pre-Beta work from the [BACKLOG](BACKLOG.md).

---

**The app today** — `arm64-v8a`, Android 10+. The public Alpha is [`26.0c.12-alpha.1`](https://github.com/xtditom/Downwind/releases/tag/v26.0c.12-alpha.1). Up to two downloads can run at once by preference (one by default). Earlier behaviour is otherwise unchanged.
