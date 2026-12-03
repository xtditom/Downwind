# Isolated QuickJS evaluator preparation

Phase 1.2B.5C starts at `451818f`. Downwind keeps its verified CPython, FFmpeg, FFprobe, OpenSSL, yt-dlp, EJS and certifi integrations. The first functional release bundles the engines and uses QuickJS-NG for JavaScript. The existing QuickJS CLI stays available for trusted offline diagnostics. The networked extractor will require the isolated evaluator. Downloader lifecycle and update management follow later, with modular APKs and multiple runtimes deferred. [Architecture](ARCHITECTURE.md) · [Security review](JS_SECURITY_REVIEW.md)

## Source and build

| Input | Verified pin |
| --- | --- |
| QuickJS-NG source commit | `ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed`, tree `9afbb9b183b46f30e0167962b080bddde04b2743` |
| Codeload source archive | 931,551 bytes, SHA-256 `3d5a8705df6a2b1b5ba93641711682872570c3722c210f99e4f68979f3f9dadf` |
| NDK and target | r28c `28.2.13676358`, existing archive pins, Android `arm64-v8a` API 29 |

Local GnuPG verified the commit signature against GitHub's official web-flow key `968479A1AFF927E37D1A566BB5690EEEBB952194`. All 255 regular archive members matched the signed Git tree's blob IDs and executable modes. The unused `test262` gitlink was an empty directory. This authenticates the archive contents through the signed commit. There is no separate publisher signature or attestation on the archive. The build checks the measured archive SHA-256 before extraction. All 12 previously reviewed fix commits are ancestors, including the generator use-after-free fix `9520aeb`, capture guards, parser and finalization fixes, and module-lifetime fixes. The prior residual risks still apply. [Signed commit](https://github.com/quickjs-ng/quickjs/commit/ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed) · [GitHub signing key](https://github.com/web-flow.gpg) · [Reviewed findings](JS_SECURITY_REVIEW.md#exact-pin-findings)

`build-quickjs-evaluator.sh` uses r28c Clang directly on `quickjs.c`, `dtoa.c`, `libregexp.c` and `libunicode.c`, the upstream core source list. It enables the standard source parser, builds PIC with hidden visibility, and links `libdownwind_quickjs.so` with an explicit export map, section garbage collection, 16 KB LOAD alignment, RELRO, immediate binding, a non-executable stack and stack protection. The ABI exposes the minimal runtime, source evaluation, result, error and callback primitives a later JNI shim needs. The build checks exact exports, prohibited host imports and ELF properties. The artifact contains the library, matching `quickjs.h`, build and ELF evidence, checksums, and MIT, Unicode and source notices. [Upstream build definition](https://github.com/quickjs-ng/quickjs/blob/ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed/CMakeLists.txt)

The CLI and `quickjs-libc.c` are excluded, so JavaScript has no CLI host modules, filesystem API, native module loader, binary input API or host workers. The unmodified core retains a private binary reader for three compiled-in built-ins (`Array.fromAsync`, `Iterator.zip` and `Iterator.zipKeyed`). The owner approved retaining this internal trusted-data path. The reader is absent from the dynamic exports, and JNI accepts only UTF-8 source. The core can access `/dev/urandom` internally as a random-seed fallback. [Pinned internal built-in path](https://github.com/quickjs-ng/quickjs/blob/ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed/quickjs.c#L9179) · [Random-seed implementation](https://github.com/quickjs-ng/quickjs/blob/ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed/cutils.h#L1955)

The new `quickjs-evaluator` selection runs independently on Ubuntu 24.04 with the workflow's existing read-only and concurrency settings, pinned Actions, a 30-minute timeout and three-day success and failure artifact retention. The build uses one compiler invocation and the existing 6 GiB free-space preflight. The evaluator tarball is `quickjs-evaluator-ba8db47-android-arm64-api29.tar.gz`. Existing FFmpeg, QuickJS CLI and OpenSSL jobs keep their own pins and outputs.

The preparation phase's local r28c static link check produced a 777,928-byte stripped ELF. Phase 1.2B.5D–E independently inspected the actual cloud library at 777,776 bytes, 152 bytes smaller. It is ELF64 AArch64 with SONAME `libdownwind_quickjs.so`, exactly the 20 exports from the checked-in map, and only Android `libc.so`, `libm.so` and `libdl.so` dependencies. It passed the 16 KB LOAD alignment, RELRO, immediate binding and non-executable stack checks. Each writable segment is non-executable.

## Cloud artifact verification

Run #5 on `main` at `3548a0286eb407679ca09ccbc9ca64784c1f29fd` completed the evaluator job. The authenticated job log reported both digests below. The outer ZIP contained one regular tarball and the local verifier matched all 20 manifest entries before extraction. The shipped header, build scripts, export map and MIT, Unicode and source notices matched the reviewed inputs. The cloud ELF is packaged from this verified artifact. [GitHub Actions run #5](https://github.com/xtditom/Downwind/actions/runs/47169818409)

| File | Bytes | SHA-256 |
| --- | ---: | --- |
| GitHub artifact ZIP | 403,097 | `e5ecc9bd3a3caf8f74424afb68873621bbb0f3396289474ad88ec9e45b9236c2` |
| Inner tar.gz | 402,879 | `2d657edfe4f24be012141b8eb003e084fae939cad6bb8526b2cca116dffef921` |
| Evaluator ELF | 777,776 | `bbb73f63e4f76c2f2b56db2a1b63c6d51bcc2a1766f6afc87378b31c52fca5bb` |
| Matching header | 69,066 | `51b2a94430c1f143e52273dbb11bffcd4de3932ec401859f8fe7d0c9cf9f26fc` |

## Offline integration contract

The debug prototype follows this design. Reproduction, measurements and live-test gates are recorded with the [integration evidence](QUICKJS_INTEGRATION.md).

1. Use one named, non-exported isolated service binding per job and one fresh QuickJS runtime and context. JNI exposes a single evaluation operation. The caller passes a protocol version, request ID, byte count and monotonic deadline, plus the read end of a job-scoped source pipe and the write end of a result pipe. Use Binder for control and status and pipes for the bounded payloads. Close duplicate ends after handoff. Keep all work off UI and Binder threads.
2. Validate the exact byte count and UTF-8, then evaluate in classic global source mode with a fixed diagnostic name. Configure limits before evaluation using `JS_SetMemoryLimit`, `JS_SetMaxStackSize` and `JS_SetInterruptHandler`. A prototype can start with ceilings of 8 MiB of source, 256 KiB of JSON output, 64 MiB of engine heap and 512 KiB of native stack. Calibrate time and memory with verified fixtures on target devices before production. The parent enforces its own deadline and output cap. A synchronous bounded string-only `console.log` captures the single EJS JSON result. No file handles, sockets, arbitrary paths, URL broker, user scripts, module loading or raw binary data enter the worker.
3. Return a matching request ID and explicit success, validation, size, timeout, cancellation, service-death or evaluation error. Verify JSON shape and depth in the parent. Drain output without waiting synchronously for service completion, close all pipe ends on every exit, ignore late data and verify worker termination before accepting another job. Never retry a live evaluation through the same-UID CLI.
4. Keep the pinned wheels intact. Adapt the `QuickJSJCP._run_js_runtime` execution seam to send already assembled UTF-8 source and return strict JSON with the provider's error semantics. Preserve upstream script source selection, version and hash checks, challenge assembly and response parsing. Supply the isolated runtime identity explicitly and keep plugin and remote component downloads disabled. [Pinned provider](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/jsc/_builtin/quickjs.py) · [Pinned EJS assembly and checks](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/jsc/_builtin/ejs.py)

## Acceptance gates

- **Cloud artifact.** Run #5 passed provenance, manifest, native ABI, alignment and hardening review as recorded above.
- **Offline integration after review.** Use only trusted fixtures. Verify JNI load in the named isolated service, normal EJS behavior, strict UTF-8 and JSON rejection, pipe backpressure and closure, heap, stack, input and output limits, timeout and process death, blocked private files and network, and fresh runtime after failure. Repeat the existing trusted CLI and engine suite. Measure binary, APK, installed size and worker memory. Exercise minSdk 29 and a real 16 KB environment before release. Live metadata and external JavaScript remain separately gated on the lifecycle findings and security review.
