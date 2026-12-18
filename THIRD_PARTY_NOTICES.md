# Third-party notices and licensing position

Downwind's own source code is licensed under the **GNU General Public License, version 3 or later** ([LICENSE](LICENSE), the unmodified text from gnu.org). This file records what the Alpha bundles and the licensing position. It is the project's desk review, **not legal advice**; the in-app Licenses page shows the same components with the license texts the app carries. Review status and open items: [RB-02](docs/BACKLOG.md#rb--release-blockers) and [RELEASE_ENGINE](docs/RELEASE_ENGINE.md#open-blockers).

## Bundled components

| Component | Version | License | How it is used and combined |
| --- | --- | --- | --- |
| CPython | 3.14.10 | PSF-2.0 | Embedded interpreter, loaded in the app process |
| libffi, bzip2, XZ Utils (liblzma), Zstandard, SQLite | 3.4.4, 1.0.8, 5.4.6, 1.5.7, 3.53.4 | MIT, bzip2, public domain, BSD-3-Clause, public domain | Built into CPython's extension modules in the official Android package (versions from its `Android/android.py`) |
| HACL*, Expat, libmpdec, mimalloc and other code CPython incorporates | as in CPython 3.14.10 | MIT, BSD and similar | Built into CPython; texts in CPython's `Doc/license.rst` (HACL* from its file headers) |
| yt-dlp | 2026.11.23 | Unlicense | Python package run by the interpreter |
| yt-dlp-ejs | 0.8.0 | Unlicense, MIT and ISC (as declared in the package) | Python package with bundled scripts, run in the JavaScript sandbox |
| certifi | 2026.11.20 | MPL-2.0 | CA bundle, unmodified |
| FFmpeg and FFprobe | 8.1.4 | LGPL-2.1-or-later (build checked: GPL, version 3 and nonfree parts disabled) | Separate executables (`libffmpeg.so`, `libffprobe.so`) run as child processes |
| OpenSSL | 3.5.10 | Apache-2.0 | Shared libraries used by the interpreter |
| AndroidX, Jetpack Compose, Kotlin, Guava | see `gradle/verification-metadata.xml` | Apache-2.0 | Libraries in the app |
| Checker Framework annotations | with Guava | MIT | Annotations only |
| Manrope (Latin subset) | | OFL-1.1 | Interface font. A subset is allowed; the license declares no Reserved Font Name |
| Material Symbols (four icons) | | Apache-2.0 | Interface icons |

## Text verification against upstream (December 16, 2026)

The license texts the APK carries were compared byte for byte (or, where stated, after normalizing whitespace) with the upstream copy at the pinned version, fetched from the project's own repository or site. Digests are SHA-256 prefixes of the bundled file.

| Bundled text | Compared with | Result |
| --- | --- | --- |
| FFmpeg `COPYING.LGPLv2.1` (`246041b6…`) and `LICENSE.md` (`2e1d16c7…`) | FFmpeg tag `n8.1.4` | Identical. FFmpeg's LGPL copy differs from gnu.org's current text only in wording the FSF revised (not an altered license) |
| OpenSSL `LICENSE.txt` (`7d5450cb…`) | tag `openssl-3.5.10` | Identical (Apache-2.0) |
| BeeWare `LICENSE` (`5ed9f6b9…`) | `beeware/cpython-android-source-deps` at the pinned recipe commit `5521f2c1…` | Identical (MIT, the Android build recipe) |
| CPython `LICENSE.txt` (`b0e25a78…`) | tag `v3.14.10` | Identical (PSF-2.0 and the historical licenses) |
| yt-dlp wheel `LICENSE` | unlicense.org | Unlicense text, same words (the wheel links `http`, upstream `https`) |
| yt-dlp-ejs wheel `LICENSE` | `yt-dlp/ejs` tag `0.8.0` | Unlicense text; the package declares `Unlicense AND MIT AND ISC`. The ISC (meriyah) and MIT (astring) notices are carried **inside** `lib.min.js` of the wheel, which we ship unmodified; the upstream `package.json` pins meriyah 6.1.4 and astring 1.9.0 |
| certifi wheel `LICENSE` | MPL-2.0 header | The wheel carries only the MPL notice header, not the license text. **Fixed:** the MPL-2.0 text from mozilla.org (`3f3d9e00…`) is now bundled and shown beside it |
| Apache-2.0 (`809fa1ed…`) and Checker Framework MIT (`e90eaa08…`) | The copies inside the AndroidX and checker-qual archives | Taken from those archives |
| Manrope `OFL.txt` (`58172e0c…`) | Recorded in [RELEASE_ENGINE](docs/RELEASE_ENGINE.md#bundled-icons) at subsetting | Unchanged since |

**Added December 18, 2026.** The review above had missed the third-party code built into CPython's native modules, whose notices the APK did not carry (the bundled `LICENSE.txt` is CPython's own licence only). Now bundled and listed on the Licenses page:

| Bundled text | Taken from | Check |
| --- | --- | --- |
| `CPython-incorporated.txt` | `Doc/license.rst` at CPython `v3.14.10`, from "Licenses and Acknowledgements for Incorporated Software" to the end | Verbatim section |
| `libffi-MIT.txt`, `xz-COPYING.txt`, `zstd-BSD.txt`, `bzip2-LICENSE.txt` | the `LICENSE` or `COPYING` file at libffi `v3.4.4`, xz `v5.4.6`, zstd `v1.5.7`, bzip2 `bzip2-1.0.8` | Byte-identical to upstream |
| `HACL-MIT.txt` | header of `Modules/_hacl/Hacl_Hash_SHA3.c` at CPython `v3.14.10` | Comment markers removed |
| `SQLite.txt` | written by the project: SQLite is public domain | Not an upstream file |

Not found: separate `NOTICE` files in the dependency archives (searched for `NOTICE`, `LICENSE` and `COPYING` entries in all 175 runtime archives; only license texts exist). Not covered by this comparison: the licenses of yt-dlp's own dependencies beyond the wheels listed.

## Compatibility with GPL-3.0-or-later (desk review, December 15, 2026)

- **Apache-2.0** (AndroidX, Compose, Kotlin, Guava, OpenSSL 3, Material Symbols) is compatible with GPL version 3. It is not compatible with version 2 only, which is one reason the project is GPL **3**-or-later.
- **MPL-2.0** (certifi) allows combination with GPL code (MPL section 3.3); certifi is unmodified and keeps its own license text.
- **LGPL-2.1-or-later** (FFmpeg) may be combined with GPLv3 code; the libraries ship as separate files that can be replaced, are run as child processes and are unmodified. The FFmpeg source and the build recipe are public: the pinned upstream tarball, the build scripts under `tools/native-build/` and the CI workflow.
- **PSF-2.0, Unlicense, MIT, ISC, BSD, the bzip2 license, public domain and OFL-1.1** are permissive or font licenses that impose notice or naming conditions only; the texts are bundled or listed.

## Source distribution requirements

The release attaches the FFmpeg source next to the APK, because LGPL 2.1 section 4 is met by offering the source from the same place as the binary; a link to ffmpeg.org alone would not clearly meet it.

Anyone who receives the APK is entitled to the **corresponding source** of the GPL-covered code and, for the LGPL FFmpeg, to the FFmpeg source and the means to replace its libraries. The Alpha provides it as follows, all from public material. The owner approved this review and arrangement on December 18, 2026.

1. **App source:** this repository at the release tag `v<version name>`. The tag is created at release time (it needs approval) and the release notes link to it. Keep the repository public for as long as any release is distributed (GPLv3 section 6: at least as long as the binary is offered).
2. **Native engine source:** the exact upstream sources, with the build scripts in this repository (`tools/native-build/`) and the reviewed CI workflow that built the archives. References to give in the release notes:

| Component | Version | Upstream source (verified at build by the scripts) | Built by |
| --- | --- | --- | --- |
| FFmpeg | 8.1.4 | `https://ffmpeg.org/releases/ffmpeg-8.1.4.tar.xz`, SHA-256 `8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac` (attached to the release), signature checked against the FFmpeg release key (fingerprint `FCF986EA…58D8`) | `build-ffmpeg.sh`, NDK r28c (28.2.13676358), unmodified source |
| OpenSSL | 3.5.10 | `https://github.com/openssl/openssl/releases/download/openssl-3.5.10/openssl-3.5.10.tar.gz`, SHA-256 `809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03`, signature checked against the OpenSSL keys; Android recipe from `beeware/cpython-android-source-deps` commit `5521f2c1…` | `build-openssl.sh`, NDK r28c |
| CPython | 3.14.10 | `https://www.python.org/ftp/python/3.14.10/python-3.14.10-aarch64-linux-android.tar.gz`, SHA-256 `423c80b957330cf0ebb92b9b20f2294c292144a441bdb0ceb8c69d14928e569b`, with its Sigstore bundle | Not rebuilt; the official Android build is used |
| yt-dlp, yt-dlp-ejs, certifi | 2026.11.23, 0.8.0, 2026.11.20 | PyPI wheels (pure Python, shipped unmodified), with PEP 740 attestations checked: `https://pypi.org/project/<name>/<version>/`. certifi (MPL-2.0) wheel, its source form, SHA-256 `7422df25243767b9877031a2248cb14d09ddac9beee846f4cef3d5c9191d488f` | Not rebuilt |

   Digests of the built archives are in [`tools/build-inputs/manifest.json`](tools/build-inputs/manifest.json) and the CI run that produced each is recorded there.
3. **Replacing FFmpeg:** the libraries ship as separate files (`libffmpeg.so`, `libffprobe.so`) run as child processes and are unmodified; the notice text explains that a modified build from the same source can replace them.
4. **No written offer needed** while the source is offered on the same page as the binary (the GitHub release links the tag and these references).

**Engine binaries as release assets (owner decision, December 16, 2026).** The exact CI-built archives the release APK was built from are attached to the GitHub release next to the APK, so the engine can be checked and replaced without the private build-input copy:

| Asset | SHA-256 | Source and how it was built |
| --- | --- | --- |
| `ffmpeg-8.1.4-android-arm64-api29.zip` (2,224,911 B) | `f9cbdeae849a3288e4ea8f1967122dde2e15d89d2f5167399ac9fb9503fd9555` | FFmpeg 8.1.4 from the signed upstream tarball, `tools/native-build/build-ffmpeg.sh`, CI run recorded in the manifest |
| `ffmpeg-8.1.4.tar.xz` (11,782,376 B) | `8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac` | Unmodified FFmpeg source from ffmpeg.org; the digest recorded after its signature passed |
| `openssl-3.5.10-android-arm64-api29.zip` (3,742,066 B) | `4ab71c7f442b54a0b5a73f029a84bf676936464901a602da5653c7d6ecc5b309` | OpenSSL 3.5.10 from the signed upstream tarball, `tools/native-build/build-openssl.sh`, CI run recorded in the manifest |

The release also carries `LICENSE`, the full GPL-3.0 text, which the app shows on the Licenses page too. The release carries these files, their entries in `SHA256SUMS.txt` (the script copies them from the verified build inputs and refuses a digest that differs from [`manifest.json`](tools/build-inputs/manifest.json)), and the release notes repeat the source references above and link [NATIVE_BUILD](docs/NATIVE_BUILD.md) for the build instructions. The ZIPs contain the built libraries, the upstream license texts and build records, **not source**. The source is the attached FFmpeg tarball, the upstream OpenSSL release (Apache-2.0 requires no source offer) and the public repository tag with the build scripts; the byte-identity of a rebuild is **not** claimed ([RB-08](docs/BACKLOG.md#rb--release-blockers)).

## Not covered by the software license

The **Downwind name and logo** are project branding. The logo was generated by an AI tool from the project owner's own concept; the process details are the owner's and are not published. The image may not be protected by copyright, and the project makes **no copyright or license claim** over it. This does **not** restrict the GPL: the GPL-3.0-or-later license grants every right in the software, including to modify, build and redistribute it and its source, and nothing about the logo narrows that. The logo files ship with the source only as the app's own artwork ([branding](branding/source), [derived resources](tools/branding/README.md)); anyone who prefers not to use them can replace them in a modified version ([RB-03](docs/BACKLOG.md#rb--release-blockers), [rights check](docs/RELEASE_ENGINE.md#bundled-icons)).

## Still to do

- Re-run the text comparison and this review after every dependency or engine pin change.
