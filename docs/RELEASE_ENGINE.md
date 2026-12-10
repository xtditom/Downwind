# Release-engine readiness (Phase 1.2E.24)

This assessment was written on December 11, 2026. It covers what the public release would need to package the download engine. It is a recommendation only: no runtime, pin or build changes were made. The owner chose **assess only** for the JavaScript runtime.

## Recommendation

1. **Do not ship the XT-VM build #10 `libnode.so` in a public release.** Keep it internal-only. The reasons are under [V8 through Node](#v8-through-node).
2. **Qualify `androidx.javascriptengine` (JavaScriptSandbox) next**, as the release JavaScript runtime for EJS challenges. It is the established upstream option. Keep the current isolated V8 worker as the fallback until it passes. This is the recommended next milestone.
3. **Keep the other engines on their current pins.** They are current with upstream security releases as of this date. Before release, add release signing and an ABI filter, then rerun the gates listed below.

## Component currency

Upstream status was checked on December 11, 2026.

| Component | Pin | Upstream status | Provenance and update path |
| --- | --- | --- | --- |
| CPython (official Android build) | 3.14.10 | Latest 3.14 release (October 25, 2026, an expedited security release). The changelog's unreleased section already holds security fixes for libexpat, zstd and `http.cookies`, so expect 3.14.11. | Archive verified with PSF Sigstore. An update means a new APK plus the existing Python probe checks. [Python probe](PYTHON_PROBE.md) · [3.14.10 changelog](https://docs.python.org/release/3.14.10/whatsnew/changelog.html) |
| OpenSSL (replaces CPython's bundled 3.5.9) | 3.5.10 | Current. The December 1 advisory directs 3.5 users to 3.5.10, and the November 17 and 24 advisories also affect 3.5. | Detached PGP signature and digest, CI build. [Native build](NATIVE_BUILD.md#openssl-3510-for-embedded-cpython) · [3.5 advisories](https://openssl-library.org/news/vulnerabilities-3.5/) |
| FFmpeg / FFprobe | 8.1.4 | Current 8.1 point release (November 30, 2026). | Signed source, CI build, LGPL-only configuration. [Native build](NATIVE_BUILD.md) · [Releases](https://ffmpeg.org/download.html#releases) |
| certifi | 2026.11.20 | Latest on PyPI. | Pinned wheel. Python 3.14.9 already carried the eMudhra/emSign distrust fix. [PyPI](https://pypi.org/project/certifi/) |
| yt-dlp / yt_dlp_ejs | 2026.11.23 / 0.8.0 bundled | 2026.12.06 (EJS 0.9.0) is the latest. The in-app updater installs and verifies it. | Upstream OpenPGP signature on `SHA2-256SUMS`. [Engine updates](ENGINE_UPDATES.md) |
| Node.js / V8 | 24.24.0 / V8 13.6.233.17 | 24.24.0 was the latest 24.x security release on December 9. | Signed source, Android build outside Node's supported platforms, about 2 h per rebuild. [Node build](NODE_ANDROID_BUILD.md) |
| QuickJS-NG | 0.18.0 | Not rechecked. Debug probe only, not in the internal build's live path. | [QuickJS](NATIVE_BUILD.md#quickjs-ng-source-and-build) |

Only yt-dlp and EJS update without a new APK. A CPython, OpenSSL, FFmpeg, certifi or V8 security fix needs a new release, so the release process must allow quick rebuilds.

## V8 through Node

- **Threat model.** Node treats the JavaScript it runs as trusted. Downwind runs player-derived challenge code. The isolated service process, JIT-less mode, CPU and wall guards and memory limits are Downwind's own boundary, not Node's.
- **Security currency.** Node 24 LTS stays on V8 13.6. Chrome's V8 security fixes reach Node only when they are backported. Each Node security release then needs an authenticated rebuild of about 2 hours, plus the ELF, ABI, JNI and device requalification in the [security update procedure](NODE_ANDROID_BUILD.md#security-update-procedure).
- **Support.** Android is not a supported Node platform. The build relies on two local patches and reviewed weak-symbol exceptions.
- **Size.** `libnode.so` is 104,642,792 B uncompressed and 36,391,193 B compressed in the internal APK, about half the APK.
- **Reproducibility.** The GitHub Actions and XT-VM builds of the same pinned source have the same size and audited ABI but different digests and Build IDs. Binary reproducibility is not established.
- **Licensing.** Node, V8, ICU and bundled notices need a corresponding-source and notice review before any distribution.

## JavaScriptSandbox (androidx.javascriptengine)

**What it is.** A Jetpack library: 1.1.1 is stable (September 23, 2026) and 1.2.0-alpha01 came out November 18, 2026. It runs JavaScript in an isolated, sandboxed process provided by the installed WebView, using the WebView's V8. The app ships no JavaScript engine. V8 security fixes arrive with WebView updates through the Play Store. [Release notes](https://developer.android.com/jetpack/androidx/releases/javascriptengine)

**Trade-offs to qualify:**
- **Availability.** Support depends on the device's WebView version. Check it with `JavaScriptSandbox.isSupported()` and feature checks such as `JS_FEATURE_ISOLATE_MAX_HEAP_SIZE`, `JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT`, `JS_FEATURE_ISOLATE_TERMINATION`, `JS_FEATURE_CONSOLE_MESSAGING` and `JS_FEATURE_PROMISE_RETURN`. Android 10 devices with outdated WebView, and devices without Google WebView, need a defined fallback or refusal.
- **Limits.** There is a heap limit but no CPU limit. A timeout has to be enforced by terminating the isolate or closing the sandbox. Whether JIT is enabled is not under the app's control.
- **Contract.** EJS must run without Node bootstrap. Test it against the existing known-answer fixtures and the reviewed catalog through the same result contract as the current worker. Check challenge time on the Infinix against the current V8 worker.
- **Dependency.** It adds one AndroidX dependency, which needs owner approval. It needs no native build.

**Suggested gate:** an offline fixture parity check, plus one live challenge on the approved reference video. Then measure APK and installed size with `libnode.so` removed.

## Build variants, signing and reproducibility

| Item | State | Before public release |
| --- | --- | --- |
| Variants | `debug` (probes), `internal` (engine, no probes, debug-key signed, non-debuggable), `release` (placeholder UI, no engine). | Decide whether `release` gains the engine source set or `internal` becomes the release path. |
| Release ABI | The unsigned release APK packages `libandroidx.graphics.path.so` for **four ABIs** (arm64-v8a, armeabi-v7a, x86, x86_64). `release` has no `abiFilters`. | Add `ndk.abiFilters += "arm64-v8a"` to `release` when the engine is added. |
| Signing | No release signing configuration. The internal build uses the local debug key. | Release key custody and APK Signature Scheme v2/v3, outside the repository. Owner decision. |
| Code shrinking | `release` optimizes only `androidx`, `kotlin` and `kotlinx`. `internal` inherits debug and is not minified: its dex is 21.3 MB compressed. | Enable app-wide R8 with keep rules for JNI-bound classes (`engine.PythonRuntime`, `probe` evaluator classes). |
| Reproducible build | Native engines come from pinned, authenticated sources. Two Node builds differed by digest. The APK build was not checked for reproducibility. | Compare two clean release builds, or record why they differ. |
| Native packaging | Legacy (extracted) JNI packaging is required, because executables run from `nativeLibraryDir`. | Keep it. |

## APK size (internal, ARM64)

`app-internal.apk`: **74,744,997 B**. Sizes below are compressed sizes within the APK.

| Part | Bytes |
| --- | --- |
| `lib/` native code, total | 44,479,186 |
| — `libnode.so` (V8) | 36,391,193 |
| — OpenSSL (`libcrypto_python`, `libssl_python`) | 3,134,120 |
| — `libpython3.14.so` and `libsqlite3_python.so` | 2,494,212 |
| — FFmpeg/FFprobe libraries | 2,061,926 |
| — QuickJS-NG evaluator | 375,942 |
| Dex (`classes.dex` + `classes2.dex`, not minified) | 21,337,192 |
| `assets/` (Python stdlib and packages, yt-dlp, EJS, scripts) | 8,218,616 |

Removing `libnode.so` and enabling R8 are the two large reductions available. Installed size was not measured this phase.

## 16 KB page size (static)

[`Test-ApkAlignment.ps1`](../tools/native-build/Test-ApkAlignment.ps1) runs `zipalign -c -P 16` and checks that every ELF LOAD segment under `lib/` has an alignment of at least 0x4000 and a 16 KB-compatible offset. Results on December 11, 2026:

- Internal APK: 18 ELF files passed.
- Ordinary debug APK: 19 passed.
- Unsigned release APK: 4 passed.

This is static evidence only. Runtime on a 16 KB device remains open.

## Updater scope

The yt-dlp/EJS updater is suitable to keep. It checks the signature against a pinned key, binds the digest and version, blocks replays, runs an offline compatibility check and rolls back. Its limits are recorded in [Engine updates](ENGINE_UPDATES.md#limitations):
- updated code runs as trusted code in the app process;
- rotating the key needs an app update;
- a withheld update is not detected.

Nothing else in the engine updates in place. A JavaScriptSandbox runtime would move V8 updates to WebView, outside the app.

## Open decisions for the owner

1. Approve a JavaScriptSandbox qualification milestone, which adds the `androidx.javascriptengine` dependency.
2. Choose the release path, `release` with the engine or a promoted `internal`, and release key custody.
3. Choose when to pick up CPython 3.14.11 once it is published, which needs a new APK and the Python probe gates.
