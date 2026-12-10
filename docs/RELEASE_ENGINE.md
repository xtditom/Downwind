# Release-engine readiness

First assessed in Phase 1.2E.24 and updated in Phase 1.2E.25, both on December 11, 2026. It covers what the public release would need to package the download engine. Nothing here is a release approval.

## Recommendation

1. **Use AndroidX JavaScriptSandbox as the release JavaScript runtime.** It is qualified on the primary device and the internal build uses it. [Evidence](JAVASCRIPT_SANDBOX.md)
2. **Do not ship the XT-VM build #10 `libnode.so`.** It is now only a debug-build reference. The reasons are under [V8 through Node](#v8-through-node).
3. **Keep the other engines on their current pins.** They are current with upstream security releases as of this date.
4. **Before release,** add release signing and an ABI filter, test API 29 and a device without a capable WebView, strengthen the engine compatibility check, then rerun the gates listed below.

## Component currency

Upstream status was checked on December 11, 2026.

| Component | Pin | Upstream status | Provenance and update path |
| --- | --- | --- | --- |
| CPython (official Android build) | 3.14.10 | Latest 3.14 release (October 25, 2026, an expedited security release). The changelog's unreleased section already holds security fixes for libexpat, zstd and `http.cookies`, so expect 3.14.11. | Archive verified with PSF Sigstore. An update means a new APK plus the existing Python probe checks. [Python probe](PYTHON_PROBE.md) · [3.14.10 changelog](https://docs.python.org/release/3.14.10/whatsnew/changelog.html) |
| OpenSSL (replaces CPython's bundled 3.5.9) | 3.5.10 | Current. The December 1 advisory directs 3.5 users to 3.5.10, and the November 17 and 24 advisories also affect 3.5. | Detached PGP signature and digest, CI build. [Native build](NATIVE_BUILD.md#openssl-3510-for-embedded-cpython) · [3.5 advisories](https://openssl-library.org/news/vulnerabilities-3.5/) |
| FFmpeg / FFprobe | 8.1.4 | Current 8.1 point release (November 30, 2026). | Signed source, CI build, LGPL-only configuration. [Native build](NATIVE_BUILD.md) · [Releases](https://ffmpeg.org/download.html#releases) |
| certifi | 2026.11.20 | Latest on PyPI. | Pinned wheel. Python 3.14.9 already carried the eMudhra/emSign distrust fix. [PyPI](https://pypi.org/project/certifi/) |
| yt-dlp / yt_dlp_ejs | 2026.11.23 / 0.8.0 bundled | 2026.12.06 (EJS 0.9.0) is the latest. The in-app updater installs and verifies it. | Upstream OpenPGP signature on `SHA2-256SUMS`. [Engine updates](ENGINE_UPDATES.md) |
| androidx.javascriptengine | 1.1.1 | Current stable (1.2.0-alpha01 is a preview). V8 itself comes from the installed WebView. | Google Maven, published SHA-256 matched. [Dependency](JAVASCRIPT_SANDBOX.md#dependency) |
| Node.js / V8 (debug reference only) | 24.24.0 / V8 13.6.233.17 | 24.24.0 was the latest 24.x security release on December 9. | Signed source, Android build outside Node's supported platforms, about 2 h per rebuild. [Node build](NODE_ANDROID_BUILD.md) |
| QuickJS-NG | 0.18.0 | Not rechecked. Debug probe only, no longer packaged in the internal build. | [QuickJS](NATIVE_BUILD.md#quickjs-ng-source-and-build) |

Only yt-dlp and EJS update inside the app, and V8 updates with WebView. A CPython, OpenSSL, FFmpeg or certifi security fix needs a new release, so the release process must allow quick rebuilds.

## V8 through Node

These are the reasons the internal build stopped packaging it.

- **Threat model.** Node treats the JavaScript it runs as trusted. Downwind runs player-derived challenge code.
- **Security currency.** Node 24 LTS stays on V8 13.6. Chrome's V8 security fixes reach Node only when they are backported, and each one needs an authenticated rebuild of about 2 hours plus requalification ([security update procedure](NODE_ANDROID_BUILD.md#security-update-procedure)).
- **Support.** Android is not a supported Node platform. The build relies on two local patches and reviewed weak-symbol exceptions.
- **Size.** `libnode.so` is 104,642,792 B uncompressed and 36,391,193 B compressed, about half of the former APK.
- **Reproducibility.** Two builds of the same pinned source had different digests and Build IDs.

## JavaScriptSandbox (androidx.javascriptengine)

Qualified in Phase 1.2E.25: [design, security changes, measurements and limitations](JAVASCRIPT_SANDBOX.md).

Points that matter for release:
- Downloads require a WebView with isolate termination, a heap limit and unlimited evaluation size. Other devices are refused, with no fallback. The minimum WebView version is not established.
- The app no longer forces JIT off and has no CPU limit. It cannot pin the V8 version, and a WebView update can change behaviour. The strict-mode compilation found in this phase is one such host difference.

## Build variants, signing and reproducibility

| Item | State | Before public release |
| --- | --- | --- |
| Variants | `debug` (probes), `internal` (engine, no probes, debug-key signed, non-debuggable), `release` (placeholder UI, no engine). | Decide whether `release` gains the engine source set or `internal` becomes the release path. |
| Release ABI | The unsigned release APK packages `libandroidx.graphics.path.so` for **four ABIs** (arm64-v8a, armeabi-v7a, x86, x86_64). `release` has no `abiFilters`. | Add `ndk.abiFilters += "arm64-v8a"` to `release` when the engine is added. |
| Signing | No release signing configuration. The internal build uses the local debug key. | Release key custody and APK Signature Scheme v2/v3, outside the repository. Owner decision. |
| Code shrinking | `release` optimizes only `androidx`, `kotlin` and `kotlinx`. `internal` inherits debug and is not minified: its dex is 23.5 MB. | Enable app-wide R8 with keep rules for the JNI-bound `engine.PythonRuntime`, and check that the sandbox library and Guava shrink correctly. |
| Reproducible build | Native engines come from pinned, authenticated sources. The APK build was not checked for reproducibility. | Compare two clean release builds, or record why they differ. |
| Native packaging | Legacy (extracted) JNI packaging is required, because executables run from `nativeLibraryDir`. | Keep it. |

## APK size (internal, ARM64)

`app-internal.apk`: **39,921,811 B**, down from 74,744,997 B. Installed code directory: 57,955 KiB, down from 195,095 KiB. Sizes below are compressed sizes within the APK.

| Part | Bytes |
| --- | --- |
| `lib/` native code, total (about) | 7,700,000 |
| — OpenSSL (`libcrypto_python`, `libssl_python`) | 3,134,120 |
| — `libpython3.14.so` and `libsqlite3_python.so` | 2,494,212 |
| — FFmpeg/FFprobe libraries | 2,061,926 |
| Dex (`classes.dex` + `classes2.dex`, not minified) | 23,460,528 |
| `assets/` (Python stdlib and packages, yt-dlp, EJS, scripts) | about 8,100,000 |

App-wide R8 is the large reduction left. It was not measured.

## 16 KB page size (static)

[`Test-ApkAlignment.ps1`](../tools/native-build/Test-ApkAlignment.ps1) runs `zipalign -c -P 16` and checks that every ELF LOAD segment under `lib/` has an alignment of at least 0x4000 and a 16 KB-compatible offset. On December 11, 2026 the internal APK passed with 14 ELF files (18 before). The earlier ordinary debug (19 files) and unsigned release (4 files) results are from Phase 1.2E.24.

This is static evidence only. It does not cover WebView's libraries, and runtime on a 16 KB device remains open.

## Updater scope

The yt-dlp/EJS updater is suitable to keep. It checks the signature against a pinned key, binds the digest and version, blocks replays, runs an offline compatibility check and rolls back. Its limits are recorded in [Engine updates](ENGINE_UPDATES.md#limitations):
- updated code runs as trusted code in the app process;
- rotating the key needs an app update;
- a withheld update is not detected.

The offline check loads a release's solver scripts but does not solve a challenge, so it cannot catch a runtime incompatibility. Nothing else in the engine updates in place; V8 now updates with WebView, outside the app.

## Open decisions for the owner

1. Accept the sandbox's security trade-offs for release, including refusing devices without a capable WebView. That would be a stated requirement in addition to Android 10.
2. Choose the release path, `release` with the engine or a promoted `internal`, and release key custody.
3. Choose when to pick up CPython 3.14.11 once it is published, which needs a new APK and the Python probe gates.
