# Offline FFmpeg and FFprobe probe

Phase 1.2B.3B uses FFmpeg and FFprobe **8.1.4** in the existing `arm64-v8a` debug probe. The Android app launches the tools from its installer-managed native library directory using `ProcessBuilder` and embedded CPython. The normal Python probe still has its own button. The media probe only processes synthetic local fixtures and uses private temporary files.

## Verified artifact

GitHub Actions [Build native engines #1](https://github.com/xtditom/Downwind/actions/runs/47068641294) succeeded on `main` at `21362e6608971fbdb3df4af45588c89a5011fa92`. The authenticated workflow and artifact API linked the job, commit and artifact `15700506987`. The build took 1m 49s overall and 1m 43s for the job, per the owner’s run summary.

| Input | SHA-256 |
| --- | --- |
| GitHub artifact ZIP, 2,224,911 bytes | `f9cbdeae849a3288e4ea8f1967122dde2e15d89d2f5167399ac9fb9503fd9555` |
| Inner tar.gz, 2,224,719 bytes | `4b56b57ada645a16ce78e1e75b3d48fb13ea1578d3b63223867363e7f79fed41` |
| Upstream FFmpeg 8.1.4 source | `8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac` |

The verifier accepts only the expected ZIP entry, tar paths and file types, then verifies all 39 manifest entries. The local GnuPG check independently verified the supplied detached signature over the pinned upstream source against release fingerprint `FCF986EA15E6E293A5644F10B4322F04D67658D8`. The packaged build scripts match the workflow commit. Provenance records NDK r28c, Clang/LLD 19.0.1 and `aarch64-unknown-linux-android29`. [Build pins and source verification](NATIVE_BUILD.md)

The generated configuration enables the planned codecs and containers, native AAC encoding, `file` and `pipe`, shared linking, and LGPL-2.1-or-later. GPL, version-3-only, nonfree and network options are disabled. The build uses Bionic `iconv` and links only to bundled peers and Android `libc.so` and `libm.so`. The signed source and notices are separate from the GitHub artifact’s authenticity evidence. The APK includes the two upstream license files. Preserve matching source and build materials and review replacement or relinking requirements before distribution. [FFmpeg licensing checklist](https://ffmpeg.org/legal.html)

| File | Bytes |
| --- | ---: |
| `libffmpeg.so` | 364,064 |
| `libffprobe.so` | 168,000 |
| `libavcodec.so` | 1,859,056 |
| `libavfilter.so` | 155,328 |
| `libavformat.so` | 731,384 |
| `libavutil.so` | 552,168 |
| `libswresample.so` | 73,368 |
| `libswscale.so` | 572,000 |
| **Total uncompressed** | **4,475,368** |

Independent NDK `llvm-readelf` checks passed for all eight actual files. Each is ELF64 AArch64, with 16 KB LOAD alignment and `${ORIGIN}` RUNPATH. The tools are PIE executables with `/system/bin/linker64`. The other six have SONAMEs matching their filenames, and all `DT_NEEDED` entries resolve to peers or NDK API 29 system library stubs.

## Build and device checkpoint

The offline ARM64 debug build succeeded and ADB installed it on the physical Infinix X6837 running Android 13 (API 33) with 4 KB pages. The APK contains all eight native files byte-for-byte and both license notices. The APK ABI, minSdk 29, targetSdk 37 and absence of `android.permission.INTERNET` were checked. The 82 AArch64 ELFs in the APK, including CPython extensions, passed 16 KB LOAD checks. `zipalign -c -P 16 -v 4` passed.

| Size | Python-only debug | Python + media debug | Change |
| --- | ---: | ---: | ---: |
| APK | 50,860,256 bytes | 53,185,192 bytes | +2,324,936 bytes |
| Installed package directory, including the APK and extracted native libraries | 62,119 KiB | 68,767 KiB | +6,648 KiB |
| Extracted Python home, including probe assets | 60,217 KiB | 60,272 KiB | +55 KiB |

Total private app data after the probes was 60,301 KiB. The media fixture directory occupied 48 KiB. The release Gradle dry run excluded the probe task. The first dry run hit an uncached release lint dependency during configuration-cache serialization, and the retry with `--no-configuration-cache` passed offline.

## Physical-device results

Automated ADB UI taps on the installed app ran **Run Media Probe** and **Run Probe** twice each in PID `23172`. The screen displayed all four passes. The owner unlocked the device, and the test runs were automated. The first media run loaded and initialized CPython on the worker, and the remaining runs reused it.

| Actual device check | Observed on both runs |
| --- | --- |
| Direct Android and embedded Python launches | Both tools reported `8.1.4` and exit `0` on each path. Version output came through stdout with empty stderr. Missing input produced stderr with empty stdout and exit `254` for FFmpeg or `1` for FFprobe. Shared libraries resolved from the installed package. |
| Runtime FFmpeg configuration and license | `-buildconf` confirmed Android, shared linking and disabled network, GPL, version-3-only and nonfree options. `-L` reported LGPL 2.1 or later. |
| Timeout and recovery | FFprobe blocked on an open input pipe, timed out at 1 s and was killed and reaped with exit `-9`. The next FFprobe launch returned valid JSON. |
| Fixture metadata and decoding | FFprobe JSON identified all four codecs and decoded 12 frames each for the H.264 and VP9 fixtures. Durations were 1.000 s for H.264, AAC and VP9 and 1.008 s for Opus. |
| MP4 and M4A | Stream-copy MP4 merge produced H.264 + AAC. M4A extraction copied AAC, and Opus-to-AAC encoding produced a second audio-only M4A. All three outputs validated at 1.000 s. |
| WebM and Matroska | A WebM stream-copy merge and Matroska remux both validated as VP9 + Opus at 1.021 s. |
| Invalid media and cleanup | Corrupt MP4 input returned exit `183`, empty stdout and nonempty stderr. It created no output. Each run removed its temporary directory, and ADB found no probe scratch directories afterward. |
| CPython regression | CPython 3.14.10 evaluated `6 * 7` to 42, imported `subprocess`, captured both streams and returned exits `0` and `7`. It killed and reaped its helper at exit `-9` after a 2 s timeout, then launched another child successfully. |

Logcat captured one `FBI` startup message about a missing `libmagtsync.so` before the probes. The library is absent from the FFmpeg ELF dependency graph. All media launches succeeded, and the app PID showed no other linker or crash diagnostics. API 29 runtime behavior, a real 16 KB environment, optimized release binaries, playback and live media remain untested. Media results cover the listed fixtures and processing paths. The broader format inventory comes from the static configuration.

## Reproduce

Current debug builds also require the pinned [QuickJS-NG artifact](QUICKJS_PROBE.md#reproduce).

Place the verified GitHub ZIP at `.native-work/downloads/ffmpeg-8.1.4-android-arm64-api29.zip`. Keep the CPython inputs in their [existing locations](PYTHON_PROBE.md#inputs). From the repository root, generate the fixtures using the existing Windows FFmpeg with `libx264`, `libvpx-vp9` and `libopus`. The script uses only a generated test pattern and sine wave. The fixture generator ran with the host’s FFmpeg 7.1.1 for this test. Generated media and extracted artifacts stay under ignored paths.

```powershell
pwsh -NoProfile -File tools/native-probe/New-MediaFixtures.ps1
```

To inspect the artifact separately, use a fresh ignored directory as the verifier destination. The debug build rechecks the ZIP and contents before staging the eight native files and licenses. Gradle preserves the FFmpeg file bytes, and Android extracts the executables under `nativeLibraryDir`. Ordinary builds use local inputs.

```powershell
pwsh -NoProfile -File tools/native-probe/Verify-MediaArtifact.ps1 `
    -Archive .native-work/downloads/ffmpeg-8.1.4-android-arm64-api29.zip `
    -Destination .native-work/media-review
```

Use the [offline Gradle build command](PYTHON_PROBE.md#build-and-run) with the full JDK 25. Install the debug APK via `adb -d install -r app/build/outputs/apk/debug/app-debug.apk`. Open **Downwind Python Probe**, run **Run Probe** and **Run Media Probe**, and repeat both without restarting the process. Inspect separately reported test lines under Logcat tag `DownwindProbe` for that app PID. Use the same app process and record the device API, ABI and page size.
