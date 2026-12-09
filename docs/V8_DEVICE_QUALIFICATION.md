# Offline V8 Android device qualification

Phase 1.2E.7 began from clean `main` and `origin/main` at `c48ed44bcea107fe0e623edab5c1994c0803c94e`. **Guarded V8 startup passed. The application-side wall-time test failed.** The larger comparisons stopped at that gate, and the original APK was restored.

## Candidate and test architecture

GitHub build #9 from `8e26893540241bc1fcfc15b4a8fab5daaa8afd7d` provided Node 24.23.0 / V8 13.6.233.17, Android ARM64 API 29, with NDK r28c (`28.2.13676358`). `libnode.so` is 104,593,640 bytes and its packaged SHA-256 is `17d62cfd8a1bb16178a63b3a88db161973fe9837d6e251ebefdca1d31d09dad5`. The driver rechecked the pinned manifest, all 121 headers, configuration and five notices before packaging. The measured 21,336-byte JNI bridge has SHA-256 `74d5a537c5b41dc001c3fdd856fcd43d616d26eb06532f5d2f9578305f2f299f`. The strict link and API 29 import audit passed for 57 bridge imports. Both binaries preserve 16 KB ELF alignment, RELRO, immediate binding and a non-executable stack. The bridge adds Android `liblog` for diagnostics and no extra C++ runtime. [Candidate provenance](NODE_ANDROID_QUALIFICATION.md) · [GitHub build #9](https://github.com/xtditom/Downwind/actions/runs/48282925323)

The existing debug isolated service accepts the V8 modes only with the opt-in installer-managed library present. It arms the existing CPU and wall guards before loading V8. Kotlin checks the full source SHA-256 in the isolated worker. The single JNI entry accepts the fixed fixture bytes and returns a bounded status frame. The same Binder, two pipes, strict result validation and death checks serve both evaluators. A fresh named worker accepts one job. The startup and controls are instrumentation entry points. Both ordinary and release builds exclude the V8 libraries and assets. The experimental build now has a separate output directory after AGP retained about 40.6 MB in the ordinary APK's ZIP allocation when repacking over the experimental APK. The ordinary archive's central directory had already excluded the V8 entries. [Gradle inputs and outputs](../app/build.gradle.kts) · [Bridge](../tools/native-build/v8_device_probe.cpp) · [Device tests](../app/src/androidTest/java/me/ditom/downwind/V8DeviceQualificationTest.kt)

## Device results

The Infinix X6837 ran Android 13 / API 33, `arm64-v8a`, with 4,096-byte pages. `/proc/meminfo` reported 7,869,828 KiB total and 3,023,564 KiB available at the baseline check. Instrumentation ran through the installed debug APK and its isolated service.

| Check | Observed result |
| --- | --- |
| Startup and ICU | The final probe loaded both DSOs under the armed guards, initialized V8 `13.6.233.17-node.66`, created an isolate and context using the build's embedded snapshot, and returned `42`. The German number-format check passed with embedded ICU. |
| Code generation and isolation | The trusted JS checks found `require`, `process`, `Buffer` and `WebAssembly` undefined. `--jitless --no-expose-wasm` was set before initialization. The observed fixture runs recorded zero V8 machine-code creation events during evaluation. An independent executable-mapping audit remains open. The worker had a distinct UID, failed to open two app-private marker files readable by the parent, and failed to create an IPv4 stream socket. |
| Native cleanup | The startup's 3 bytes of backing storage were freed. The external-budget fixture allocated 8,388,608 bytes, rejected the next 1-byte allocation and released all 8,388,608 bytes. Four allocator requests were refused during V8's retries. Normal teardown disposed the isolate, shut down V8 and destroyed the platform before checking allocator balances. Binder death and both pipe closures were observed. These samples cover ordinary teardown of the tested fixtures. |
| Managed memory and stack | The bridge supplied 64 MiB old-generation and 16 MiB young-generation targets. V8 reported an 88 MiB aggregate managed-heap limit. The pinned scavenger rounds the young generation to three 8 MiB spaces, making the effective young generation 24 MiB with this target. Managed heap pressure behavior remains untested. The startup heap sample was 197,360 bytes used, with 3 external bytes. The 512 KiB stack limit was set inside verified native stack bounds and the recursion control caught `RangeError`. |
| Admission and output | Rejected changed source bytes, malformed UTF-8, early source EOF and an over-cap source. Rejected a 262,145-byte result, duplicate JSON keys and a second result callback. Ignored an injected wrong job ID. Cancellation and an expired parent job both discarded output and confirmed worker death and pipe closure. Actual delivery of a late result remains untested. |
| CPU and recovery | The worker verified both `RLIMIT_CPU` values were 5 seconds. The trusted infinite loop ended before unbinding. The app reported `WORKER_DIED` 4,805 ms after its armed acknowledgment and confirmed pipe closure. A subsequent startup in a fresh worker returned `42`. |
| Wall guard and parent deadline | The wall control kept the worker waiting after a successful fixture. Android logged process death at `20:22:56.965`, **6.519 seconds** after the armed log at `20:22:50.446`. The parent recorded Binder death approximately **20 seconds after** the system process-death event, returned `TIMEOUT`, and confirmed death and pipe closure. Its total duration was **26.890 seconds** against the 7-second job timeout. This run shows timely system-observed worker exit and a failed app-side lifecycle deadline. The reason for the delayed parent observation remains unresolved. The post-wall recovery and larger comparison were withheld. |

