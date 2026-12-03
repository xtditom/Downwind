# Offline QuickJS-NG probe

Phase 1.2B.3C.2 adds **Run JavaScript Probe** to the debug diagnostic activity. The action uses only fixed, locally authored JavaScript source fixtures. Both Android `ProcessBuilder` and embedded CPython launch the installer-managed `libqjs.so` by absolute path. The run owns one private temporary directory and deletes it after collecting results. Python and the media probe retain separate buttons.

## Artifact provenance and verification

GitHub Actions [Build native engines #2](https://github.com/xtditom/Downwind/actions/runs/47078002873) built QuickJS-NG at Downwind commit `418f69ba26cadec4129dd7898dcea18e5011fa92` on `main`. The authenticated workflow and artifact API identify the successful QuickJS job and artifact `15705156791`. The FFmpeg job was skipped. The owner reported 48 seconds overall and 44 seconds for the QuickJS job.

| Input | Size and SHA-256 |
| --- | --- |
| GitHub Actions ZIP | 451,107 bytes · `1c6000f4bb5b9b70ce5ae9d2da927018a85f1115313ed3dbb8dcb90604ce2735` |
| Inner tar.gz | 450,905 bytes · `0334870b83273b75de09619e878306c2d2a36c748dee0db1eb2e8619ea387465` |
| `libqjs.so` | 893,464 bytes · `28a551e01ffd1eb1116ccff7ee883eecb54ee2d76446e398e6410e05d204398b` |

Both archive layers accepted only their expected paths and file types. All 19 manifest entries matched, and the archived build scripts matched the workflow checkout. A modified ZIP failed the digest check before extraction. QuickJS-NG `v0.18.0` comes from `d7215b0ad3fc2c562e8317fd9bca058fd4863804`. The pinned upstream archive hash was rechecked. The official lightweight tag points to an unsigned commit. Upstream publisher signature and attestation verification remain unavailable for the source archive. The authenticated GitHub API tied the matching ZIP digest to the authorized run. [Pinned build inputs](NATIVE_BUILD.md#quickjs-ng-source-and-build)

Cloud evidence records NDK r28c, Clang/LLD 19.0.1, CMake 3.31.6, Ninja 1.13.2, `arm64-v8a`, API 29 and `MinSizeRel`. The CLI links the QuickJS engine and standard modules into a single executable. Independent NDK `llvm-readelf` inspection confirmed ELF64 AArch64 PIE, `/system/bin/linker64`, three 16 KB LOAD segments, RELRO, immediate binding, a non-executable stack and dependencies only on Android `libc.so`, `libdl.so` and `libm.so`. The tar member was executable. The debug APK preserves the verified executable bytes and includes the MIT, Unicode and source notices.

## Device verification and storage

The local offline Gradle build and ADB install passed. Automated ADB taps reached all four app results in PID `18160` on the Infinix X6837 with Android 13 (API 33), ARM64 and 4 KB pages. The JavaScript probe passed twice, and the Python and media regressions passed between those runs. The app displayed all four results.

| Runtime check | Observed result |
| --- | --- |
| Version detection | Both direct and Python launches returned exit `0` with `QuickJS-ng version 0.18.0` from `--help` and `0.18.0` from `--version`. stderr was empty. |
| Exact classic-script invocation | `libqjs.so --script <private UTF-8 file>` returned `{"value":42,"values":[4,6,8],"text":"✓"}` with exit `0` and empty stderr. This exercised arithmetic, functions, arrays, JSON and `console.log`. |
| Standard library | The separate module fixture used `qjs:std` and `qjs:os`, returning `{"math":8,"timer":"function"}` with exit `0` and empty stderr. |
| Syntax and runtime errors | Each returned exit `1`, empty stdout and the expected diagnostic on stderr on both launch paths. |
| Timeout, reaping and cleanup | The controlled loop timed out after one second. Direct Android execution reaped it with exit `143`, and Python reaped it with exit `-9`. Both paths ran the valid script again successfully. Both runs removed the scratch directory. |
| CPython regression | CPython 3.14.10 initialized and reused the worker interpreter. The Python button checked the expression result, subprocess imports, separate streams, exits `0` and `7`, timeout and recovery. |
| FFmpeg and FFprobe regression | Both reported `8.1.4` directly and through Python. MP4 and WebM merges, M4A extraction and AAC encoding, Matroska remux, JSON validation, failure handling and cleanup passed. |

| ARM64 debug measurement | Phase 1.2B.3B | With QuickJS-NG | Change |
| --- | ---: | ---: | ---: |
| APK | 53,185,192 bytes | 53,858,424 bytes | +673,232 bytes |
| Installed package directory | 68,767 KiB | 70,307 KiB | +1,540 KiB |
| Private app data | 60,301 KiB | 60,305 KiB | +4 KiB |
| Extracted Python home | 60,272 KiB | 60,276 KiB | +4 KiB |

The installed `libqjs.so` was 893,464 bytes with mode `0755`. The 16 entries under `lib/arm64-v8a/` are `libandroidx.graphics.path.so`, `libavcodec.so`, `libavfilter.so`, `libavformat.so`, `libavutil.so`, `libcrypto_python.so`, `libdownwind_probe_child.so`, `libdownwind_python_probe.so`, `libffmpeg.so`, `libffprobe.so`, `libpython3.14.so`, `libqjs.so`, `libsqlite3_python.so`, `libssl_python.so`, `libswresample.so` and `libswscale.so`. All 83 ELF files, including 67 Python extensions in assets, passed static ARM64 and 16 KB LOAD checks. The nine cloud-built binaries matched their verified inputs byte for byte. ZIP alignment passed. The APK retains minSdk 29 and targetSdk 37 and has no INTERNET permission.

Logcat repeated the prior `FBI` startup message about missing `libmagtsync.so` before any probe ran. That library is absent from the engine dependency checks. The app PID showed no engine linker errors or native crashes during the probes. API 29 runtime, real 16 KB Android devices and optimized release builds remain untested.

## Security gate

- **Affected code at this pin.** The generator call paths in the pin match the pre-fix paths examined by upstream. The closure for issue #1910 is commit `9520aeba5e894064f147de0eb68f674486b9b843`, which is downstream of the pin. The allocator, `FinalizationRegistry` removal and async resource disposal functions examined in issue #1902 also match the relevant code in the pinned revision. These are source findings. Exploitability on the Android build was outside the controlled probe. [Generator issue](https://github.com/quickjs-ng/quickjs/issues/1910) · [Later fix](https://github.com/quickjs-ng/quickjs/commit/9520aeba5e894064f147de0eb68f674486b9b843) · [Upstream audit](https://github.com/quickjs-ng/quickjs/issues/1902)
- **Other revisions and unresolved paths.** The maintainer’s RegExp alternation advisory lists `0.16.0` as patched despite its open-ended affected range. The pin includes the related RegExp fix. The audit itself targeted `d4187c7`, four commits after the pin. Its RegExp deserialization function differs in the pin, so the audit’s exact finding there remains unresolved for this build. The other audit items require individual review before a live decision. Binary object or bytecode deserialization and multi-module resolution failure paths were outside the controlled fixtures. [RegExp advisory](https://github.com/quickjs-ng/quickjs/security/advisories/GHSA-rxpx-wj25-jhqq) · [Related fix](https://github.com/quickjs-ng/quickjs/pull/1615) · [Audit revision comparison](https://github.com/quickjs-ng/quickjs/compare/d7215b0ad3fc2c562e8317fd9bca058fd4863804...d4187c7e4b57dc62c2dcbee14d25e0bd8162b690)

The approved offline probe uses known source fixtures. Live YouTube extraction and externally sourced JavaScript require an owner-approved runtime security decision that addresses the pinned findings. The executable was neither patched nor upgraded in this milestone.

## Reproduce

Place `quickjs-ng-0.18.0-android-arm64-api29.zip` under `.native-work/downloads/` alongside the [FFmpeg archive and fixtures](FFMPEG_PROBE.md#reproduce). Use the [offline Gradle build](PYTHON_PROBE.md#build-and-run) with the pinned CPython input and cached JDK. The debug preparation task verifies both native ZIPs and stages the executables and notices. The normal app launch leaves QuickJS idle.

To independently verify a downloaded copy, use a fresh ignored directory.

```powershell
pwsh -NoProfile -File tools/native-probe/Verify-MediaArtifact.ps1 -Engine quickjs `
    -Archive .native-work/downloads/quickjs-ng-0.18.0-android-arm64-api29.zip `
    -Destination .native-work/quickjs-review
```

Install `app/build/outputs/apk/debug/app-debug.apk` with `adb -d install -r`. Open **Downwind Python Probe**, tap **Run JavaScript Probe**, then run **Run Probe** and **Run Media Probe**. Tap **Run JavaScript Probe** again in the same app process. The report and Logcat tag `DownwindProbe` show the per-path results.
