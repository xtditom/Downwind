# FFmpeg and FFprobe native build

Phase 1.2B.3A prepares a manual Linux build of FFmpeg and FFprobe for Android. GitHub Actions is the primary builder. An Ubuntu x86-64 VM can run the same script after approval. APK builds and tests on the physical device stay local.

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

Once the reviewed workflow is on the default branch, open **Actions → Build native engines → Run workflow**, select `main` and dispatch once. The workflow runs one build at a time, with a 60-minute timeout, read-only checkout without persisted credentials, and one artifact retained for three days. It uses no custom secrets or caches. [GitHub manual dispatch](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow)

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
