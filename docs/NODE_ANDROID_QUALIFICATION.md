# Node.js Android candidate qualification

## Phase 1.2E.10 build #10 qualification

On December 10, 2026, clean `main` and the local `origin/main` reference both pointed to `fc78327da69fcf4ac282eee3a281cc2f49470939`. The two build #10 candidates are Node.js **24.24.0**, V8 **13.6.233.17**, Android **ARM64/API 29**, and NDK **r28c (28.2.13676358)**. All build #9 results below apply to **24.23.0**.

| Evidence | GitHub Actions #10 | XT-VM #10 |
| --- | --- | --- |
| Outer ZIP | 37,552,006 B, SHA-256 `18baa391f3c140ba1b70f992cfe81fa74c473e71be3a46715a50a73b256d4e63` | Direct tarball |
| Inner tar.gz size | 37,551,524 B | 37,490,637 B |
| Inner tar.gz SHA-256 | `6275659553650b04e93b23ff21345427b47d3e04b3c6304067baee30cd33eb44` | `143ba4bbb5f2503691818f4280ff1c828f14b6f24566a24eb4f0bcf4d69f14a2` |
| Inner `SHA256SUMS` digest | `8cd9f7fef6557f2ed4b7d3cef1a9eb39ade4345267b18d6c2ddb2db052f30394` | `505170ae24ae0123cd5ef66be61ce334a2f10c376a11b0f7185f06490cbb8849` |
| Stripped `libnode.so` size | 104,642,792 B | 104,642,792 B |
| `libnode.so` SHA-256 | `926324570d395c7caa23e272c550a295c08cdf51145227262288c8aee2846488` | `6ce9505b3a553612e1df1cd9be022519e80a3240e9313630d33e9595a519199a` |
| ELF Build ID | `a6d64114c2ef9e825c9d701e18656456cdcf286f` | `866fab0066ebe842fe2534016b36f0b20144caf4` |
| Recorded Make time, CPU, maximum RSS, exit | 1 h 40 m 45 s, 199%, 2,984,476 KiB, 0 | 2 h 10 m 14 s, 395%, 2,984,644 KiB, 0 |

The GitHub ZIP contained exactly the tarball and its sidecar. Both tarballs matched their sidecars and passed safe extraction and all 164 manifest hashes across 165 regular files. The XT-VM archive and library also matched the owner-supplied digests. The separate XT-VM console log records the matching archive digest and the passing seven-case preflight. Its stream differs from the packaged Make log. The GitHub workflow duration of 1 h 41 m 30 s comes from the owner. The local ZIP digest and embedded commit were verified, and the GitHub CLI had no authenticated session to corroborate the private run and server-published artifact digest.

The fresh GnuPG keyring verified both bundled source manifests, the upstream release tag and the release commit with fingerprint `5BE8A3F6C8A5C01D106C0AD820B1A390B168D356`. The retained official 57,137,784-byte source archive matched signed SHA-256 `8ee4652b61182ed3770d20d2d2e3ac9cdab571328ebd3f0289359ae2392fbbdd`. All 121 packaged V8 headers matched its source and build #9. Both packages contained six matching notices. `Node-LICENSE` and the added MIT `nbytes-LICENSE` matched the signed source archive, three NDK notices matched the retained pinned Linux NDK notice files, and the Downwind notice matched the checkpoint. Package notice placement and distribution obligations remain release work. Source signatures authenticate upstream inputs. Artifact association also relies on the build records and the available outer digest evidence. [Build provenance](NODE_ANDROID_BUILD.md#provenance-and-security)

Both packages record successful source and NDK integrity checks, patch, host atomic link, build and ABI evidence. The GitHub packaged scripts and patches matched Git, and the only XT-VM recipe difference was `jobs=4` in place of `jobs=2`. Both recorded Clang 19.0.1 revision `97a699bf4812a18fb657c2779f5296a4ab2694d2`, Python 3.12.3, GNU Make 4.3 and GNU ld 2.42. GitHub used Ubuntu 24 runner image `20261129.29.1` and kernel `7.0.0-1018-aws`. XT-VM recorded kernel `7.0.0-1020-azure`. The four build #9 and #10 `config.gypi` files share SHA-256 `5603085b486c79d99d59933668cb9fc3a4d0fdfdc03beb44dca54d9913f67968`. The Linux NDK archive verification was taken from the recorded checks and existing pinned evidence. The local rerun used the installed Windows NDK r28c and API 29 stubs. These timings measure the Make command in two different environments.

