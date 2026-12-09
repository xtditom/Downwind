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

### Phase 1.2E.7 fixture preparation

The fixture generator reused the approved synthetic small, packed-table and object-record sources with the verified pinned EJS package and compact result assembly. It omitted the prior nondeterministic timestamp envelope so exact result bytes can be compared. It also reproduced the existing size-matched structured control. The opt-in APK contains all four digest-pinned inputs. Phase 1.2E.7 stopped at the wall-time gate. Phase 1.2E.8 measured the four fixtures after the [paired lifecycle replay](V8_WALL_TIME_DIAGNOSTIC.md#phase-12e72-paired-replay). [Fixture preparation](../tools/diagnostics/prepare_v8_fixtures.py) · [Earlier QuickJS evidence](YOUTUBE_COMPATIBILITY_REASSESSMENT.md)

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

## Phase 1.2E.8 trusted offline comparison

Starting from clean `main` at `2620717`, all 24 runs passed on the Infinix X6837, Android 13 / API 33, `arm64-v8a`, with 4,096-byte pages. Available memory before the run was 3,604,624 KiB. The app reused the exact Phase 1.2E.7.2 ARM64 debug diagnostic APK with SHA-256 `7d131a177981d686aed058ef11e32f88813abb91d654337ba92dafde3a41b8bc`. The verified QuickJS-NG 0.18.0 evaluator (`ba8db47`), Node 24.23.0 / V8 13.6.233.17 bridge and four fixture assets stayed in that APK. The V8 DSO and bridge hashes, fixture hashes and static 16 KB ZIP alignment were rechecked. Offline Gradle built only the updated instrumentation APK and JVM tests with both native preparation tasks excluded.

Each fixture used three paired runs with alternating engine order and one new isolated worker per run. The test held the screen awake, required an unlocked and focused `MainActivity` before and after every job, and latched cancellation on window focus loss, activity pause or screen-off. All 48 foreground checks passed. Both engines shared the existing transport and validation, 6.5-second worker wall guard, 7-second parent job deadline, 512 KiB stack, 8 MiB source and 256 KiB result caps. Existing engine-specific CPU and heap limits remained in force. QuickJS-NG used 3 CPU seconds and a 64 MiB heap. V8 used 5 CPU seconds, an observed 88 MiB managed-heap limit and an 8 MiB external backing-store limit.

All six results per fixture matched byte for byte and passed the known-answer check. The EJS fixtures returned `dcba` and the fixture-specific `xyz` answer. The structured control returned `225791`.

| Fixed fixture | Source B | Result B | Result SHA-256 |
| --- | ---: | ---: | --- |
| Small | 159,452 | 119 | `b456b423dc6f9b3ca64c67ec6ed3ffd5d3829ba7e26da22039b0f8dc3d1570b3` |
| Packed table | 1,180,581 | 120 | `01cc918eaa61755e8267dcbb9eb83c31b78666bfc670cc809f9a35210d4a97eb` |
| Object records | 595,704 | 118 | `74239813208b61135281e392fb4020792af2e79cd8bfacc0bc8bf3fc24e0a322` |
| Structured control | 2,866,721 | 17 | `23b4f1c29549bd70ffa6be776a343e3160b887ae6388dfc06c619d228d4c302d` |

Each cell below gives minimum / median / maximum for three runs. Evaluation time is the wall time around the worker's runtime call, including the V8 loader, initialization and native disposal. End-to-end time runs from the parent's job start through its return after retirement. PSS was sampled when armed and before the reply. The table gives the reply sample. Armed PSS ranged from 31,079 to 31,850 KiB across both engines. RSS is the process high-water mark. Both memory measures include the Android worker and its mappings.

| Fixture | Runtime | Evaluation ms | End-to-end ms | Worker reply PSS KiB | Worker peak RSS KiB |
| --- | --- | ---: | ---: | ---: | ---: |
| Small | QuickJS-NG | 33 / 33 / 98 | 439 / 449 / 753 | 34,858 / 34,904 / 34,956 | 119,412 / 120,424 / 120,612 |
| Small | V8 | 93 / 95 / 96 | 477 / 509 / 546 | 66,653 / 66,673 / 66,781 | 153,400 / 154,760 / 155,128 |
| Packed table | QuickJS-NG | 628 / 643 / 650 | 1,058 / 1,070 / 1,079 | 51,229 / 51,254 / 51,293 | 137,784 / 137,812 / 137,828 |
| Packed table | V8 | 456 / 460 / 486 | 929 / 930 / 932 | 70,043 / 70,107 / 70,210 | 170,032 / 170,160 / 170,232 |
| Object records | QuickJS-NG | 1,124 / 1,130 / 1,138 | 1,519 / 1,553 / 1,580 | 64,548 / 64,563 / 64,672 | 150,960 / 151,128 / 151,244 |
| Object records | V8 | 660 / 690 / 708 | 1,112 / 1,141 / 1,159 | 78,126 / 78,162 / 78,194 | 195,176 / 195,324 / 195,420 |
| Structured control | QuickJS-NG | 294 / 299 / 307 | 750 / 770 / 772 | 68,059 / 69,757 / 69,854 | 156,792 / 158,660 / 158,824 |
| Structured control | V8 | 629 / 640 / 655 | 1,111 / 1,118 / 1,134 | 97,911 / 98,043 / 98,171 | 204,352 / 204,364 / 204,580 |

All 24 calls returned with 5,721–6,848 ms remaining before the parent job deadline. Each worker closed its pipes, the parent confirmed Binder death and both local pipe closures after unbinding, and ActivityManager recorded all 24 distinct worker exits. Binder death followed unbinding by 33–70 ms. No evaluator worker remained after restoration. V8 reported zero machine-code generation events and balanced its external allocations in all 12 runs.

### Restoration and regressions

The opt-in ARM64 debug APK measured 99,589,297 B and 220,223 KiB for the readable installed package directory. The ordinary ARM64 debug APK measured 58,845,348 B and 78,123 KiB. Private app data measured 73,262 KiB before, during and after the comparison. The directory measurements use ADB `du -sk` and cover the entries readable to the shell. Both original APK hashes matched after restoration. USB keep-awake returned to `0`, and the two existing exports retained their digests. No release APK was built or installed for this phase.

Eight offline JVM tests and 11 Android regressions on the restored APK passed. AndroidJUnitRunner displayed `OK (14 tests)` including three assumption skips for the opt-in external HTTPS transfer and two demos that retain exports. Terminal test statuses confirmed eleven passes and no failures. The fixture comparison made no external media requests. Local filtered evidence is under `.native-work/v8-compare-e8/`.

```powershell
./gradlew.bat --no-daemon --offline -PdownwindV8DeviceProbe=true :app:assembleDebugAndroidTest :app:testDebugUnitTest -x :app:prepareDebugV8DeviceProbe -x :app:prepareDebugPythonProbe
# Install the verified opt-in app APK and the rebuilt test APK. Keep the device awake and unlocked.
adb shell am instrument -w -r -e class me.ditom.downwind.V8DeviceQualificationTest#compareTrustedFixtures me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner
```

## Runtime recommendation and next approval gate

Keep QuickJS-NG in the ordinary APK and retain V8 as an offline candidate. V8 improved median end-to-end time for the packed-table and object-records fixtures by 140 and 412 ms. QuickJS-NG finished the small and structured fixtures 60 and 348 ms sooner at the median. QuickJS-NG used less worker PSS and peak RSS on all four fixtures. The opt-in package added 40,743,949 B to the debug APK and 142,100 KiB to the readable installed directory. The synthetic corpus, three samples per engine and single device establish foreground correctness and turnover for these cases. Live player compatibility, managed heap pressure, background and interrupted lifecycle, API 29 and 16 KB runtime behavior remain unqualified. The earlier live QuickJS-NG resource failure remains open.

The next owner decision is whether to authenticate, build and re-audit Node 24.24.0 or a later applicable security release for further offline qualification. Node 24.23.0 remains restricted to trusted offline fixtures. Untrusted player execution, live YouTube, production integration and distribution require separate approval. The mandatory alpha, optional beta and qualified stable gates remain in effect. [Node security checkpoint](NODE_ANDROID_QUALIFICATION.md) · [Paired lifecycle diagnosis](V8_WALL_TIME_DIAGNOSTIC.md#phase-12e72-paired-replay)
