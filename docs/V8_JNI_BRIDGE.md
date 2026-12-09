# Debug-only V8 JNI link qualification

## Phase 1.2E.10 build #10 compile and link

The existing standalone and device-probe sources cross-compiled with Windows NDK r28c Clang 19.0.1 and strictly linked against each qualified **24.24.0** build #10 DSO. The two outputs for a given probe match each other and the earlier build #9 probe binary by SHA-256. The DSO itself differs by builder and release. The new explicit `-CandidateBuild` argument selects a pinned manifest, library digest and size for standalone audits. `-AuditDeviceProbe` selects the existing device C++ source and produces only a local link-audit output. The existing Gradle device staging entry point still takes the build #9 pins. [Artifact identities](NODE_ANDROID_QUALIFICATION.md#phase-12e10-build-10-qualification)

Phase 1.2E.11 enabled explicit `-CandidateBuild XtVm10` selection in the opt-in device staging task. The staged JNI bridge retained the same digest and passed guarded loading, native initialization and tested allocator cleanup on Android. [Device results](V8_DEVICE_QUALIFICATION.md#phase-12e11-nodejs-24240-device-qualification)

| Probe | Bytes | SHA-256 | Resolved imports |
| --- | --- | --- | --- |
| Standalone JNI | 13,392 | `8106af4a9ede7a58076f8404746243e8a3d2919999cba3d92096f500d9e49813` | 26 V8, 7 Bionic |
| Device JNI | 21,336 | `74d5a537c5b41dc001c3fdd856fcd43d616d26eb06532f5d2f9578305f2f299f` | 41 V8, 14 Bionic, 2 Android logging |

The driver confirmed one JNI export per probe, ELF64/AArch64, 16 KB LOAD alignment, RELRO, immediate binding and non-executable stack. The direct dependencies are `libnode.so`, `libc.so`, `libdl.so` and `libm.so`, with `liblog.so` added by the device probe. Both link with `-nostdlib++`, `-z defs` and `--no-allow-shlib-undefined`. Each object passes `0x08` to `V8::Initialize(int)`. The candidate's exported factory and both linked probes use the same `std::__ndk1` ABI. XT-VM was rejected when presented under the GitHub #10 pin. Omitting libnode from each strict link produced an undefined `v8::V8::Initialize(int)` error.

In both DSOs, the platform factory calls into the embedded allocator that reaches Bionic `malloc`. The virtual deleting destructor calls the platform destructor, which terminates worker and foreground task runners, then uses the in-DSO deallocator that reaches Bionic `free`. The probes pass an empty tracing owner and hold the returned unique owner through V8 shutdown. The stack-owned ArrayBuffer allocators supply paired Bionic allocation and free virtual methods, and the bridge disposes the isolate before allocator teardown. The APK boundary carries JNI byte arrays and result/status data. No C++ allocation operators or second C++ runtime are imported by either probe. The build logs show the V8 snapshot generator and ICU data. Android startup, allocator accounting and destructor order under runtime conditions remain open.

```powershell
$ndk = "$env:LOCALAPPDATA/Android/Sdk/ndk/28.2.13676358"
$work = '.native-work/phase-1.2e10'
$driver = './tools/native-build/Test-V8JniLink.ps1'
& $driver -Candidate "$work/gh" -Ndk $ndk -CandidateBuild GitHub10
& $driver -Candidate "$work/gh" -Ndk $ndk -CandidateBuild GitHub10 -AuditDeviceProbe
& $driver -Candidate "$work/xt" -Ndk $ndk -CandidateBuild XtVm10
& $driver -Candidate "$work/xt" -Ndk $ndk -CandidateBuild XtVm10 -AuditDeviceProbe
# Expected pin rejection.
& $driver -Candidate "$work/xt" -Ndk $ndk -CandidateBuild GitHub10
```

For the missing-library controls, use each positive run's `v8_jni_link_probe.o` as `$object`. The output path is ignored.

```powershell
$bin = "$ndk/toolchains/llvm/prebuilt/windows-x86_64/bin"
& "$bin/clang.exe" '--driver-mode=g++' '--target=aarch64-linux-android29' `
    '-nostdlib++' '-shared' '-Wl,-z,defs,--no-allow-shlib-undefined' `
    $object '-llog' '-o' "$work/no-libnode.so"
& "$bin/llvm-objdump.exe" -dr $object
```

### Phase 1.2E.10 ordinary APK regressions

```powershell
$env:GRADLE_USER_HOME = "$env:USERPROFILE/.gradle"
.\gradlew.bat --no-daemon --offline :app:assembleDebug :app:assembleDebugAndroidTest `
    :app:testDebugUnitTest :app:assembleRelease :app:lintDebug
```

Gradle completed successfully, including debug lint, release lint and eight JVM tests. The debug lint report contains 13 findings across ABI coverage, dependency versions, a custom lint check, an activity label and unused resources. Direct ZIP entry inspection confirmed all three ordinary APKs exclude `libnode.so`, the V8 JNI libraries, fixture assets and experimental notices. The instrumentation APK was assembled for the host packaging check.

```powershell
$apkNames = 'app-debug.apk', 'app-debug-androidTest.apk', 'app-release-unsigned.apk'
foreach ($apk in Get-ChildItem app/build/outputs/apk -Recurse -Filter '*.apk') {
    if ($apk.Name -notin $apkNames) { continue }
    $zip = [IO.Compression.ZipFile]::OpenRead($apk.FullName)
    try {
        if ($zip.Entries.FullName -match '(^|/)(libnode\.so|libdownwind_v8_.*\.so|v8-device-(fixtures|licenses)(/|$))') {
            throw "Experimental V8 payload in $($apk.Name)"
        }
    } finally {
        $zip.Dispose()
    }
    Get-FileHash -LiteralPath $apk.FullName
}
```

| Ordinary APK | Native ABI | Bytes | SHA-256 |
| --- | --- | --- | --- |
| Debug application | `arm64-v8a` | 58,846,031 | `d08e99f1fe0693a7411ea0da9b94366867f878d04fa1af844e85bc1f05d32f85` |
| Debug instrumentation | No native DSOs | 2,651,237 | `f610b7604e460e9b066c01906a8deceb53802641306a4eaadd2283e670d1216` |
| Unsigned release | `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` | 1,576,589 | `fc6a391b4742e71bdc89a3b19f7cfe4ab86293c58e92ce99b00479efa00fa777` |

Installed sizes, startup, runtime memory and 16 KB device behavior were unmeasured in this host-only milestone. [Next device approval gate](NODE_ANDROID_QUALIFICATION.md#security-review-and-next-gate)

## Historical build #9 compile and link

Phase 1.2E.6 started from clean `main` at `bccea62878101949e656a7b3c9610af3281474ec`. The candidate is GitHub build #9 from Downwind `8e26893540241bc1fcfc15b4a8fab5daaa8afd7d`, Node.js 24.23.0 / V8 13.6.233.17, ARM64 API 29. Its 104,593,640-byte `libnode.so` matches SHA-256 `17d62cfd8a1bb16178a63b3a88db161973fe9837d6e251ebefdca1d31d09dad5`. [Artifact qualification](NODE_ANDROID_QUALIFICATION.md) · [Build #9](https://github.com/xtditom/Downwind/actions/runs/48282925323)

## Compile and link

The standalone PowerShell driver verifies the candidate's digest, pinned manifest, 121 header-tree files and recorded configuration. It uses the installed NDK r28c (`28.2.13676358`) and writes only to ignored `.native-work/v8-jni-bridge/`. The single JNI export accepts the exact bytes of one built-in trivial fixture and returns a status. It has no Java declaration, loader, manifest entry or Gradle integration.

```powershell
./tools/native-build/Test-V8JniLink.ps1 -Candidate .native-work/node-qualification-48282925323/gh -Ndk "$env:LOCALAPPDATA/Android/Sdk/ndk/28.2.13676358"
```

| Setting | Verified basis |
| --- | --- |
| Toolchain | NDK Clang 19.0.1, Android build 13624864, `--target=aarch64-linux-android29`. The candidate used the corresponding Linux toolchain and the same source revision. |
| C++ and ABI | The bridge matches the candidate's `-std=gnu++20 -fno-exceptions -fno-rtti -fno-strict-aliasing -DNDEBUG` and uses the NDK's libc++ ABI version 1, `std::__ndk1`. It uses libc++ headers and links with `-nostdlib++`. |
| V8 public headers | The Release target defines `V8_TARGET_ARCH_ARM64`, `V8_HAVE_TARGET_OS`, `V8_TARGET_OS_ANDROID` and `V8_PROMISE_INTERNAL_FIELD_COUNT=1`. Pointer compression, 31-bit Smis on 64-bit, V8 heap sandboxing and extra API checks are off. The inline `V8::Initialize()` check stays in place. The disassembled caller passes **0x08**, the Android bit, to `V8::Initialize(int)`. |
| Snapshot and ICU | The build logs show Android ARM64 `mksnapshot` generating a compiled V8 snapshot. The candidate contains linked ICU 78 data and has Node's application snapshot disabled. The bridge calls `InitializeICU(nullptr)` and uses the embedded V8 defaults. Device startup and embedded data usability remain to be tested. |

The driver compiles with `-O2 -fPIC -fvisibility=hidden -fvisibility-inlines-hidden -fstack-protector-strong -D_FORTIFY_SOURCE=2` and warnings as errors. The shared link takes the probe object and exact `libnode.so` path with `-z defs`, `--no-allow-shlib-undefined`, `-z max-page-size=16384`, RELRO, immediate binding, non-executable stack and a distinct SONAME. [Exact commands](../tools/native-build/Test-V8JniLink.ps1)

The final ELF is **13,392 bytes**, SHA-256 `8106af4a9ede7a58076f8404746243e8a3d2919999cba3d92096f500d9e49813`. It is ELF64 AArch64 `ET_DYN` with one JNI export, three 16 KB-aligned LOAD segments, RELRO, BIND_NOW and a non-executable stack. It has no RPATH, RUNPATH, text relocations or writable executable segment. The direct dependency list is `libnode.so`, `libc.so`, `libm.so` and `libdl.so`. All **26 V8 imports** resolve against build #9 and all **7 Bionic imports** resolve against the API 29 libc stub. Negative controls rejected XT-VM's byte-distinct candidate and found unresolved V8 symbols when `libnode.so` was omitted.

## Ownership assessment

- **Platform.** The factory's mangled signature uses the same `std::__ndk1` ABI and takes an empty tracing-owner argument. The bridge holds the returned unique owner and destroys it through the virtual base destructor. Build #9 disassembly follows allocation from the factory to Bionic `malloc`. Its concrete deleting destructor runs inside libnode, calls the platform destructor, and reaches Bionic `free` from within libnode. The bridge imports neither C++ allocation operators nor another libc++ runtime. This is static evidence for the specific factory and candidate. Android calling and destruction behavior still needs testing.
- **Tasks and backing storage.** The fixture adds no user tasks or runners. The default platform owns its runners and terminates them in its destructor. The normal path notifies the platform, disposes the isolate, shuts down V8 and its platform, then releases the platform owner. V8 borrows the stack allocator through a raw pointer. Its virtual methods allocate and free the backing bytes through libc. No persistent handles, backing-store owners or heap pointers cross JNI. The fixture will exercise a small ArrayBuffer if approved for execution. Callback threading and complete backing-store release before allocator teardown remain unverified.
- **Process and loader.** The fixture has no Node bootstrap or module bindings. The compile-only bridge provides neither guard setup nor an application entry point. The device design must arm the existing guards before bridge load and use V8's process lifecycle once inside a disposable Android worker. Android isolation remains essential with V8 heap sandboxing disabled. [Android NDK C++ runtime guidance](https://developer.android.com/ndk/guides/cpp-support) · [V8 embedding](https://v8.dev/docs/embed)

## Application regression

The default offline debug and debug instrumentation APK tasks succeeded. A forced rerun of `packageDebug` and `testDebugUnitTest` passed all **eight** JVM tests. The fresh ARM64 debug APK is **58,832,577 bytes**, previously 58,845,348 bytes. All 2,671 ZIP entry names, uncompressed payload digests and compressed lengths match the previous APK. Packaging bytes differ despite identical entry content. The first offline release attempt lacked the pinned `lint-gradle:32.5.3` tool in the cache. Ordinary `assembleRelease` then succeeded with dependency resolution, release lint and R8 enabled. The unsigned release APK is **1,576,589 bytes** and its four direct native entries span `arm64-v8a`, `armeabi-v7a`, `x86` and `x86_64`. Neither default APK nor the instrumentation APK includes libnode or the bridge. The debug live approval flag remains false. Installed sizes, device tests and the V8 APK delta remain unmeasured.

## Recommendation and next approval

Phase 1.2E.7 subsequently passed guarded Android startup and stopped at a missed parent deadline during the wall-time control. [Device qualification](V8_DEVICE_QUALIFICATION.md)

Retain the **separate JNI bridge** for a separately approved, debug-only device qualification. The link and static evidence support this narrow interface with one C++ runtime. If device testing shows a startup or allocator mismatch, or if tasks and backing stores outlive their owners, stop and seek approval for a narrow same-DSO C/JNI facade in a future native build.

Approve one debug-only route inside the existing named isolated worker, with the earlier resource profile and its CPU/wall guards, job-scoped pipes, cancellation and Binder death checks. Start with guarded JNI load, verify embedded snapshot/ICU and JIT-less operation, then compare the fixed trusted fixtures, allocator accounting, and orderly destructor and worker cleanup. Measure RSS/PSS, timings, APK and installed size. Verify the absence of Node globals, file/network access and executable code generation under JIT-less. API 29 and actual 16 KB runtime checks remain separate from ELF qualification. Node.js 24.23.0 remains restricted to trusted offline work. Authenticate, build and requalify 24.24.0 or a later applicable security release before untrusted input or distribution. [Proposed fixtures and profile](NODE_ANDROID_QUALIFICATION.md#proposed-offline-v8-milestone)