### ELF and reproducibility

- Both independently passed `check-elf.sh` and `check-node-android-abi.sh`. Both are little-endian ELF64 AArch64 shared objects with the API 29/r28c Android note, `libnode.so` SONAME and direct dependencies on `libc.so`, `libdl.so`, `liblog.so` and `libm.so`. Each has four congruent `0x4000` LOAD segments, RELRO, immediate binding and a non-executable stack. The audit rejects an interpreter, RPATH/RUNPATH, text relocations and writable executable LOAD segments.
- The same **456** imports and bindings appear in all four build #9 and #10 libraries. The inventory SHA-256 is `229110958775cbeb4785d972b0ae4ea136d59a2b10dceebe6be9ea3e9f10030a`. API 29 resolves every required import. The only absences are the four unversioned WEAK `ZSTD_trace_*` hooks, the V8 TLS initializer `_ZTHN2v88internal12trap_handler21g_thread_in_wasm_codeE` and unversioned WEAK `memfd_create`. The prior null-check, zero-initialized TLS and compiler-rt address-check evidence applies to the unchanged exception list. All eight required V8 exports and all seven ABI fixture cases passed.
- Both #10 libraries have the same **27,784** exported names and symbol types. Relative to #9, 30 were added and 15 removed, including llhttp, Zstd, simdjson and Node HTTP/2 and permissions changes. Each stripped library grew **49,152 B**. GitHub's inner archive grew **20,375 B** and XT-VM's grew **17,640 B**. The local GitHub outer ZIP grew **20,415 B**.

All four ELFs have the same 30 named sections and 11 program headers. LOAD permissions and alignment match. The two #10 binaries differ in LOAD offsets and sizes, addresses and section content. Example file offsets and sizes are in hexadecimal.

| Section | GitHub #9 offset / size | GitHub #10 offset / size | XT-VM #10 offset / size |
| --- | --- | --- | --- |
| `.dynsym` | `368 / a5630` | `368 / a5798` | `368 / a5798` |
| `.rela.dyn` | `2979a8 / 1e8fa0` | `297f48 / 1e90f0` | `297f48 / 1e90f0` |
| `.rodata` | `4c2e40 / 2ccf188` | `4c3640 / 2cd2d38` | `4c3640 / 2cd3b08` |
| `.text` | `37a1000 / 2aea5dc` | `37a6000 / 2af262c` | `37a7000 / 2af265c` |
| `.init_array` | `63727f0 / 150` | `637f980 / 150` | `63809b0 / 150` |

Both #10 binaries embed 154 absolute source paths in `.rodata`. Their normalized path inventories match after removing prefixes of 59 and 82 bytes respectively, including the separator. The differing paths explain part of the `.rodata` difference. The binaries also differ in `.text` size, relocation content and Build IDs. The two independent builds converge on the audited ABI and are byte-distinct. The observations do not isolate the full causes or establish a worker-count effect. Embedded paths and deterministic output remain release considerations.

### Security review and next gate

