# Offline V8 Android device qualification

Phase 1.2E.12 tested the same XT-VM build under the existing guards with listing-shaped EJS, the earlier repeated-helper shapes and explicit managed-memory pressure. V8 completed the 1 MiB helper fixture and reached its fatal allocation path on the mixed, larger helper and upper-heap fixtures. [Listing architecture assessment](LISTING_RUNTIME_ASSESSMENT.md)

## Phase 1.2E.11 Node.js 24.24.0 device qualification

Completed on December 10, 2026 from clean `main` and local `origin/main` at `cc8dccee2be7826db22737483e26032257426acf`. The Infinix X6837 reported Android 13 / API 33, `arm64-v8a`, 4,096-byte pages and 3,053,448 KiB available memory before the probe sequence. All device records further down this document use the earlier Node.js 24.23.0 candidate.

The opt-in APK used **XT-VM build #10**, Node.js **24.24.0**. Before packaging, the source archive matched SHA-256 `143ba4bbb5f2503691818f4280ff1c828f14b6f24566a24eb4f0bcf4d69f14a2`, all 164 manifest entries verified, and the extracted library matched SHA-256 `6ce9505b3a553612e1df1cd9be022519e80a3240e9313630d33e9595a519199a`. The APK and installed library matched the same pin. The rebuilt JNI bridge matched its existing digest `74d5a537c5b41dc001c3fdd856fcd43d616d26eb06532f5d2f9578305f2f299f`. The APK contained exactly two experimental DSOs, four verified fixture inputs and six notices. ZIP alignment passed with `zipalign -c -P 16 4`. [Build #10 provenance](NODE_ANDROID_QUALIFICATION.md#phase-12e10-build-10-qualification)

### Guarded startup, isolation and retirement

The three test entry points used a resumed and visibly focused `MainActivity`. The existing in-process focus, pause and screen-off checks now also cover startup and the guard controls. Active evaluation uses the focus cancellation signal except when the deliberate cancellation control supplies its own signal, with the focus latch still checked before and after that call. The tests observed 82 successful foreground checks across the sequence.

| Check | Observed result |
| --- | --- |
| Loading, snapshot and ICU | Native guard arming preceded library load. ICU initialization, V8 initialization (`13.6.233.17-node.66`), isolate and context creation, and the trusted startup expression returned `42`. The startup fixture passed German number formatting. Native initialization measured 40 ms, the worker evaluation path including loading and cleanup 60 ms, and job start through return 592 ms. |
| Code generation and isolation | The probe set `--jitless --no-expose-wasm`. Trusted checks found `require`, `process`, `Buffer` and `WebAssembly` absent. Evaluation recorded zero machine-code creation events across 22 measured V8 invocations. The worker had an isolated UID, could open neither parent-readable app-private marker and could not create an IPv4 stream socket. |
| Memory and ownership | The 512 KiB stack control caught `RangeError`. V8 reported an 88 MiB effective managed-heap limit. Startup allocated and released all 3 backing-store bytes. The external allocator held and released exactly 8,388,608 bytes and refused requests beyond the cap, with four refusals during V8 retries. All 12 V8 comparison runs balanced allocations through teardown. |
| Admission and output | Changed source, malformed UTF-8, early EOF, over-cap source, oversized output, duplicate JSON keys and repeated result callback were rejected. The injected wrong job ID was ignored. Cancellation and deliberate 450 ms expiry returned empty output with confirmed retirement. |
| CPU and independent wall guards | The trusted CPU loop returned `WORKER_DIED` before unbinding, 4,286 ms after the armed acknowledgment. The independent 6.5 s wall control returned `WORKER_DIED` before unbinding, with 6,527 ms from armed acknowledgment to parent observation and 387 ms left at the parent return trace. Both controls recovered in fresh workers that returned `42`. |

ActivityManager process exits, Binder death and pipe closure were verified for the startup worker, all 15 worker-backed control jobs and all 24 fixture jobs. The oversize source was rejected before binding. None of the unexpected stop conditions fired. Code-event counts cover the evaluation logger, with executable mapping inspection and managed heap pressure still open.

### Trusted fixture comparison

Both engines reproduced all four historical result digests across 24 paired runs, with three samples per engine and fixture. The comparison held the existing V8 and QuickJS-NG 0.18.0 resource profiles. Returns had **5,722–6,848 ms** of parent deadline remaining. JavaScript evaluation includes the runtime loader and native shutdown. PSS is a sample before reply and RSS is a process high-water mark. Both include Android worker overhead. Full minimum, median and maximum results are in local audit evidence.

| Fixture | Runtime | Median evaluation / end-to-end ms | Median reply PSS / peak RSS KiB | Historical 24.23.0 V8 medians, ms / KiB |
| --- | --- | ---: | ---: | ---: |
| Small | QuickJS-NG | 34 / 457 | 34,865 / 119,908 | |
| Small | V8 24.24.0 | 93 / 516 | 66,308 / 154,144 | 95 / 509 · 66,673 / 154,760 |
| Packed table | QuickJS-NG | 647 / 1,097 | 51,322 / 137,216 | |
| Packed table | V8 24.24.0 | 462 / 919 | 69,896 / 169,272 | 460 / 930 · 70,107 / 170,160 |
| Object records | QuickJS-NG | 1,124 / 1,564 | 64,686 / 150,524 | |
| Object records | V8 24.24.0 | 695 / 1,168 | 77,895 / 194,676 | 690 / 1,141 · 78,162 / 195,324 |
| Structured control | QuickJS-NG | 301 / 776 | 69,932 / 158,236 | |
| Structured control | V8 24.24.0 | 625 / 1,109 | 97,977 / 203,928 | 640 / 1,118 · 98,043 / 204,364 |

