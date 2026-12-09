# Debug-only V8 JNI link qualification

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