The signed 24.24.0 release contains 16 Node fixes for the 24.x line. The four high-severity fixes concern Node HTTP/2 file responses, TLS renegotiation authorization, IPv6 certificate identity and blocking PEM parsing. Other fixes affect Node HTTP/2 and socket lifecycle, proxy handling, session and trust handling, transferred blocklists and the `node:v8` heap-snapshot permission check. CVE-2026-143946 is listed for 26.x. Both release tags resolve to the same `deps/v8` tree `1c603187fc0ebe3b2170cef598a9d47dd6bea6d4`. [Upstream advisory](https://nodejs.org/en/blog/vulnerability/december-2026-security-releases) · [Release and signed tag](https://github.com/nodejs/node/releases/tag/v24.24.0)

The bridge enters V8 platform, ICU, isolate and context APIs directly. Its JavaScript interface exposes a bounded result callback, with no Node bootstrap, `node:v8`, HTTP/TLS, filesystem or network bindings. No path from that interface to the named Node APIs was identified. The build disables Node OpenSSL and Corepack. The build logs and exports still show bundled native components including nghttp2, llhttp, Zstd, zlib, simdjson and nbytes. Undici is an upstream dependency update with no exposed Node module in this interface. A shared library load can run native initialization. The link and source review do not establish reachability of changed dependency code during loading, V8 snapshot or ICU startup, or fixture evaluation. The device probe sets `--jitless --no-expose-wasm`, and the V8 heap sandbox is disabled at build time. Guard order, isolation, runtime flags, memory and lifecycle behavior still require testing with these exact bytes. The separate production Python/OpenSSL stack is outside this Node update. [JNI qualification](V8_JNI_BRIDGE.md#phase-12e10-build-10-compile-and-link) · [Build security research](NODE_ANDROID_BUILD.md#provenance-and-security)

**Recommend XT-VM build #10 for the next separately approved trusted offline Android device milestone.** Its archive and DSO have independent owner-provided digests, and both builders passed the same static and JNI checks. Keep GitHub #10 as corroborating output and verify the private run and published ZIP digest before using it as the reference. The next gate covers one isolated, opt-in debug candidate with the existing guarded fixed-fixture matrix. API 29 runtime, an actual 16 KB runtime, experimental APK ZIP alignment and installed size, untrusted workloads, production replacement and distribution require further evidence and approval.

Phase 1.2E.11 subsequently passed the guarded trusted-fixture matrix using the XT-VM candidate on the API 33 Infinix with 4 KiB pages. That milestone also measured the opt-in APK and installed package size and verified static ZIP alignment. [Phase 1.2E.11 results](V8_DEVICE_QUALIFICATION.md#phase-12e11-nodejs-24240-device-qualification)

### Repeat the host checks

From the repository root, use the backups supplied for build #10 and the previously retained build #9 and phase 1.2E.9 inputs. Working outputs are under ignored `.native-work/phase-1.2e10/` and `.native-work/v8-jni-bridge/`.

```powershell
$backup = 'D:/1_Workspace/Downwind-Backups/build-10'
$work = '.native-work/phase-1.2e10'
$name = 'node-android-24.24.0-arm64-api29'
$ndk = "$env:LOCALAPPDATA/Android/Sdk/ndk/28.2.13676358"
$zip = "$backup/GitHub/$name-offline-candidate.zip"
Get-FileHash -LiteralPath $zip
tar -tf $zip
Expand-Archive -LiteralPath $zip -DestinationPath "$work/zip"
$extract = './.native-work/node-qualification-48282925323/Extract-Candidate.ps1'
& $extract -Archive "$work/zip/$name.tar.gz" -Destination "$work/gh" `
    -Expected '6275659553650b04e93b23ff21345427b47d3e04b3c6304067baee30cd33eb44'
& $extract -Archive "$backup/XT-VM/$name.tar.gz" -Destination "$work/xt" `
    -Expected '143ba4bbb5f2503691818f4280ff1c828f14b6f24566a24eb4f0bcf4d69f14a2'
Get-FileHash "$work/gh/lib/arm64-v8a/libnode.so","$work/xt/lib/arm64-v8a/libnode.so"
Get-Content "$work/zip/$name.tar.gz.sha256","$backup/XT-VM/$name.tar.gz.sha256"
$env:DOWNWIND_NDK = $ndk
& 'C:/Program Files/Git/bin/bash.exe'
```

In Git Bash, use fresh output paths for an independent rerun. Inspect log and disassembly output locally because native builds can embed private paths.

```bash
set -euo pipefail
work=.native-work/phase-1.2e10
prior=.native-work/phase-1.2e9
bin="$(cygpath -u "$DOWNWIND_NDK")/toolchains/llvm/prebuilt/windows-x86_64/bin"
stubs="$bin/../sysroot/usr/lib/aarch64-linux-android/29"
export GNUPGHOME="$PWD/$work/gnupg"
mkdir -p "$GNUPGHOME"
sha256sum "$prior/signer.asc" "$prior/node-v24.24.0.tar.xz"
gpg --batch --import "$prior/signer.asc"
for target in gh xt; do
    gpg --batch --status-fd 1 --output "$work/$target-authenticated.txt" \
        --decrypt "$work/$target/evidence/SHASUMS256.txt.asc"
    grep ' node-v24.24.0.tar.xz$' "$work/$target-authenticated.txt"
    lib="$work/$target/lib/arm64-v8a"
    bash tools/native-build/check-elf.sh "$bin/llvm-readelf" "$lib" "$work/$target-audit/elf" node-android
    bash tools/native-build/check-node-android-abi.sh "$bin" "$stubs" "$lib/libnode.so" "$work/$target-audit"
    "$bin/llvm-readelf" -WS "$lib/libnode.so" > "$work/$target-10-sections.txt"
    "$bin/llvm-readelf" -Whlnd "$lib/libnode.so" > "$work/$target-10-headers.txt"
done
bash tools/native-build/test-node-android-abi.sh "$bin" "$stubs"
```

After importing the signer, run these commands in PowerShell to verify the signed release objects against that same keyring. The Git for Windows GnuPG executable expects a POSIX path in `GNUPGHOME`.

```powershell
$env:GNUPGHOME = '/d/1_Projects/Downwind/.native-work/phase-1.2e10/gnupg'
$gpg = 'C:/Program Files/Git/usr/bin/gpg.exe'
$tree = '.native-work/phase-1.2e9/upstream-git'
git -c "gpg.program=$gpg" -C $tree verify-tag --raw v24.24.0
git -c "gpg.program=$gpg" -C $tree verify-commit --raw 5ce7963b998f5e944b6f18def1dbe23e7e2e164d
git -C $tree rev-parse v24.23.0:deps/v8 v24.24.0:deps/v8
```

## Historical build #9 qualification

Phase 1.2E.5 evaluated build inputs and ELF files at Downwind `8e26893540241bc1fcfc15b4a8fab5daaa8afd7d` on December 9, 2026. The existing QuickJS-NG evaluator and Phase 1.2F.2 media pipeline remain the app baseline.

## Artifact identity and checks

Both builds recorded Node **24.23.0**, V8 **13.6.233.17**, ARM64/API **29**, and NDK **r28c (28.2.13676358)**. GitHub reported run #9 successful at the approved commit and uploaded artifact `16283688445`. Its 37,531,591-byte ZIP matched GitHub's SHA-256 `4fe4ecf7a6641c5d0095c8e3e37ecc0be9ca747f42431cab3991adfd83b1a8c4`. The XT-VM archive matched the supplied backup digest and sidecar. That build's packaged inputs match the checkpoint with one worker-count change, from two to four. [Run #9](https://github.com/xtditom/Downwind/actions/runs/48282925323)

| Layer | GitHub Actions | XT-VM |
| --- | --- | --- |
| Inner archive, bytes | 37,531,149 | 37,472,997 |
| Inner archive SHA-256 | `d042cc689e8a16a369f2e87eff9020f4958a53d1f26923697e0254e6b52e1649` | `f0939fbe0e52aa684910e1872a478b8f083efe1ed1d6d0fae8ea00062024af04` |
| Stripped `libnode.so`, bytes | 104,593,640 | 104,593,640 |
| `libnode.so` SHA-256 | `17d62cfd8a1bb16178a63b3a88db161973fe9837d6e251ebefdca1d31d09dad5` | `f42e233cfa1c1f436c435b56d71abd51dbe50d4bf9de9692e0cd62d4ce4273ef` |
| ELF Build ID | `3440cd28004793b901cc0343a25cc469fc687fc1` | `d831efb6165dc4cea34f0775b47d8fa01fb71b25` |
| Make wall time and exit | 2 h 03 min 15 s, exit 0 | 2 h 08 min 30 s, exit 0 |

The GitHub ZIP contained only the archive and its checksum sidecar. Each inner archive contained 164 regular files, including the manifest itself. All 163 listed hashes matched with complete coverage. Safe extraction accepted only the expected library, headers, evidence and notices under ignored `.native-work/`. GitHub's bundled scripts and patches matched the tracked commit. Both artifacts carried the same signer key and signed source manifest. The pinned signer verified the manifest, and its Node archive digest matched the authenticated local source. The 121 header-tree files and five license/notice files matched between builders. Node's license matched the official source and the three NDK notices matched the pinned Linux NDK. The fifth file is Downwind's build notice. These are the expected component notices for the candidate. Final APK notice placement and distribution obligations still require release review.

On both artifacts the unchanged project ELF and ABI scripts passed with the installed Windows NDK r28c inspection tools and API 29 stubs. Each binary is ELF64 AArch64 `ET_DYN` with SONAME `libnode.so`, an Android ident note for API 29 and r28c, and only `libc.so`, `libdl.so`, `libm.so` and `liblog.so` as direct dependencies. Each has four 16 KB-aligned LOAD segments, RELRO, immediate binding and a non-executable stack. The checks found no interpreter, RPATH/RUNPATH, text relocations or writable executable segment. The two libraries have the same 456 dynamic imports and bindings. The only API 29 absences are the six reviewed unversioned WEAK imports: the four `ZSTD_trace_*` begin/end hooks, the V8 TLS initialization helper `_ZTHN2v88internal12trap_handler21g_thread_in_wasm_codeE`, and `memfd_create`. All eight required V8 export checks passed. This establishes static ELF/ABI qualification. Startup and optional-import behavior still need device evidence.

## Independent build comparison

GitHub completed the entire workflow in **2 h 04 min 01 s** with two Make workers. XT-VM used four workers on an owner-reported Azure Standard_E4as_v4 with four vCPUs and 32 GiB RAM. Both reported Linux `7.0.0-1020-azure`, Python 3.12.3, Make 4.3, identical NDK Clang 19.0.1 revision `97a699bf4812a18fb657c2779f5296a4ab2694d2`, and GNU ld 2.42 in provenance. Both host-link preflights passed and both builds had identical `config.gypi`. The Make timing reports recorded maximum resident sizes of 2,984,732 KiB and 2,984,520 KiB respectively. These are command-level measurements, with no aggregate runner memory or controlled scaling comparison. The two-worker run's shorter Make duration does not establish a worker-count effect.

The ELF headers describe the same architecture and format, and the 30 named sections match. Offsets, contents and some section sizes differ. The normalized inventories match for all **27,769** exported names and symbol types, while addresses differ. Both binaries embed 154 build-root strings in `.rodata`. Their normalized path inventories match after removing prefixes of 58 and 73 bytes respectively. The embedded path differences account for some binary differences. The differing Build IDs, relocation data, symbol tables and `.text` sizes (45,000,156 and 45,000,132 bytes) show further layout or code differences. The evidence does not isolate a single cause for all differences. The two builds repeat the procedure and converge on the audited ABI. They are byte-distinct.

**Retain the GitHub #9 tarball as the reference for any approved trusted-fixture experiment.** It has a direct run-to-commit association, a GitHub-published ZIP digest and the unmodified checked-in recipe. Retain XT-VM as independent corroboration. Keep archives and private logs outside Git. Before public app packaging, review the embedded build-path disclosure and, if needed, qualify path normalization with fresh artifacts.

## December security release

Node published **24.24.0 LTS** on December 9 with the fixes for the 24.x line. The advisory describes Node HTTP/2, TLS and crypto issues, networking and proxy behavior, and a Node permission-model issue involving the `node:v8` diagnostic heap snapshot API. The filesystem Buffer-path advisory CVE-2026-143946 is listed for 26.x only. A bare V8 context has no Node bootstrap, built-in module bindings, listeners or heap snapshot hook. These named Node API issues have no identified path through that proposed interface. The 24.23.0 recipe also disables Node OpenSSL. The official tags have the same `deps/v8` tree (`1c603187fc0ebe3b2170cef598a9d47dd6bea6d4`), while the bundled Zstd and zlib trees changed. The reachability of affected bundled code through the proposed bridge and startup path remains unverified. [December advisory](https://nodejs.org/en/blog/vulnerability/december-2026-security-releases) · [24.24.0 release](https://nodejs.org/fr/blog/release/v24.24.0) · [24.23.0 dependency tree](https://github.com/nodejs/node/tree/v24.23.0/deps) · [24.24.0 dependency tree](https://github.com/nodejs/node/tree/v24.24.0/deps)

24.23.0 is suitable only as a candidate for a separately approved experiment with fixed, trusted offline fixtures and the verified Android isolation model. Apply 24.24.0 or a later applicable security release, authenticate the new source and build and audit fresh artifacts before qualifying external player code or distribution. An offline experiment qualifies its tested version and scope only. Keep live YouTube locked and the mandatory alpha, optional beta and qualified stable release gates in place.

## Proposed offline V8 milestone

Start with an opt-in debug-only APK input and reuse the named, single-use Android isolated service and the existing Binder and two-pipe protocol. Keep the V8 route private to a fixed test entry point that selects bundled, digest-checked fixtures. Pin the complete input if a fixture includes assembled EJS. Admit only those approved byte sequences to V8, with no runtime selector available to the production evaluator or the download path. Reuse UID, permission, request ID, deadline and strict UTF-8 checks, result JSON validation, cancellation, late-response rejection, pipe closure and observed Binder death before admitting another job. Existing QuickJS dispatch and production packaging remain as they are. [Existing evaluator](QUICKJS_INTEGRATION.md) · [Isolation evidence](ISOLATION_PROBE.md)

1. **Compile and link before attempting installation.** Use the chosen artifact's exact exported headers and build settings, Clang/libc++ from NDK r28c, ARM64 and API 29. Check V8 build configuration against the binary, including pointer compression, sandbox and other settings used by the inline `V8::Initialize()` ABI check. Pointer compression and the V8 heap sandbox are disabled in the candidate configuration. The Android process boundary is therefore essential. Keep the existing libnode audit and separately check the bridge's ELF hardening and dependency closure. Resolve bridge imports against the exact libnode exports and the API 29 stubs.
2. **Resolve C++ ownership before runtime work.** A separate experimental JNI bridge is the smallest packaging change if a narrow C++ boundary can be shown safe. Expose only JNI byte arrays and status values to Kotlin. The platform API uses `std::unique_ptr` across the V8 interface, and `libnode.so` embeds a static libc++ runtime. Prove matching ABI and allocation/deallocation ownership for the platform, task lifetime and backing stores. Keep custom allocator storage and its allocate/free methods together, and keep it alive until the isolate and its backing stores are gone. An export check or a successful link alone leaves ownership unproven. If the boundary is unsafe, stop and seek approval to put the narrow C/JNI facade in the same DSO during a patched native build. Avoid adding a second shared STL or changing the loader search path.
3. **Initialize inside the guarded worker.** The existing QuickJS JNI DSO provides the CPU and monotonic wall guards. Load the guard first and arm it before loading the V8 JNI bridge or running V8 initialization. Set `--jitless` process-wide before V8 initialization, disable or withhold WebAssembly and validate that executable code generation is absent under the proposed mode. The build uses the generated V8 startup snapshot and linked ICU data while Node's application snapshot is disabled. Check those assumptions during startup and use trusted embedded data only. Initialize one platform in the disposable process, then create one fresh isolate, handle scope and context. Expose only a bounded, one-shot string result callback. Omit Node `process` and `require`, module loaders, filesystem, network, native addons, inspector and any user-provided source or snapshot. Dispose the isolate and native owners in order on normal completion and require process death on abort. [V8 embedding guidance](https://v8.dev/docs/embed) · [V8 JIT-less mode](https://v8.dev/blog/jitless)
4. **Prove behavior on the approved test device.** Run a startup and trivial evaluation first. Then compare QuickJS and V8 against the existing small, packed-table, object-record and size-matched structured fixtures using identical source bytes and exact expected results. Cover invalid input, the one-shot result contract, output size/JSON limits, cancellation, wrong/late replies, hard CPU/wall exits, Binder death, pipe closure and recovery in a fresh worker. Verify file/network denial with the existing positive controls and absence of Node host bindings. Run ordinary APK regressions afterward. Keep API 29 runtime, an actual 16 KB runtime, untrusted workload behavior and production packaging as separate gates. [Existing fixtures](YOUTUBE_COMPATIBILITY_REASSESSMENT.md)

Expected implementation touchpoints are the debug `IsolatedEvaluator` client/service/probe classes, a narrow V8 JNI source under `tools/native-probe/`, and an opt-in verified native input and APK packaging path in the existing Gradle tooling. Use the current non-exported isolated manifest entry if routing remains fixture-only. Record all source/API pins in the build evidence and keep the library in installer-managed `lib/arm64-v8a/`. A compile/link-only first increment should confirm the bridge ABI and stop before installation if it cannot. No new application entry point, YouTube traffic or Android execution was part of this audit.

Retain the profile proposed in [Node build foundation](NODE_ANDROID_BUILD.md#smallest-offline-device-qualification) for separate approval. It keeps **8 MiB** source, **256 KiB** result, **5 s** bind, **7 s** parent job, **30 s** operation, **6.5 s** independent wall and **5 s** cumulative worker CPU. Proposed V8 generation maxima are **64 MiB old / 16 MiB young**, with an **8 MiB** outstanding ArrayBuffer allocator budget and **512 KiB** stack target only if verified. Measure actual limits, CPU/wall time, peak RSS/PSS and total package and installed size. Managed heap and allocator limits cover different memory from whole-process RSS. V8 can terminate the process on native OOM. Treat unexpected process death as a failed job and verify cleanup and a fresh-worker recovery.

**Follow-up.** Phase 1.2E.6 completed the debug-only compile/link check against build #9. The next approval covers the isolated debug route and fixed-fixture device matrix with the stated resource profile. A revised native build, including a same-DSO facade if needed, requires separate approval. Approve the security-current re-pin, build and re-audit before qualifying untrusted workloads. Keep production runtime selection and public release gated. [Bridge qualification](V8_JNI_BRIDGE.md)
