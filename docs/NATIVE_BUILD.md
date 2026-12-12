# Android native engine builds

GitHub Actions is the primary Linux builder for FFmpeg/FFprobe, QuickJS-NG and the OpenSSL candidate. An Ubuntu x86-64 VM can run the same scripts after approval. APK builds and physical-device tests stay local.

## Pinned inputs

| Input | Pin and verification |
| --- | --- |
| FFmpeg and FFprobe | Both `8.1.4` from `ffmpeg-8.1.4.tar.xz`. SHA-256 `8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac` was measured after the detached signature passed. The build independently checks the key and signature against FFmpeg's published fingerprint `FCF986EA15E6E293A5644F10B4322F04D67658D8`. [Upstream source, signature and release key](https://ffmpeg.org/download.html#releases) |
| NDK | `r28c` (`28.2.13676358`), `android-ndk-r28c-linux.zip`, 722,261,334 bytes. The official Google HTTPS download matched Google's SHA-1 `a7b54a5de87fecd125a17d54f73c446199e72a64`. Its measured SHA-256 is `dfb20d396df28ca02a8c708314b814a4d961dc9074f9a161932746f815aa552f`. The build enforces length, both digests and the extracted revision. No detached NDK publisher signature was verified. [Official NDK r28c release](https://github.com/android/ndk/releases/tag/r28c) |
| Host and target | GitHub `ubuntu-24.04` x86-64, with the NDK's `aarch64-linux-android29-clang` targeting Android/Bionic `arm64-v8a` API 29. [Runner image](https://github.com/actions/runner-images/blob/main/images/ubuntu/Ubuntu2404-Readme.md) · [NDK toolchain guide](https://developer.android.com/ndk/guides/other_build_systems) |
| Workflow Actions | Checkout `v7.0.1` at `3d3c42e5aac5ba805825da76410c181273ba90b1` and upload-artifact `v7.0.2` at `cf430e030ddbb5b0abf93d22962f4752f3646cd9`. [Checkout commit](https://github.com/actions/checkout/commit/3d3c42e5aac5ba805825da76410c181273ba90b1) · [Upload commit](https://github.com/actions/upload-artifact/commit/cf430e030ddbb5b0abf93d22962f4752f3646cd9) |

## Build and media scope

[`build-ffmpeg.sh`](../tools/native-build/build-ffmpeg.sh) checks the host and disk, authenticates the inputs before extraction, configures one shared build and audits the outputs. The position-independent CLI executables are staged as `libffmpeg.so` and `libffprobe.so` alongside FFmpeg's shared libraries. This fits future APK packaging into the installer-managed native directory. The link wrapper requests 16 KB alignment and sibling resolution through `DT_RUNPATH=${ORIGIN}`. The ELF check enforces AArch64, PIE and the Bionic interpreter for the CLI tools, LOAD alignment, shared-library SONAMEs and an allowlisted dependency graph. Later integration should give yt-dlp the absolute `libffmpeg.so` path so its existing filename substitution finds `libffprobe.so`. [Android linker behavior](https://android.googlesource.com/platform/bionic/+/master/android-changes-for-ndk-developers.md#dt_runpath-support-available-in-api-level-24) · [yt-dlp 2026.11.23 FFmpeg postprocessor](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/postprocessor/ffmpeg.py)

- MP4/M4A and WebM/Matroska support stream-copy merging and remuxing for compatible H.264, AAC, VP9 and Opus streams. Audio extraction can copy AAC to M4A or existing Opus to an Opus file. The native AAC encoder and resampler cover conversion to M4A when required. Keep MP4/H.264/AAC and WebM/VP9/Opus as the initial compatible merge pairs.
- FFprobe includes the JSON writer and stream/format inspection. The build retains local MPEG-TS inspection, the AAC ADTS fixup, `setts` and the filters selected by the CLI itself. The planned yt-dlp downloader handles network access. FFmpeg reads local files and pipes.
- GPL, version-3-only and nonfree options are disabled. The configuration excludes FFplay, devices, network protocols, external media libraries, MP3 encoding, x264, Rubber Band and Aria2. AV1, arbitrary audio transcodes such as conversion to Opus through `libopus`, and advanced yt-dlp postprocessors are outside the initial scope. Restrict future yt-dlp selections to the supported media and processing paths.

## Run after owner approval

The workflow's artifacts expire after three days. The archives the build uses are inventoried, with digests and the run that made them, in [build inputs](BUILD_INPUTS.md).

Once the reviewed workflow is on the default branch, open **Actions → Build native engines → Run workflow**, select `main`, choose the approved component (`ffmpeg`, `quickjs`, `quickjs-evaluator` or `openssl`), and dispatch once. `ffmpeg` remains the default. The workflow runs one component at a time with read-only checkout and no persisted credentials. FFmpeg and OpenSSL have 60-minute timeouts, and both QuickJS jobs have 30 minutes. Each successful run uploads only its own artifact. Failed builds upload available allowlisted diagnostics. Both artifact types expire after three days. [GitHub manual dispatch](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow) · [Evaluator build and approval gate](QUICKJS_EVALUATOR.md)

On an approved Ubuntu 24.04 x86-64 VM, check that Git, Bash, curl, GnuPG, GCC for host tools, GNU Make, unzip, xz, gzip, tar and standard GNU utilities are available. Allow outbound HTTPS to the upstream download hosts. Start with 8 GiB of free disk for a run and its retained working files. The script requires 6 GiB free before downloads, fetches about 700 MiB of pinned archives and caps build parallelism at four jobs. Reduce `DOWNWIND_BUILD_JOBS` to `2` or `1` if memory is limited. Use a work path without whitespace or shell metacharacters. From the checkout root run the same script used by the workflow.

```bash
bash tools/native-build/build-ffmpeg.sh
```

The default work root is `.native-work/ffmpeg-android/`, ignored by Git. An optional first argument replaces it. Each run keeps its own inputs, compiler, build tree, install tree and evidence under `run.*`. The successful tarball is written under `artifacts/`. CI uses a temporary runner directory. Exact binary and archive sizes will come from the first successful build. Later measure the actual APK and installed sizes by build type and ABI.

## Inspect the output

Download the run's `ffmpeg-8.1.4-android-arm64-api29` artifact from the authorized repository. Confirm the workflow and selected commit. Unzip the GitHub download to get `ffmpeg-8.1.4-android-arm64-api29.tar.gz`. Compare its SHA-256 with the build step's printed digest and verify the contents from a fresh directory.

```bash
sha256sum ffmpeg-8.1.4-android-arm64-api29.tar.gz
mkdir ffmpeg-review
tar -xzf ffmpeg-8.1.4-android-arm64-api29.tar.gz -C ffmpeg-review
(cd ffmpeg-review && sha256sum --check --strict SHA256SUMS)
```

| Artifact path | Contents |
| --- | --- |
| `lib/arm64-v8a/` | The two CLI executables and shared FFmpeg libraries with their executable modes preserved by the tarball. |
| `SHA256SUMS` | Digests for the packaged files. Check them for integrity and use the authorized workflow run and pinned source verification to establish provenance. |
| `evidence/` | Source identity, key, detached signature and verification status, NDK and compiler versions, build scripts, configure command and generated settings, enabled components, build logs, ELF reports, dependency graph and file sizes. |
| `licenses/` | Upstream `LICENSE.md` and `COPYING.LGPLv2.1`. The evidence identifies the exact source and records that it is unmodified. |

For a missing tool or low disk, check the runner preflight. A hash or signature mismatch stops the build. Investigate the input against the pinned upstream release before changing a pin. Configure/build failures print the log tail. On a VM, retain the run directory for the full logs. For an ELF failure, inspect the named file's report and dependency graph before approving packaging.

The intended configuration is LGPL-2.1-or-later. Confirm `-buildconf` and `-L` on the target and review the actual linked code and license obligations before distribution. Preserve applicable notices, matching source and build materials, and address replacement or relinking requirements for the chosen distribution. Android runtime validation remains separate. Verify loading from the installed app, both merge paths, audio extraction, JSON results and playback on the approved ARM64 device. API 29 and a verified 16 KB Android environment remain compatibility gates. [FFmpeg licensing checklist](https://ffmpeg.org/legal.html) · [Android 16 KB verification](https://developer.android.com/guide/practices/page-sizes)

## QuickJS-NG source and build

Use **QuickJS-NG `v0.18.0`**, full commit `d7215b0ad3fc2c562e8317fd9bca058fd4863804`. The official HTTPS release and GitHub tag metadata agree. The tag is lightweight, and GitHub reports the commit as unsigned. The full source archive from the commit-specific URL is 910,727 bytes with measured SHA-256 `a49defe70cbcae9226d9fac025af116e87ebae2440dcff1ca3c80b79e1cdef0b`. No publisher signature, published digest or attestation was verified for that archive. The separately listed amalgamation ZIP has its own digest. The build checks the full source archive hash and the shared r28c NDK pins above before extraction. [Official release](https://github.com/quickjs-ng/quickjs/releases/tag/v0.18.0) · [Tag metadata](https://api.github.com/repos/quickjs-ng/quickjs/git/ref/tags/v0.18.0) · [Pinned source archive](https://codeload.github.com/quickjs-ng/quickjs/tar.gz/d7215b0ad3fc2c562e8317fd9bca058fd4863804)

The build uses the NDK's CMake toolchain for `arm64-v8a` at API 29, with the runner's CMake and Ninja and a four-job cap. It builds only the upstream `qjs_exe` target in `MinSizeRel`, linking the QuickJS engine and CLI standard library into one executable. The JavaScript parser, REPL, native CLI helpers and standard modules remain available. The package contains an Android PIE named `libqjs.so`, with no intended bundled library dependencies. The ELF checker enforces 16 KB LOAD alignment, `/system/bin/linker64`, an executable file mode, RELRO, immediate binding, a non-executable stack, no RPATH/RUNPATH, and only Android `libc`, `libm` or `libdl` dependencies. [Pinned CMake configuration](https://github.com/quickjs-ng/quickjs/blob/d7215b0ad3fc2c562e8317fd9bca058fd4863804/CMakeLists.txt) · [Android CMake guide](https://developer.android.com/ndk/guides/cmake)

On an approved Ubuntu 24.04 x86-64 VM with CMake and Ninja already available, run from the checkout root. The working directory defaults to `.native-work/quickjs-android/`. The same 6 GiB free-space preflight applies. The source and NDK downloads total about 690 MiB.

```bash
bash tools/native-build/build-quickjs.sh
```

The artifact is `quickjs-ng-0.18.0-android-arm64-api29.tar.gz`. Inspect its run and verify its manifest using the same process as the FFmpeg artifact, with the QuickJS filename. It contains `lib/arm64-v8a/libqjs.so`, `SHA256SUMS`, `evidence/` with the exact compiler and CMake records, logs and ELF results, and `licenses/` with the upstream MIT, compiled-source and Unicode data notices. The first authenticated artifact, binary sizes and device results are recorded in the [QuickJS probe report](QUICKJS_PROBE.md). [Upstream MIT license](https://github.com/quickjs-ng/quickjs/blob/d7215b0ad3fc2c562e8317fd9bca058fd4863804/LICENSE) · [Unicode data notice](https://github.com/quickjs-ng/quickjs/blob/d7215b0ad3fc2c562e8317fd9bca058fd4863804/libunicode-table.h)

### Compatibility and next verification

yt-dlp `2026.11.23` pins EJS `0.8.0`. It detects the runtime from `--help` using the `QuickJS-ng version` banner, and this pin exceeds the recommended QuickJS-NG minimum of `0.12.0`. The provider invokes the absolute executable path with `--script` and a temporary UTF-8 `.js` file, then reads JSON from stdout. It treats any stderr or nonzero exit as failure. The CLI provides `console.log` and standard JavaScript globals in classic-script mode without adding `--std`. The normal CLI also retains its built-in modules. Compatibility here is based on source inspection. [Runtime detector](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/utils/_jsruntime.py) · [Provider invocation](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/jsc/_builtin/quickjs.py) · [EJS script generation](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/jsc/_builtin/ejs.py) · [EJS pin](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/pyproject.toml)

The maintainer advisories checked on 2026-12-03 list fixes in older releases. The RegExp advisory has an open-ended affected range and names `0.16.0` as patched. The related RegExp change in PR #1615 is an ancestor of the selected commit. A separate public audit and later reports cover development snapshots that identify as `0.18.0`. Treat applicability to the exact pin as an open security question before using externally sourced scripts. The pin remains unchanged for the planned trusted offline probe. [Maintainer advisories](https://github.com/quickjs-ng/quickjs/security/advisories) · [RegExp advisory](https://github.com/quickjs-ng/quickjs/security/advisories/GHSA-rxpx-wj25-jhqq) · [Related fix](https://github.com/quickjs-ng/quickjs/pull/1615) · [Open upstream audit](https://github.com/quickjs-ng/quickjs/issues/1902)

For subsequent builds, repeat these checks through the installed app on the physical ARM64 device.

- Launch the installer-managed executable directly and through embedded Python. Check that `--help` reports `QuickJS-ng version 0.18.0` and that `--version` reports `0.18.0`. Record stdout, stderr and exit status separately on both paths.
- Pass a private UTF-8 fixture by absolute path with the exact `libqjs.so --script <file>` invocation. Require the expected JSON on stdout, empty stderr and exit `0`. Check ordinary language features and the CLI console helper. Check standard-module access separately so the main fixture uses the same flags as yt-dlp.
- Verify an invalid script returns nonzero with stderr. Use a bounded timeout on a separate trusted fixture, terminate and reap the child, remove temporary files, then run a valid fixture again. Repeat execution in the same app process.
- Rerun the Python, FFmpeg and FFprobe probes. Compare the ARM64 debug APK size, installed package footprint and private app data against [Phase 1.2B.3B](FFMPEG_PROBE.md#build-and-device-checkpoint). API 29 and actual 16 KB runtime compatibility still require their own device checks.

## OpenSSL 3.5.10 for embedded CPython

### Verified baseline

The official CPython 3.14.10 Android ARM64 archive and the Phase 1.2B.3C.2 debug APK contain byte-identical OpenSSL libraries, `_ssl` and `_hashlib`. The ELF strings identify **OpenSSL 3.5.9 (29 Sep 2026)**. The archive is pinned to SHA-256 `423c80b957330cf0ebb92b9b20f2294c292144a441bdb0ceb8c69d14928e569b`, the digest verified with PSF Sigstore in the Python probe. The cloud build checks this pinned digest before using the archive as the ABI reference. [Python provenance](PYTHON_PROBE.md) · [CPython Android dependency pins](https://github.com/python/cpython/blob/v3.14.10/Android/android.py)

| File | Observed ABI |
| --- | --- |
| `libcrypto_python.so` | SONAME `libcrypto_python.so`, 4,544,368 bytes, needs `libm.so`, `libdl.so` and `libc.so`. Has 5,873 visible dynamic export records. |
| `libssl_python.so` | SONAME `libssl_python.so`, 963,112 bytes, needs `libcrypto_python.so` and the same Android system libraries. Has 603 visible dynamic export records. |
| `_ssl.cpython-314-aarch64-linux-android.so` | Needs both OpenSSL SONAMEs and `libpython3.14.so` in addition to the Android system libraries. Has 204 versioned OpenSSL imports at `OPENSSL_3.0.0` and `OPENSSL_3.3.0`, including `SSL_new@OPENSSL_3.0.0`. |
| `_hashlib.cpython-314-aarch64-linux-android.so` | Needs `libcrypto_python.so`, `libpython3.14.so` and the same Android system libraries. Has 37 versioned OpenSSL imports at `OPENSSL_3.0.0` and `OPENSSL_3.4.0`, including `EVP_MD_fetch@OPENSSL_3.0.0`. |

The crypto library defines `OPENSSL_3.0.0`, `3.0.3`, `3.0.8`, `3.0.9`, `3.1.0`, `3.2.0`, `3.3.0`, `3.4.0` and `3.5.0` version nodes. The SSL library defines `OPENSSL_3.0.0`, `3.2.0`, `3.3.0`, `3.4.0` and `3.5.0`. The CPython archive also contains identical linker aliases `libcrypto.so` and `libssl.so`, the `ossl-modules/legacy.so` provider and four `engines-3/` modules (`afalg`, `capi`, `loader_attic`, `padlock`). The five modules have no SONAME and link to `libcrypto_python.so` and the Android system libraries listed above. The debug APK omits aliases and modules. The replacement must preserve ELF names and versioned symbols. Changing filenames alone leaves the library identity and dependency names unchanged.

### Source verification and build recipe

- OpenSSL **3.5.10**, released December 1, 2026, is a 3.5 maintenance release with security fixes, including TLS 1.3 key-share handling. The source archive matched upstream SHA-256 `809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03`. Its detached PGP signature passed using the published release primary key `B146647E45A7B33947AB226B2A2C87D161692D40` and signing subkey `C46ED3F2CBEFDA1FDAADA44264ED7B1DCCE71CB2`. The build checks the digest and both exact fingerprints before extraction. [Official source and keys](https://openssl-library.org/source/) · [Signing policy](https://openssl-library.org/policies/general/artifact-signing-policy/) · [Release files](https://github.com/openssl/openssl/releases/tag/openssl-3.5.10) · [3.5 advisories](https://openssl-library.org/news/vulnerabilities-3.5/)
- CPython 3.14.10 selects the BeeWare `openssl-3.5.9-0` recipe at commit `5521f2c16ee87dd7f9d081421351f675fac2ee45`. GitHub identifies the commit as verified. The commit signature was not independently checked. The fetched `soname-3.patch` pin is `fca14d7d5e81d811f793ceae1c27e35367edf91b4b0cdf76b6d54bc084205e2d`, and the MIT license pin is `5ed9f6b90e2e69eb71741252a152b64c816da9fa461add29e73daeae83731e2e`. The patch preserves the `OPENSSL_*` version namespace while setting CPython-compatible shared names, SONAMEs and link dependencies. OpenSSL's `shlib_variant` would also change the version namespace. [BeeWare release](https://github.com/beeware/cpython-android-source-deps/releases/tag/openssl-3.5.9-0) · [Pinned recipe and patches](https://github.com/beeware/cpython-android-source-deps/tree/5521f2c16ee87dd7f9d081421351f675fac2ee45/openssl) · [CPython Android compiler environment](https://github.com/python/cpython/blob/v3.14.10/Android/android-env.sh)
- [`build-openssl.sh`](../tools/native-build/build-openssl.sh) uses upstream `android-arm64` with the pinned r28c NDK and native API 29. BeeWare's original Linux-derived `android-python64` target needed a `.so` configuration patch. The upstream Android target already uses that suffix. The local AF_ALG patch enables building the matching engine module. It does not select it at runtime. Both patches applied to verified 3.5.10 source with zero fuzz. The build preserves upstream `AT_SECURE` handling and default algorithms and providers. It requests 16 KB ELF LOAD alignment, RELRO, immediate binding and a non-executable stack. It builds `build_libs` and `build_modules` with `no-tests`, without additional size optimizations. The exact command, configuration and tool versions go in the artifact. [OpenSSL Android target](https://github.com/openssl/openssl/blob/openssl-3.5.10/Configurations/15-android.conf)

Run #3 at `02338a6` passed source verification, patching and configuration, then failed when two recursive Make processes compiled `libdefault-lib-argon2.o` and competed for the same `.d.tmp` dependency file. The script now completes `build_libs` before starting `build_modules`, with the existing job cap applied to each invocation. Both logs (`build-libs.log` and `build-modules.log`) are included when available in failure diagnostics. [OpenSSL Makefile template](https://github.com/openssl/openssl/blob/openssl-3.5.10/Configurations/unix-Makefile.tmpl)

On an approved Ubuntu 24.04 x86-64 host, use Bash, Perl, GNU Make, patch, GnuPG, curl, Git, unzip and standard GNU utilities. The build downloads about 762 MiB, requires 6 GiB free before downloads and uses at most four jobs. Allow 8 GiB for retained work files. The default work root is `.native-work/openssl-android/`, ignored by Git. CI uses the runner's temporary directory.

```bash
bash tools/native-build/build-openssl.sh
```

The `openssl` workflow selection produces `openssl-3.5.10-android-arm64-api29.tar.gz` after both checkers pass. Review the authorized run and exact commit, compare the outer digest with the build log, then extract the tarball into a fresh directory and check `SHA256SUMS` as above.

| Artifact path | Contents |
| --- | --- |
| `lib/arm64-v8a/` | `libcrypto_python.so`, `libssl_python.so`, `ossl-modules/legacy.so` and the four `engines-3/*.so` modules. Review which modules to package during integration. |
| `SHA256SUMS` | Digest of every other packaged file. |
| `evidence/` | Source pins and signature status, compiler versions, configure command and settings, applied patches, build logs, ELF reports, versioned symbol checks, dependency graph and binary sizes. |
| `licenses/` | OpenSSL Apache-2.0 license and acknowledgements, plus the applicable BeeWare MIT notice. |

### Compatibility gates

The ELF checker enforces AArch64 shared-object format, 16 KB alignment, hardening, correct SONAMEs, permitted dependencies and an exact file allowlist across the native tree. The ABI checker compares the visible exports of the two libraries and five modules against the official archive, including version defaults, symbol types, and object or TLS symbol sizes. It checks the Python extension dependency graph and resolves versioned imports against the owning library. The 3.5.10 source ordinal lists contain the names and versions of all 6,476 baseline OpenSSL library exports. The verified 3.5.9 reference passed as a control with 895 distinct provider-qualified requirements. Altered fixtures were rejected for invalid ELF properties, extra libraries, missing or changed exports and a wrong symbol provider. The first 3.5.10 build must pass these checks before any packaging. If a drop-in replacement cannot preserve the ABI, stop for review of rebuilding CPython against 3.5.10.

The reference paths are `/usr/local/ssl`, `/usr/local/ssl/cert.pem`, `/usr/local/ssl/certs`, `/usr/local/lib/ossl-modules` and `/usr/local/lib/engines-3`. No `openssl.cnf` was present in the CPython archive. Android trust-store access through these defaults is unverified. Secure execution can suppress environment overrides for config, providers and trust paths. Use explicit fixture CA loading through `SSLContext.load_verify_locations` for offline verification, with normal certificate and hostname checks. The default and base providers are built in. If a required provider needs a separate module, validate explicit module lookup from an installer-managed path before approving it.

After separate APK integration approval, verify through the installed app on the ARM64 device.

- Confirm exactly the intended OpenSSL libraries and module paths are packaged, with no generic aliases or competing copies. Recheck ELF and APK alignment. Initialize CPython, import `ssl`, `_ssl`, `hashlib` and `_hashlib`, and verify the loaded version is 3.5.10.
- Run known-answer digest tests, parse a fixture certificate, create client and server SSL contexts and verify the required providers. Use an in-memory TLS exchange with a controlled CA and hostname. Require the trusted handshake to succeed and untrusted-certificate and wrong-hostname cases to fail. Keep live HTTPS and its trust-source decision behind separate approval.
- Repeat the Python, FFmpeg/FFprobe and QuickJS probes. Compare debug ARM64 APK size, installed package size and private data separately against the QuickJS baseline. API 29, a real 16 KB device and release builds remain separate checks.

Run #4 at `fa046f4` produced the verified replacement. The debug integration, physical-device TLS results, packaging checks and storage comparison are recorded in the [OpenSSL probe report](OPENSSL_PROBE.md).