The final successful startup measured 40 ms from native initialization to fixture execution, 59 ms for the full native and loader stage and 468 ms end to end. Evaluation CPU and wall samples for the trivial expression both rounded to 0 ms. Worker PSS was 31,772 KiB when armed and 63,546 KiB before reply, with a 148,572 KiB process RSS high-water mark. PSS values are samples. They and RSS include the Android worker. They describe a single startup sample and do not establish performance variability or a runtime advantage.

### Fixture comparison status

The fixture generator reused the approved synthetic small, packed-table and object-record sources with the verified pinned EJS package and compact result assembly. It omitted the prior nondeterministic timestamp envelope so exact result bytes can be compared. It also reproduced the existing size-matched structured control. The opt-in APK contains all four digest-pinned inputs. The comparison requires three alternating runs per engine per fixture, exact matching result bytes and known answers. No comparison runs were completed because the lifecycle gate failed. QuickJS and V8 timing, memory and result parity for these workloads remain unmeasured in this phase. [Fixture preparation](../tools/diagnostics/prepare_v8_fixtures.py) · [Earlier QuickJS evidence](YOUTUBE_COMPATIBILITY_REASSESSMENT.md)

## Packaging, regressions and restoration

| Build on the Infinix | APK bytes | Readable installed package KiB | Private app data KiB | Direct native APK entries |
| --- | ---: | ---: | ---: | ---: |
| Exact original and restored ARM64 debug | 58,845,348 | 78,123 | 73,262 | 19 |
| Measured opt-in ARM64 debug | 99,722,590 | 220,355 | 73,262 | 21 |
| Experimental delta | +40,877,242 | +142,232 | 0 | +2 |

The installed package directory measurements use ADB `du -sk`. The baseline `oat` subdirectory was unreadable to the shell. These figures are readable allocated size rather than authoritative Android storage totals. `zipalign -c -P 16 -v 4` passed. The two experimental libraries use compressed ZIP entries and Android extracts them into the installed native library directory. Their ELF LOAD segments were inspected separately. The ordinary unsigned release is 1,576,589 bytes across four ABIs. Release installation, API 29 behavior and actual 16 KB runtime behavior remain untested. [Android native alignment guidance](https://developer.android.com/guide/practices/page-sizes)

After separating build outputs, the rebuilt ordinary debug APK was 58,839,017 B and the rebuilt opt-in APK was 99,583,257 B. The opt-in build left the ordinary APK byte-identical. All V8 libraries and fixture assets in the separate rebuild matched the measured device APK. The rebuild regenerated the existing debug TLS test certificates, and the rebuilt Python JNI shim had a different digest. The table uses the APK actually installed for device measurements.

The offline Gradle debug, instrumentation APK, JVM and release checks passed. The eight JVM tests were rerun. ADB restored both original APKs and verified the application APK's exact SHA-256 `c3f9cb4fe7abed11d5b2d96c6a5e101f8e4fc1b27ce1cbc323daa96cd555d810`. The restored APK passed 11 offline Android tests covering downloads, coordination, FFmpeg/FFprobe and MediaStore. Its **Run Isolated Engine Probe** button also passed the existing QuickJS, isolation, lifecycle and known-answer EJS tests. The two pre-existing repeated-helper stress cases still returned no result and are distinct from the withheld V8 comparison. The two Downwind exports present at the start retained their digests. No app data was cleared. Live metadata approval remains false.

To build with the existing full JDK 25 and NDK r28c, use the existing verified wheels and generate the inputs with host CPython. On this workstation the offline wrapper used `--no-daemon`, `JAVA_HOME` pointing to the full JDK, and process-local `GRADLE_OPTS` with `-Dorg.gradle.java.installations.paths=<full JDK path> -Dorg.gradle.java.installations.auto-detect=false` because the VS Code runtime lacked `jlink`.

```powershell
& $existingPython tools/diagnostics/prepare_v8_fixtures.py .native-work/v8-device-e7/fixtures
./gradlew.bat --no-daemon --offline -PdownwindV8DeviceProbe=true :app:assembleDebug :app:assembleDebugAndroidTest
# Opt-in APKs are under app/build/v8-device/outputs/apk/.
adb shell am instrument -w -r -e class me.ditom.downwind.V8DeviceQualificationTest#guardedStartup me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r -e class me.ditom.downwind.V8DeviceQualificationTest#guardedControls me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner
```

## Next approval gate

Retain the separate JNI bridge for offline work. Phase 1.2E.7.2 passed all six focused foreground wall controls and reproduced the delayed response in all six instrumentation-only controls on the Infinix. The device's legacy freezer suspended the caller while the independent worker guard still fired. All twelve workers retired and fresh-worker recovery succeeded. Request approval for the fixed trusted fixture comparison with the caller visibly focused and the screen awake. Background, interrupted and intermittently delayed lifecycle behavior remain unqualified. Node 24.23.0 remains limited to trusted offline fixtures. Authenticate, build and re-audit 24.24.0 or a later applicable security release before untrusted player execution or distribution. The mandatory alpha, optional beta and qualified stable gates remain in effect. [Paired lifecycle diagnosis](V8_WALL_TIME_DIAGNOSTIC.md#phase-12e72-paired-replay)