V8 retained its time advantage on the packed table and object records. QuickJS-NG was faster on the small and structured fixtures and had lower reply PSS and peak RSS on all four. Relative to historical V8, median end-to-end changes ranged from −11 to +27 ms and reply PSS from −365 to −66 KiB across these samples. Three pairs per fixture, different APK builds and system state limit causal performance conclusions.

### Packaging and restoration

| Debug ARM64 application | APK bytes | Readable installed package KiB | Private app data KiB |
| --- | ---: | ---: | ---: |
| Original ordinary APK | 58,845,348 | 78,123 | 73,262 |
| XT-VM #10 opt-in APK | 99,617,103 | 220,299 | 73,262 |
| Historical #9 opt-in APK | 99,589,297 | 220,223 | 73,262 |

The #10 opt-in APK added 40,771,755 B and 142,176 KiB against the ordinary app, and measured 27,806 B and 76 KiB above the historical #9 opt-in package. Readable allocated size comes from `du -sk` and excludes directories the shell cannot read. The installed opt-in app SHA-256 was `d3170252cb6d326b6d9cc3f1a0d4ec54028bdf56c20803e6ba5340fa8ca41b55`. The test APK was 2,881,326 B with no native entries, SHA-256 `3bd34ddaa589df967031ff504ba21cc120794a0a2ff72c3bbb560d440ed5f07d`.

The original app and test APKs both passed ZIP alignment and contained no experimental libraries or fixture assets. The installed originals were backed up before replacement. Restoration verified the original app SHA-256 `c3f9cb4fe7abed11d5b2d96c6a5e101f8e4fc1b27ce1cbc323daa96cd555d810` and test APK SHA-256 `7ff864ddcf4ea1fc1b76ccb302fd0be1032bbec54d351fcfd841038f6315ce80`. USB keep-awake was restored to its original value of `0`.

Eight JVM tests passed. The seven established ordinary instrumentation classes reported 11 passed cases and three skipped opt-in cases in 25.863 s. Both existing exports retained their SHA-256 digests. The data directory measured 73,262 KiB before and after, and the APKs were replaced in place with `adb install -r` to preserve app data. The restored app's readable installed package size returned to 78,123 KiB. No evaluator worker remained.

### Commands and architecture decision

Use the verified archive extraction, APK inspection and restoration procedure recorded in local evidence under `.native-work/v8-device-e11/`. The opt-in Gradle input now selects the independently pinned XT-VM artifact at `.native-work/v8-device-e11/xt`. The driver verifies the manifest, headers, notices and exact library before staging. The existing foreground check now also gates both startup and guard controls. The changes are limited to the opt-in Gradle task, qualification driver, instrumentation and documentation.

```powershell
$env:GRADLE_USER_HOME = "$env:USERPROFILE/.gradle"
.\gradlew.bat --no-daemon --offline -PdownwindV8DeviceProbe=true :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest
.\gradlew.bat --no-daemon --offline -PdownwindV8DeviceProbe=true :app:assembleDebugAndroidTest -x :app:prepareDebugV8DeviceProbe -x :app:prepareDebugPythonProbe
.\.native-work\v8-device-e11\Check-Apks.ps1
# The local device runner verifies the installed APKs and arranges restoration before starting these tests.
$runner = 'me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner'
foreach ($case in 'guardedStartup', 'guardedControls', 'compareTrustedFixtures') {
    adb shell am instrument -w -r -e class "me.ditom.downwind.V8DeviceQualificationTest#$case" $runner
}
# Run against the restored originals, with no live or demo opt-ins.
$classes = 'DownloadCoordinatorDeviceTest', 'ExampleInstrumentedTest', 'HttpsTransferDeviceTest',
    'MediaPostprocessingDeviceTest', 'MediaPublicationDeviceTest', 'MultistreamDownloadDeviceTest',
    'ProgressiveTransferDeviceTest'
$selectors = ($classes | ForEach-Object { "me.ditom.downwind.$_" }) -join ','
adb shell am instrument -w -r -e class $selectors $runner
```

Keep QuickJS-NG as the ordinary runtime and retain the patched V8 candidate as an experimental option. The V8 gain on two fixed workloads comes with higher memory use on every tested fixture and a roughly 41 MB APK increase. For the next architecture decision, prioritize an owner-approved offline comparison using a trusted representative of the previously blocked listing workload and explicit managed-memory pressure cases. Require evidence of a functional advantage and acceptable memory and package costs before considering a production switch. Background execution, minimum API 29 runtime behavior, an actual 16 KB runtime, and native dependency reachability remain open. The signed upstream update and successful trusted-fixture run do not qualify external scripts or production distribution.

## Historical build #9 device evidence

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
