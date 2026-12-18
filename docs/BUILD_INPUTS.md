# Build inputs

The pieces a build needs that are **not in Git**. They sit in `.native-work/` (ignored by Git) on the owner's machine. This document says what each one is, where it comes from, how to check it and how to get it back. The machine-readable list is [tools/build-inputs/manifest.json](../tools/build-inputs/manifest.json); the tool is [tools/build-inputs/build_inputs.py](../tools/build-inputs/build_inputs.py). Created in Phase 1.2E.31.0 (December 12, 2026).

The approved inputs are backed up to the owner's Google Drive (owner-only access) through a synchronized folder; see [Backup to Google Drive](#backup-to-google-drive) for what was and was not verified. **The fresh-clone build and byte-for-byte reproducibility have not been run or verified** ([RB-08, RB-09](BACKLOG.md#rb--release-blockers)).

## Rules

- A build input is identified by its **SHA-256**, not by its name or date. The tool checks every file against the manifest and never overwrites a file whose bytes differ.
- The manifest holds no credentials, signed URLs, machine paths, private file contents or cloud access details. Anything restricted is excluded ([restricted material](#restricted-material)).
- The public build must not depend only on the owner's private storage ([public builds](#public-builds-without-the-private-drive)).
- A change to a pinned version needs the verification [AGENTS.md](../AGENTS.md#owner-approval) requires. Update the manifest and this document in the same change, then prepare a new archive version. Never edit an archive.

## Commands

Run from the repository root with any Python 3.10 or later. Standard library only.

```powershell
python tools/build-inputs/build_inputs.py verify --scope release    # the files a release build reads
python tools/build-inputs/build_inputs.py verify --scope all        # every inventoried file
python tools/build-inputs/build_inputs.py scan [--detail]           # sensitive-content scan, by file and category
python tools/build-inputs/build_inputs.py sanitize --staging <folder outside the repository>   # redacted copies for tier C
python tools/build-inputs/build_inputs.py backup [--dry-run]       # the everyday command: new or changed approved inputs as versioned ZIPs
python tools/build-inputs/build_inputs.py pack --archive tier-a-release-inputs --out <folder outside the repository> [--staging <folder>]   # .tar.gz, for the optional encrypted route
python tools/build-inputs/build_inputs.py check <archive>.zip|.tar.gz     # integrity of an archive
python tools/build-inputs/build_inputs.py restore <archive>.zip|.tar.gz [--dest <folder>] [--dry-run]
python -m unittest test_build_inputs                               # from tools/build-inputs
pwsh -File tools/build-inputs/Protect-Archives.ps1 -Mode Plan       # optional encryption helper: see below
```

`verify` prints OK, MISSING, MISMATCH or UNLISTED per entry and exits with an error if anything in scope is wrong. `restore` is built to be safe to run on a nearly full or shared disk ([safeguards](#restore-safeguards)). If a different file is already there, it reports the conflict, writes nothing and exits with an error. Move the old file aside by hand and run it again.

### Restore safeguards

Added in E31.0 after the first restore read the first block of a file again and again until the scratch disk was full (no `.native-work/` file was touched, and the scratch folder was cleaned). Each point has a regression test ([results](#verification-results)).

- **One pass, bounded copy.** Each member is opened once per pass and copied through a function that stops at the declared size. A stream that repeats or never ends is refused at the declared size, a short stream is an error, and the byte count written never exceeds the archive's own listing.
- **Limits before writing.** At most 5,000 members, 2 GiB per file, 4 GiB per archive and names of at most 240 characters. The archive is read and hashed completely (against its sidecar, `FILES.sha256` and the manifest) before the first file is written.
- **Free space.** Restore adds up the bytes it still has to write, requires that plus 256 MiB of margin and refuses before writing anything. `--dry-run` runs the same checks. Files already present and identical are not counted.
- **Interrupted or partial restores.** A file is written to `<name>.restoring`, flushed, hashed, then published without replacing anything. If the disk fills, or the process is interrupted, the partial file is removed and the earlier files stay complete. A temporary file left by a killed process is removed on the next run. Running restore again completes the job.
- **Unsafe names.** Rejected: absolute paths, `..`, drive letters and backslashes, empty or repeated separators, control characters and `<>:"|?*`, names ending in a dot or space, Windows device names, names that differ only by case, and over-long names.
- **Links and types.** Only regular files and hard links to an **earlier regular file** are accepted (identical bytes are stored once). Symbolic links, directories, devices, links to a later member, a missing member, a metadata member or another link are refused.
- **Existing files.** A different file, a directory or a symbolic link at a target is a conflict that stops the restore before any write. A file that appears while restoring is never replaced. A symbolic link or junction in the destination path that leads outside it is refused.

## Release and internal builds

`assembleRelease` and `assembleInternal` (and debug) read these from `.native-work/` through the `prepare*PythonProbe` Gradle tasks ([build script](../app/build.gradle.kts)): the CPython archive, the FFmpeg, OpenSSL, QuickJS-NG and QuickJS evaluator archives, the three wheels and the `media-fixtures` folder. Gradle needs the folder to exist; only debug packages the fixtures. The production variants verify the QuickJS and evaluator archives and then package neither ([TD-01](BACKLOG.md#td--technical-debt)).

The OpenSSL libraries are verified against the archive's digests, then the production variants let Android Gradle Plugin strip their symbol table when packaging, so the hash of `libcrypto_python.so` and `libssl_python.so` inside a `release` or `internal` APK differs from the pinned one (the loaded image is identical; [RELEASE_ENGINE](RELEASE_ENGINE.md#size)). Debug packages them unchanged.

Also required, and **not** under `.native-work/`: Android SDK 37, the SDK-managed NDK `28.2.13676358` (Windows toolchain), a full JDK 25 that includes `jlink`, PowerShell 7 and Python 3 for the checks. See the [testing guide](TESTING.md) and [Python probe](PYTHON_PROBE.md#build-and-run).

Roles in the table below: `release` is read by every APK build; `verification` is used for manual authenticity checks only; `diagnostics` and `experimental` are used only by opt-in debug flags; `tooling` is not read by the APK build.

## Inventory

196 files are under the manifest in tiers A and B (195 recorded then, plus `ffmpeg-source`, added December 18, 2026 and not yet in any backup); tier D entries are listed for completeness. Each digest was measured on December 12, 2026 and compared with the digests the project documents already recorded: where a document records one, it matched. The earlier audit counted 13 of 17 input files with a recorded digest and four fixtures missing; the correct figures are **12 of 17 with five fixtures missing** (`aac.mp4`, `av1.mp4`, `combined.mp4`, `opus.webm`, `vp9.webm`), and the manifest now records all of them.

| ID | Path under `.native-work/` | What | Size | SHA-256 | Tier | Role | Recoverability |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `cpython-android` | `inputs/python-3.14.10-aarch64-linux-android.tar.gz` | CPython 3.14.10 for Android arm64, the embedded interpreter and its native support libraries (3.14.10) | 1 file, 23,027,305 B | `423c80b957330cf0ebb92b9b20f2294c292144a441bdb0ceb8c69d14928e569b` | A | release | Redownloadable |
| `cpython-android-sigstore` | `inputs/python-3.14.10-aarch64-linux-android.tar.gz.sigstore` | Sigstore bundle that authenticates the CPython archive (checked with Cosign, not by Gradle) (3.14.10) | 1 file, 7,259 B | `bbd27cdf1fe4e91707b3bdadaf31b831ec27c7df03dd1e588c32bafd5780e732` | A | verification | Redownloadable |
| `ffmpeg-source` | `inputs/ffmpeg-8.1.4.tar.xz` | Unmodified upstream FFmpeg source (8.1.4), attached to the GitHub release; no build needs it | 1 file, 11,782,376 B | `8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac` | A | release | Download from ffmpeg.org |
| `ffmpeg-android-zip` | `downloads/ffmpeg-8.1.4-android-arm64-api29.zip` | FFmpeg and FFprobe 8.1.4 for Android arm64 (libffmpeg.so, libffprobe.so, shared libraries, notices) (8.1.4) | 1 file, 2,224,911 B | `f9cbdeae849a3288e4ea8f1967122dde2e15d89d2f5167399ac9fb9503fd9555` | A | release | Preserved copy only; Rebuildable, not proven byte-identical |
| `openssl-android-zip` | `downloads/openssl-3.5.10-android-arm64-api29.zip` | OpenSSL 3.5.10 libcrypto and libssl for Android arm64, used by the embedded Python (3.5.10) | 1 file, 3,742,066 B | `4ab71c7f442b54a0b5a73f029a84bf676936464901a602da5653c7d6ecc5b309` | A | release | Preserved copy only; Rebuildable, not proven byte-identical |
| `quickjs-ng-zip` | `downloads/quickjs-ng-0.18.0-android-arm64-api29.zip` | QuickJS-NG 0.18.0 command-line build; verified by the release build, packaged only in debug (0.18.0) | 1 file, 451,107 B | `1c6000f4bb5b9b70ce5ae9d2da927018a85f1115313ed3dbb8dcb90604ce2735` | A | release | Preserved copy only; Rebuildable, not proven byte-identical |
| `quickjs-evaluator-zip` | `downloads/quickjs-evaluator-ba8db47-android-arm64-api29.zip` | QuickJS-NG isolated evaluator library; verified by the release build, packaged only in debug (ba8db47) | 1 file, 403,097 B | `e5ecc9bd3a3caf8f74424afb68873621bbb0f3396289474ad88ec9e45b9236c2` | A | release | Preserved copy only; Rebuildable, not proven byte-identical |
| `wheel-yt-dlp` | `python-wheels/yt_dlp-2026.11.23-py3-none-any.whl` | yt-dlp 2026.11.23, the bundled extractor (2026.11.23) | 1 file, 3,186,416 B | `e9188e0c559905f7ee05acc1ba0b6fb3f310e7565bf6dea5f62b5300e0775e35` | A | release | Redownloadable |
| `wheel-yt-dlp-ejs` | `python-wheels/yt_dlp_ejs-0.8.0-py3-none-any.whl` | yt-dlp-ejs 0.8.0, the challenge solver scripts (0.8.0) | 1 file, 53,443 B | `79300e5fca7f937a1eeede11f0456862c1b41107ce1d726871e0207424f4bdb4` | A | release | Redownloadable |
| `wheel-certifi` | `python-wheels/certifi-2026.11.20-py3-none-any.whl` | certifi 2026.11.20, the CA bundle (2026.11.20) | 1 file, 127,913 B | `7422df25243767b9877031a2248cb14d09ddac9beee846f4cef3d5c9191d488f` | A | release | Redownloadable |
| `wheel-records` | `python-wheels` | PyPI release metadata, PEP 740 attestation bundles and provenance records for the three wheels (2026.11.23 / 0.8.0 / 2026.11.20) | 9 files, 262,461 B | per-file digests in the [manifest](../tools/build-inputs/manifest.json) | A | verification | Regenerable |
| `media-fixtures` | `media-fixtures` | Seven one-second media fixtures. The release build requires the folder to exist; only debug packages the files (generated) | 7 files, 71,631 B | per-file digests in the [manifest](../tools/build-inputs/manifest.json) | A | release | Regenerable |
| `quickjs-ng-source` | `inputs/quickjs-ng-ba8db47.tar.gz` | QuickJS-NG source at ba8db47, built only for the allocation diagnostics (-PdownwindEvaluatorDiagnostics) (ba8db47) | 1 file, 931,551 B | `3d5a8705df6a2b1b5ba93641711682872570c3722c210f99e4f68979f3f9dadf` | A | diagnostics | Redownloadable |
| `v8-xt-build10` | `v8-device-e11/xt` | Node.js 24.24.0 libnode.so (V8 13.6) for Android arm64, headers, licenses and the build evidence of XT-VM build #10 (Node.js 24.24.0, build #10 (XT-VM)) | 165 files, 123,475,578 B | per-file digests in the [manifest](../tools/build-inputs/manifest.json) | B | experimental | Preserved copy only; Rebuildable, not proven byte-identical |
| `v8-fixtures-e7` | `v8-device-e7/fixtures` | Four trusted EJS-derived JavaScript fixtures for the V8 device probe (generated) | 4 files, 4,802,458 B | per-file digests in the [manifest](../tools/build-inputs/manifest.json) | B | experimental | Regenerable |
| `cosign` | `tools/cosign-windows-amd64.exe` | Cosign v3.1.6, checks the CPython sigstore bundle (3.1.6) | 1 file, 192,786,944 B | `0a5abb35f16b18266d6f3991cb69f8933c4449c1eafb475ae57bde554b273ddf` | D | tooling | Redownloadable |
| `sigstore-tuf` | `tools/sigstore-tuf` | Sigstore TUF root cache used by Cosign (cache) | 6 files, 19,620 B | per-file digests in the [manifest](../tools/build-inputs/manifest.json) | D | tooling | Regenerable |
| `ndk-r28c-linux-zip` | `ffmpeg-preflight/android-ndk-r28c-linux.zip` | Linux NDK r28c archive used by the native engine build scripts on CI or a Linux VM (the APK build uses the SDK-managed Windows NDK) (r28c (28.2.13676358)) | 1 file, 722,261,334 B | `dfb20d396df28ca02a8c708314b814a4d961dc9074f9a161932746f815aa552f` | D | tooling | Redownloadable |

The meaning of the last column: *Redownloadable* from a public upstream and checkable by digest. *Regenerable* by a script in this repository, but the output is not proven byte-identical. *Rebuildable, not proven byte-identical* means a build exists and can be repeated, but a second build has not been shown to give the same bytes. *Preserved copy only* means these exact bytes exist only as the local copy and its archive. The four CI archives and the V8 library are both: the exact bytes are preserved only, and a rebuild is possible but unproven. The CI artifacts expired after three days.

### Provenance and restoration, per input

- **`cpython-android`**. Needed by: assembleDebug, assembleRelease, assembleInternal. Source: https://www.python.org/ftp/python/3.14.10/python-3.14.10-aarch64-linux-android.tar.gz, authenticated with the sigstore bundle below. Revision: CPython release 3.14.10. *Restore:* Download from python.org, then verify the digest and the bundle (docs/PYTHON_PROBE.md). *Scan:* Reviewed: the private keys are CPython's own public test fixtures under lib/python3.14/test/certdata, shipped upstream in the signed archive. Not Downwind secrets.
- **`cpython-android-sigstore`**. Needed by: manual authenticity check. Source: https://www.python.org/ftp/python/3.14.10/python-3.14.10-aarch64-linux-android.tar.gz.sigstore. Revision: CPython release 3.14.10. *Restore:* Download next to the archive from python.org.
- **`ffmpeg-android-zip`**. Needed by: assembleDebug, assembleRelease, assembleInternal. Source: https://github.com/xtditom/Downwind/actions/runs/47068641294 (Build native engines #1, artifact 15700506987, component ffmpeg). Revision: Downwind 21362e6608971fbdb3df4af45588c89a5011fa92, ffmpeg-8.1.4.tar.xz. *Restore:* Restore from the private archive. The CI artifact expired (3-day retention). A rebuild by the workflow is possible; byte identity with this file is not proven (docs/NATIVE_BUILD.md).
- **`openssl-android-zip`**. Needed by: assembleDebug, assembleRelease, assembleInternal. Source: https://github.com/xtditom/Downwind/actions/runs/47114564080 (Build native engines #4, component openssl). Revision: Downwind fa046f49da81fb343f7e78ea3263214e41fa5dfa, OpenSSL 3.5.10. *Restore:* Restore from the private archive. A rebuild by the workflow is possible; byte identity is not proven (docs/OPENSSL_PROBE.md).
- **`quickjs-ng-zip`**. Needed by: assembleDebug, assembleRelease, assembleInternal. Source: https://github.com/xtditom/Downwind/actions/runs/47078002873 (Build native engines #2, artifact 15705156791, component quickjs). Revision: QuickJS-NG v0.18.0 d7215b0ad3fc2c562e8317fd9bca058fd4863804, Downwind 418f69ba26cadec4129dd7898dcea18e5011fa92. *Restore:* Restore from the private archive. A rebuild by the workflow is possible; byte identity is not proven (docs/QUICKJS_PROBE.md).
- **`quickjs-evaluator-zip`**. Needed by: assembleDebug, assembleRelease, assembleInternal. Source: https://github.com/xtditom/Downwind/actions/runs/47169818409 (Build native engines #5, component quickjs-evaluator). Revision: QuickJS-NG ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed, Downwind 3548a0286eb407679ca09ccbc9ca64784c1f29fd. *Restore:* Restore from the private archive. A rebuild by the workflow is possible; byte identity is not proven (docs/QUICKJS_EVALUATOR.md).
- **`wheel-yt-dlp`**. Needed by: assembleDebug, assembleRelease, assembleInternal. Source: https://pypi.org/project/yt-dlp/2026.11.23/ (PEP 740 attestation checked, docs/ENGINE_PROBE.md). Revision: PyPI yt-dlp 2026.11.23. *Restore:* Download the wheel from PyPI and compare the digest. *Scan:* Reviewed: client keys written in the public upstream extractor source (cybrary, googledrive, shahid, stacommu, wrestleuniverse). Not Downwind secrets.
- **`wheel-yt-dlp-ejs`**. Needed by: assembleDebug, assembleRelease, assembleInternal. Source: https://pypi.org/project/yt-dlp-ejs/0.8.0/ (PEP 740 attestation checked, docs/ENGINE_PROBE.md). Revision: PyPI yt-dlp-ejs 0.8.0. *Restore:* Download the wheel from PyPI and compare the digest.
- **`wheel-certifi`**. Needed by: assembleDebug, assembleRelease, assembleInternal. Source: https://pypi.org/project/certifi/2026.11.20/ (PEP 740 attestation checked, docs/ENGINE_PROBE.md). Revision: PyPI certifi 2026.11.20. *Restore:* Download the wheel from PyPI and compare the digest.
- **`wheel-records`**. Needed by: manual authenticity check. Source: Written by tools/native-probe/Prepare-PythonWheels.ps1 from PyPI and its attestations. Revision: PyPI release records. *Restore:* Run tools/native-probe/Prepare-PythonWheels.ps1 (network), or restore from the private archive.
- **`media-fixtures`**. Needed by: assembleDebug, assembleRelease, assembleInternal. Source: Generated locally with the pinned FFmpeg by tools/native-probe/New-MediaFixtures.ps1. Revision: tools/native-probe/New-MediaFixtures.ps1. *Restore:* Restore from the private archive. Regenerating works, but the output is not proven byte-identical, so digests would change.
- **`quickjs-ng-source`**. Needed by: assembleDebug with -PdownwindEvaluatorDiagnostics=true. Source: GitHub source archive of that commit; the signed commit authenticates the contents (docs/QUICKJS_EVALUATOR.md). Revision: QuickJS-NG ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed. *Restore:* Download the commit archive from GitHub. Archive bytes are not guaranteed stable, so compare the digest, or restore from the private archive.
- **`v8-xt-build10`**. Needed by: assembleDebug with -PdownwindV8DeviceProbe=true, V8 device tests. Source: docs/NODE_ANDROID_BUILD.md and docs/V8_DEVICE_QUALIFICATION.md; the folder carries its own SHA256SUMS and evidence. Revision: Node.js v24.24.0 source with the Downwind recipe at fc78327da69fcf4ac282eee3a281cc2f49470939. *Restore:* Restore from the private archive. A rebuild takes about 2 hours and two builds of the same source differed (docs/NODE_ANDROID_BUILD.md). Not shipped.
- **`v8-fixtures-e7`**. Needed by: assembleDebug with -PdownwindV8DeviceProbe=true. Source: Generated locally from the pinned yt-dlp-ejs wheel. Revision: tools/diagnostics/prepare_v8_fixtures.py with the pinned wheels. *Restore:* Restore from the private archive. Regeneration is possible; byte identity is not proven (later fixture sets differ in size).
- **`cosign`**. Needed by: manual authenticity check. Source: https://github.com/sigstore/cosign/releases/tag/v3.1.6, digest published upstream (docs/PYTHON_PROBE.md). Revision: sigstore/cosign v3.1.6. *Restore:* Download from the release page and compare the digest.
- **`sigstore-tuf`**. Needed by: manual authenticity check. Source: Created by Cosign on first use. Revision: tuf-repo-cdn.sigstore.dev. *Restore:* Cosign recreates it.
- **`ndk-r28c-linux-zip`**. Needed by: tools/native-build/build-*.sh on Linux. Source: Official Google download, SHA-1 and SHA-256 recorded in docs/NATIVE_BUILD.md. Revision: android-ndk-r28c-linux.zip. *Restore:* Download from Google and compare the digests in docs/NATIVE_BUILD.md.

### Fixtures

Seven one-second media files. They are not documented elsewhere, so their digests are recorded here.

| File | SHA-256 |
| --- | --- |
| `aac.m4a` | `63e604e6ee64ce86a17d98514ecf88ad3495dc5acdf28a38c8bd3d891a04620a` |
| `aac.mp4` | `c6520ce1f4b5f5124a0fc5aa1b51ed70a2235cc2d164e2d2ea47f92dc8a5229f` |
| `av1.mp4` | `d570d1bbf32c6b73d79b720b8564363aff4f6d4737134233d8b591103cc5a90b` |
| `combined.mp4` | `63d5d8c3bd2205c2e327a290009cc95637d392e0cb247b6f064647f8fc590d9f` |
| `h264.mp4` | `2f511199976bad43d1e169f926adc66cd7b914c8bef22904bc0128ddeb7c0d73` |
| `opus.webm` | `277e384f550e51e28b2cafa8cf25e4b92b92f2099c5e4178f51a1a0811b81370` |
| `vp9.webm` | `0a4c005c8cebb0ad09b6e9ce90d0b0e2afb23dabea88c96c18daa029020d3f9b` |

### Wheel provenance records

| File under `python-wheels/` | SHA-256 |
| --- | --- |
| `certifi.bundle.json` | `813160bb58657b35dd15ed08be8bb13148461ea6acdde6605df91f1176355d23` |
| `certifi.provenance.json` | `99d29b015af8fd9b21b1b99cb2fa3542c51c9290644e763d809a811a910dfe03` |
| `certifi.release.json` | `ed1cd535b2dfd4a8336c63d859221f402b90eb4eb1cced0d28596530107da376` |
| `yt-dlp-ejs.bundle.json` | `3da43609cb1b6911887ca64eee40e008445869c36767b2aeee33f016d8baadd5` |
| `yt-dlp-ejs.provenance.json` | `be9fb1cfaf8df0235cbd976ab39de38b1b7796377db2897341847fffb7236bbe` |
| `yt-dlp-ejs.release.json` | `6169d71753ceb893c760e3e9a93344925388a2b715841856b3c5f6914318938e` |
| `yt-dlp.bundle.json` | `937238199273f89026142d0ac92e17222c953f8df4cc93fe3fc7f1329ee9f36f` |
| `yt-dlp.provenance.json` | `a9e20db0e478a95d81fda37cc110db9b0fa38d1335af287d6090b54819b74931` |
| `yt-dlp.release.json` | `143805644f4054e0db3c2b60a5eba482357488fc08010d86659df78b48b05c68` |

## Tiers

| Tier | Meaning | Handling now |
| --- | --- | --- |
| **A** | Release build inputs, verification material and the diagnostics source | Prepared as a versioned local archive, to be kept permanently in private storage |
| **B** | Costly or hard to reproduce development artifacts | Prepared as a separate local archive, long-term private storage |
| **C** | Selected development evidence | Approved and prepared as a local archive ([Tier C](#tier-c)); retention per entry |
| **D** | Disposable or reproducible working material | Kept where it is. **No clean-up is authorised** |

Restricted material sits outside the tiers.

### Tier A

Thirteen entries, 27 files, 46,271,536 B before compression (the thirteenth, `ffmpeg-source`, is not in the existing backup). See the inventory. Everything in it is either an upstream artifact or a build of public upstream source.

### Tier B

The experimental XT-VM build #10 of Node.js 24.24.0 (`libnode.so`, V8 13.6) with the headers, licences, scripts, patches and build evidence that came with it, and the four fixtures its device probe needs. It is not shipped ([why](RELEASE_ENGINE.md#javascript-runtime)); it is the reference runtime for V8 device tests. `libnode.so` is 104,642,792 B with SHA-256 `6ce9505b3a553612e1df1cd9be022519e80a3240e9313630d33e9595a519199a`, which matches the digest in [V8 device qualification](V8_DEVICE_QUALIFICATION.md). The folder's own `SHA256SUMS` (`505170ae24ae0123cd5ef66be61ce334a2f10c376a11b0f7185f06490cbb8849`) lists its files.

**Decided by the owner (DEC-11, closed):** only this build is preserved. Other `libnode.so` builds exist in `.native-work/` and are **not** in any archive: build #9 (Node 24.23.0, two different libraries, one built on GitHub and one on the VM), the GitHub-built build #10, and a third-party library copied from another app (`js-runtime-e3/ytdlnis-libnode.so`). They stay in Tier D, and clean-up is not authorized. **Retention: long term**, until the owner approves another V8 qualification or drops V8 work.

### Tier C

Approved by the owner as proposed (DEC-10, closed) and prepared as `downwind-tier-c-e30-evidence-v1.tar.gz`: 10 files, 37,525,301 B before compression.

| Entry | Content | Retention |
| --- | --- | --- |
| `restore-point-e30-final` | The final E30 `internal` build installed on the Infinix (18,998,619 B), the restore point of the owner's phone | Until the next release candidate is approved |
| `restore-point-e30-before` | The owner's installed app before E30 (18,520,445 B), the earliest restore point of the E30 work | Until E31 closes |
| `e30-baseline-records` | Five baseline records as they are: README, APK digests, frame statistics, idle memory and startup | Until a later benchmark replaces them |
| `e30-device-records-sanitized` | Three device records, **redacted copies** (below) | Until the same device state is recorded again |

**What was left out, and why.** `final-build.txt` and `build.log` (they hold machine paths and add nothing), the trivial device settings file, every other per-phase APK (Tier D), and **all screenshots** (about 169 MB of device screenshots and downloaded test media; some show the owner's phone).

**Sanitized copies.** `build_inputs.py sanitize` reads the original, checks its recorded SHA-256, applies fixed rules and writes the redacted file to a staging folder outside the repository and outside `.native-work/`. The rules replace the install directory under `/data/app`, the per-install Android user id, file names that contain the owner's own video ids (the public sample video id stays), and local drive and `file:///` paths. If the result still matches a residual pattern, the tool refuses. The manifest records both digests, so the staged copy and its original can each be verified. Verify the Tier C scope with `verify --scope C --staging <folder>`; without `--staging` the sanitized files are reported as SKIPPED.

**Scan allowances (reviewed).** The two APKs contain, by design, the public client keys of the bundled yt-dlp sources (2 `aws-access-key` and 10 `google-api-key` look-alikes per APK) and the synthetic fixture `var _yt_player = {};` of the tracked engine self-check (1 `third-party-player-code` hit per APK). No third-party player code is present. Both entries carry that reason in the manifest. Warnings: 2 Windows-style paths per APK from the Android build tools' metadata.

### Tier D and clean-up candidates

Measured on December 12, 2026 on this machine, 7,270 MB in 44,771 files. The classes below do not overlap (a file counts in the first matching class), except the duplicates line. **Nothing was moved or deleted, and no clean-up is authorized.** Space is an upper bound until each folder is reviewed.

| Class | Files | Size |
| --- | --- | --- |
| APK files (75, of which 42 are distinct; includes the two kept in Tier C) | 75 | 3,241 MB |
| Node source tree (redownloadable from nodejs.org; the pinned digest is in [Node build](NODE_ANDROID_BUILD.md)) | 34,297 | 720 MB |
| Linux NDK archive (redownloadable) | 1 | 689 MB |
| `libnode.so` copies, besides the Tier B file (not preserved by decision DEC-11) | 11 | 649 MB |
| ELF and APK audit extractions, wheel and artifact reviews | 1,812 | 246 MB |
| Cosign and its TUF cache (redownloadable) | 7 | 184 MB |
| Screenshots and downloaded test media | 416 | 169 MB |
| Branding virtual environment (regenerable) | 2,356 | 41 MB |
| Logs, scripts, CI downloads of earlier phases and other records, not classified | 5,601 | 1,175 MB |
| **Byte-identical duplicates** (files of 256 KiB or more; keep one copy of each) | 407 | **2,235 MB** |

The duplicates are the safest saving, because nothing is lost: the copies are identical, mostly the same APK or library repeated in per-phase folders. The classes above the unclassified line add up to about 5.9 GB of 7.1 GB, but they include APKs and logs that some phase document may cite by path. A clean-up first needs a restore from the Drive copy, checked on a clean location ([VG-25](BACKLOG.md#vg--verification-gaps)) ([DEC-09](BACKLOG.md#dec--pending-owner-decisions)).

## Restricted material

Stays on this machine, is excluded from every archive (also an encrypted one) and is not listed with digests:

- Third-party YouTube player JavaScript and its private replay fixtures: `actual-player-e16/private`, `live-player-e17-followup/private`, `live-player-e17-capture/private`, `sandbox-e25/replay-assets` (27 files, 24 MB). The debug replay tests read them ([TD-08](BACKLOG.md#td--technical-debt)).
- Private device screenshots, signed media URLs, tokens, cookies, credentials, signing keys and logs that have not been reviewed.

`pack` refuses to write archives inside the repository, scans every file it packs and leaves out any file with a blocking finding (private key material, cloud or API tokens, cookie headers, signed media URLs, session cookies, third-party player code). The scan reports by file and category and never prints a match.

### Scan results of December 12, 2026

195 files of tiers A and B, plus the Tier C archive (two APKs, scanned from their members), including the inside of zip, wheel, apk and tar members. No file was excluded.

- **Reviewed and allowed** (named in the manifest with the reason): CPython's own public test certificates and keys under `lib/python3.14/test/certdata` (15 findings in `cpython-android`), and client keys written in the public yt-dlp extractor source (6 findings in `wheel-yt-dlp`).
- **Warnings, included:** 44 Windows-style user paths inside upstream CPython test and pip files, three password-protected zip members and one recursive test tar in CPython's test data that could not be scanned. All are upstream test data.
- The Tier B folder had no finding, including its build logs.
- Tier C: no blocking finding. The allowed findings and warnings are explained [above](#tier-c).

An earlier run flagged eight cloud-key look-alikes in `libnode.so`; they were base64 text, and the rule now requires the key to stand alone.

## Archives prepared

Written to a private folder next to the clone (`Downwind-private-backups/E31.0/`, not synced), each with a `.tar.gz.sha256` file, a `.files.sha256` list of every member and a `.info.json` record. Deterministic: the same inputs and Python version gave the same archive digest on a second run (checked for Tier B). Prepared against Git commit `82d439f2d75cbeb1fc78ba3ade45c68584436203` with the E31.0 changes not yet committed. A different zlib could give a different archive digest, so the per-file list is the authority. Tiers A and B embed the manifest digest from before the Tier C entries were added (`769b752c…`); `check` says so and the per-file digests still match. They were not rebuilt for that.

| Archive | Tier | Files | Bytes before compression | Archive bytes | SHA-256 |
| --- | --- | --- | --- | --- | --- |
| `downwind-tier-a-release-inputs-v1.tar.gz` | A | 26 (0 stored as links) | 34,489,160 | 33,971,549 | `c6dc2105ac03cfae8f189ca9704995dc59a2bd309a6be14475f55d266d70b01a` |
| `downwind-tier-b-v8-xt-build10-v1.tar.gz` | B | 169 (3 stored as links) | 128,278,036 | 37,746,837 | `57bfddfb2689b0f30ac6e7ba34ce6e5ecd9c4e7830dba192a73ffe35cd5761ed` |
| `downwind-tier-c-e30-evidence-v1.tar.gz` | C | 10 (0 stored as links) | 37,525,301 | 33,818,648 | `a403f970afd6509d252b013d034cc772ec8afd7e2aac3b0e1090ede4fe648174` |

Total before encryption: 105,537,034 bytes of archives. The encrypted files will be a little larger.

**Plain and encrypted copies.** The three `.tar.gz` archives are kept in the private folder, untouched. The owner encrypted each with GnuPG (below) and the encrypted v1 files are in the cloud folder. Tiers A and B hold public upstream artifacts and build outputs of public source; Tier C holds the owner's own builds and sanitized device records. None holds restricted material.

### Verification results

Recorded December 12, 2026. Nothing was uploaded and `.native-work/` was only read.

- `verify --scope all`: 20 of 20 entries OK, 1 skipped (the sanitized entry needs `--staging`); with `--staging`: 4 of 4 Tier C entries OK.
- `check` passed for all three archives with the revised single-pass inspector.
- `restore --dry-run`, then a real restore of all three archives into an empty folder outside `.native-work/`: 205 files. An independent PowerShell hash comparison against the live files found no difference in the 202 files that exist there; the other three are the sanitized copies, which differ from their originals by design. A second restore wrote nothing and left no `.restoring` file.
- **59 unit tests pass**, all on temporary folders. They include the repeated-chunk incident (an endless or repeating stream is stopped at the declared size, and each file is opened a bounded number of times whatever its size), a refusal for too little free space before any write, an exactly-enough case, a full disk in the middle of a restore, an interrupted restore and its rerun, a stale temporary file, a truncated archive, every unsafe-name class, case collisions, each hard-link variant, size limits, existing-file and symbolic-link conflicts, and the sanitizer's rules and refusal. The ZIP side adds: a first run that writes a read-only, checked version and leaves no scratch file, restoration with the normal tool, "unchanged" detection against ZIP and encrypted versions, a new version without touching the old one, a dry run, stopped runs, folder rules, the restricted-material guard, and hostile ZIPs (unsafe names, links, encrypted or unlisted members, damaged data, limits). One symbolic-link test is skipped where the platform has no links.
- **ZIP backup, run for real against a scratch folder** (the real cloud folder was only read): a dry run on the real folders reported all three archives "unchanged since v1" (the encrypted v1 list matches the current inputs). A full run into an empty scratch copy of the three category folders took about 40 s and wrote Tier A 34,024,996 B (26 files), Tier B 37,966,311 B (169 files) and Tier C 33,823,290 B (10 files); a rerun wrote nothing; `check` passed for all three; restoring all three gave 205 files, of which 202 equal the live originals (the other three are the sanitized copies); and a plain `Expand-Archive` of one ZIP matched its `_backup/FILES.sha256`. The scratch folder was deleted. The sanitized copies were regenerated into the default staging folder.
- `Protect-Archives.ps1`: parsed without errors; Plan mode run on the real folders; Verify, Stage (with `-WhatIf` and for real), the no-overwrite refusal and tamper detection were run on a **dummy file** encrypted with a throwaway random passphrase that was never the owner's and was discarded, in a scratch folder that was deleted. The interactive Encrypt and Decrypt modes were **not** run, because they need the owner's passphrase; their command line is the same as the dummy test's apart from the prompt.

## Backup to Google Drive

**Policy (owner decision, December 12, 2026).** Approved, non-sensitive development artifacts are backed up as ordinary versioned ZIP archives, with no encryption. Access to the Google Drive account is owner-only. Encryption is optional ([below](#optional-encryption)). Restricted material never leaves the machine ([restricted material](#restricted-material)).

**What is verified and what is not.**
- *Owner-reported:* Google Drive for desktop is configured on the owner's machine to synchronize the cloud folder, the synchronization finished, and the three encrypted v1 archives passed encryption, decryption and SHA-256 verification locally.
- *Checked here, locally:* the three `.gpg` files in the cloud folder match their checksum files and are byte-identical to the private copies. The ZIP workflow below ran against a scratch folder, not the real cloud folder.
- *Not verified:* what Google Drive holds online, and a restore **from** the cloud copy on a clean location. That gap is [VG-25](BACKLOG.md#vg--verification-gaps). Nothing here claims an independently verified cloud restoration.

### The everyday command

From the repository root, with Python 3.10 or later:

```powershell
python tools/build-inputs/build_inputs.py backup --dry-run    # show what would be written
python tools/build-inputs/build_inputs.py backup              # write it
```

For each approved archive in [the manifest](../tools/build-inputs/manifest.json) (Tier A, B and C) it:

1. Checks that every listed input exists with its recorded SHA-256 (the sanitized evidence is regenerated from its originals into a private staging folder first). A missing or changed input stops it before anything is written.
2. Compares the file list with the newest version already in the cloud folder, **ZIP or encrypted**. Nothing changed means "unchanged since vN" and no new file, so nothing is duplicated.
3. Otherwise scans the files (a file with a blocking finding is left out; a required one stops the run), writes `downwind-<id>-v<N+1>.zip` in a private scratch folder, re-reads and checks it, and only then copies it into the category folder together with `.files.sha256` and, last, `.zip.sha256`. The copies are marked read-only. It never overwrites or deletes a version.

Everything is chosen from the manifest, so `.native-work/` is never copied as a whole, and the sanitized evidence and exclusions are the reviewed ones. A second guard refuses any path under the restricted folders or any key, keystore or cookie file name. Drive for desktop then uploads new files by itself. The default folders sit next to the clone (`Downwind-cloud-backup/`, `Downwind-private-backups/work` and `…/staging`) so no machine path is recorded; `--cloud`, `--work`, `--staging` and `--archive <id>` override them. The scratch and staging folders must stay outside the synchronized folder.

| Category folder in `Downwind-cloud-backup/` | Archive | Retention |
| --- | --- | --- |
| `01-Release-Build-Inputs` | Tier A | Permanent |
| `02-Experimental-Native-Builds` | Tier B (XT-VM V8 build #10 only) | Long term |
| `03-Development-Evidence` | Tier C | Per entry ([Tier C](#tier-c)) |

Each ZIP keeps the files at their paths relative to `.native-work/`, plus `_backup/FILES.sha256` (every file's SHA-256) and `_backup/INFO.json`. Next to it: `<name>.zip.sha256` and `<name>.files.sha256`.

### Versions and retention

A version is immutable. A changed input makes `-v2`, and so on; v1 stays. Retention says when the owner may *consider* removing a version, never that anything is removed automatically. Drive keeps deleted files in its trash for about 30 days, which is not a backup. The existing encrypted v1 files stay as they are; a ZIP is created only when the content changes.

### Restoring

On any machine with Python 3.10 or later and the repository:

1. Download the version's `.zip` and `.zip.sha256` from Drive into an empty folder outside the clone and compare `Get-FileHash <name>.zip` with the `.zip.sha256`.
2. `python tools/build-inputs/build_inputs.py check <name>.zip` (every file against the list and the manifest).
3. `python tools/build-inputs/build_inputs.py restore <name>.zip --dry-run`, then without `--dry-run`. The default destination is the clone's `.native-work/`. The tool refuses unsafe names, checks free space, never overwrites a different file and can be rerun after an interruption.
4. `python tools/build-inputs/build_inputs.py verify --scope release`, then the [testing guide](TESTING.md#build-and-unit-checks).

Without the repository, any unzip works: `Expand-Archive <name>.zip -DestinationPath <folder>`, then compare each file with `_backup/FILES.sha256` (`Get-FileHash`). Ignore the `_backup` folder. The files are then at the same relative paths as under `.native-work/`. To restore an encrypted v1 archive, see below.

### Optional encryption

Kept for material the owner would rather not store in the clear. It is **not** part of the normal workflow. [`Protect-Archives.ps1`](../tools/build-inputs/Protect-Archives.ps1) encrypts the `.tar.gz` archives that `pack` writes with GnuPG (AES-256, salted and iterated key derivation), using the `gpg` that ships with Git for Windows. It never asks for, receives or stores a passphrase: GnuPG asks for it at its own prompt. **Never type it in a chat, command line, script or repository file.** The owner's three v1 archives were made this way, so their passphrase is the owner's to keep; a lost passphrase makes them unreadable (the plain archives remain in the private folder).

```powershell
pwsh -File tools/build-inputs/Protect-Archives.ps1 -Mode Plan       # what it would do
pwsh -File tools/build-inputs/Protect-Archives.ps1 -Mode Encrypt    # passphrase entered at the GnuPG prompt
pwsh -File tools/build-inputs/Protect-Archives.ps1 -Mode Verify     # checksums and OpenPGP structure, no passphrase
pwsh -File tools/build-inputs/Protect-Archives.ps1 -Mode Decrypt -Name <archive name> -DecryptTo <empty folder> [-Restore -RestoreTo <folder>]
pwsh -File tools/build-inputs/Protect-Archives.ps1 -Mode Stage      # copies encrypted files into the cloud folder (asks to confirm)
```

Decrypt checks the encrypted file's digest, decrypts, compares with the recorded plaintext digest, runs `check` and optionally `restore`. It also looks for the encrypted file in the cloud folder, so a download placed there works. Manual equivalent: `gpg --output <name>.tar.gz --decrypt <name>.tar.gz.gpg`, then `check` and `restore` as above.

### Synchronization risks

Google Drive for desktop **synchronizes** the folder: a change or deletion on one side is applied to the other, so a deleted or damaged file in `Downwind-cloud-backup/` can disappear online too. This is synchronization, not a separate backup, whichever of Drive's modes the owner uses. Mitigations:

- Backups come from `.native-work/` and the private folder; both stay in place, and no clean-up is authorized ([DEC-09](BACKLOG.md#dec--pending-owner-decisions)).
- Backup files are read-only, the tools never overwrite, rename or delete, and versions only grow.
- Do not share the folder or create link sharing; work only through `backup`, not inside the synchronized folder.
- Before any clean-up, restore one version from Drive on a clean location and compare it ([VG-25](BACKLOG.md#vg--verification-gaps)).

## Public builds without the private Drive

Most inputs can be had from public sources: the CPython archive and its signature, the three wheels and the QuickJS source. The four CI archives and the V8 library cannot: their artifacts expired. A public builder can re-run the reviewed [workflow](../.github/workflows/build-native-engines.yml) for the pinned commits (the revisions are in the provenance list), which needs owner approval per run and gives archives that are **not proven identical** to the preserved ones. The alternative is to publish the four archives and their digests as reviewed release assets of this repository. Both are choices for the owner ([DEC-14](BACKLOG.md#dec--pending-owner-decisions)), tied to the licence review ([RB-02](BACKLOG.md#rb--release-blockers)). Until one is chosen, the private archive is the only way to the exact bytes. DEC-14 is assigned to **Build prep**.

### Still needed for a public, reproducible build

- DEC-14: a public source for the four CI archives (re-run the reviewed workflow, or publish them with their digests as reviewed release assets).
- A rebuild shown to give the same bytes as the preserved archives, or an explicit statement that it does not ([VG-23](BACKLOG.md#vg--verification-gaps), [RB-08](BACKLOG.md#rb--release-blockers)). Two V8 builds of one source already differed.
- A fresh-clone build using only the manifest, these procedures and public sources. **Not run.** Nothing in E31.0 claims it ([RB-09](BACKLOG.md#rb--release-blockers)).
- [TD-01](BACKLOG.md#td--technical-debt): the release build still asks for three inputs it never packages.

## Not inventoried

Left out on purpose; none is a build input of `release`:

- Phase evidence folders (logs, JSON records, screenshots, per-phase APKs, ELF extractions): see [Tier C](#tier-c) and [Tier D](#tier-d-and-clean-up-candidates).
- The Node.js source tree and other extracted sources.
- Helper scripts that only exist in `.native-work/` (device checks, probe drivers, the APK checks). They are not tracked and not archived. Whether to track, regenerate or drop each is [TD-09](BACKLOG.md#td--technical-debt).
- The folders `reference` (the baseline starter project and APK), `branding-venv` and `inspection`.
