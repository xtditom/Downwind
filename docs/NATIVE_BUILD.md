# Android native engine builds

GitHub Actions is the primary Linux builder for FFmpeg/FFprobe and QuickJS-NG. An Ubuntu x86-64 VM can run the same scripts after approval. APK builds and physical-device tests stay local.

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

Once the reviewed workflow is on the default branch, open **Actions → Build native engines → Run workflow**, select `main`, choose `ffmpeg` or `quickjs`, and dispatch once. `ffmpeg` remains the default. The workflow runs one component at a time with read-only checkout and no persisted credentials. FFmpeg has a 60-minute timeout and QuickJS has 30 minutes. Each successful run uploads only its own artifact. Failed builds upload available allowlisted diagnostics. Both artifact types expire after three days. [GitHub manual dispatch](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow)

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
