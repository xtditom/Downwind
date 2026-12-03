# Debug isolated QuickJS and EJS integration

Phase 1.2B.5D–E starts at `3548a02`. The debug-only **Run Isolated Engine Probe** action exercises the publisher-verified yt-dlp 2026.11.23 and EJS 0.8.0 wheels and the verified QuickJS-NG cloud library. [Artifact verification](QUICKJS_EVALUATOR.md#cloud-artifact-verification) · [Python wheel verification](ENGINE_PROBE.md#package-inputs-and-security-review)

## Runtime and adapter

- The Python worker hands UTF-8 source to Kotlin through a scoped JNI callback. It releases the GIL while waiting for the evaluator. The client creates a named, non-exported isolated service per job, transfers two pipe ends with versioned Binder control, and writes source while draining the result. The isolated worker loads the evaluator JNI and cloud library. The two native libraries are installer-managed.
- The service checks the caller UID, version, request ID, deadline, byte count and source encoding. It accepts classic script source with one fresh QuickJS runtime and context per job. The only host callback is a one-shot, string-only `console.log`. The client verifies the reply, strict UTF-8, a JSON object with bounded nesting and unique keys, and the result byte count. No JavaScript file, filesystem or network broker, user binary input or native module loader enters this path.
- The client discards responses after the deadline or cancellation, closes both pipes and releases the binding. It requires Binder death and checks that the client's job pipe inodes disappeared before admitting another job. The worker independently arms a hard CPU limit and a POSIX wall timer. The client fails closed if teardown is unconfirmed.
- The debug Python adapter subclasses the pinned `QuickJSJCP` and supplies `runtime_info` and the narrow `_run_js_runtime` transport. Upstream selects and verifies the EJS scripts, assembles the challenge, parses the response and handles provider failures. The debug fixture supplies a locally written stand-in player to the existing provider. Its offline downloader rejects URL opens and disables plugins, remote components and runtime discovery. The old CLI runs independently for a trusted comparison after the isolated fixture succeeds.

| Limit | Debug setting |
| --- | --- |
| Source and JSON result | 8 MiB UTF-8 source, 256 KiB JSON result, depth at most 32 |
| QuickJS resources | 64 MiB engine heap, 512 KiB engine stack |
| Default job limits | 5 s bind limit, 7 s parent job budget after binding, 3 CPU seconds and 6.5 s worker wall timer |
| Lifecycle fixtures | 125 ms cooperative deadline, 1 CPU second, 700 ms native wall timer, or a delayed local response |

The engine heap limit covers QuickJS allocations. Process RSS also includes Android, JNI and pipe buffers. The native wall timer uses `CLOCK_MONOTONIC`, which excludes suspend. A compromise inside the worker could disarm it. The parent uses Android elapsed realtime and verifies worker death after the last binding is released. Android gives no portable upper bound for that teardown.

## Reproduce

Place `quickjs-evaluator-ba8db47-android-arm64-api29.zip` in `.native-work/downloads/` alongside the other pinned native inputs. Build with the [offline Gradle procedure](PYTHON_PROBE.md#build-and-run) and install the ARM64 debug APK over ADB on the authorized device. Open **Downwind Python Probe**. Run **Run Isolated Engine Probe** twice in one app process, with the seven existing actions between runs. Use Logcat tag `DownwindProbe` for evaluator and package results, `DownwindIsolation` for the existing lifecycle probe and the events buffer for isolated process start and death. Review APK and private-data sizes separately.

## Device verification

The offline Gradle debug build, one existing unit test and ADB installation passed. The 86 APK ELFs passed static ARM64 and 16 KB LOAD tests, and the APK passed `zipalign -c -P 16`. Manifest inspection confirmed minSdk 29, targetSdk 37 and a non-exported isolated evaluator service. The release merged manifest excludes the debug service, activity and INTERNET permission. Physical tests ran through the app's buttons via ADB on the Infinix X6837 (Android 13 / API 33, 4 KB pages) in main PID `13986`. Both isolated runs and the seven existing actions passed. The first run outlasted the initial 70-second host polling window. Its PASS was captured from Logcat after the poll ended and the remaining test actions continued in the same app process.

| Area | Result |
| --- | --- |
| EJS compatibility | The pinned provider verified local lib/core 0.8.0 and solved the locally written fixture through its ordinary bulk path. The N result was `fixture-xyz` and the signature was `dcba`. The earlier solver/arithmetic fixture still returned `function` and `42`. Both matched the independent trusted CLI run. A throwing fixture propagated a provider error and the next isolated solve succeeded. This exercised synchronous classic JavaScript within the existing 20 exports. |
| Containment | Worker PID and UID differed from the main process. Opening both synthetic app-private files and creating an AF_INET socket failed. JavaScript had no tested CLI, filesystem, worker, network or module globals. The service rejected malformed UTF-8, binary bytes with NUL, source above the byte ceiling, an incomplete payload and a trailing byte. |
| Result and pipe limits | The client rejected oversized output, a non-object result, duplicate keys, excessive nesting, duplicate result callbacks and a missing result. A 131,132-byte source and 200,011-byte result passed through the separate pipes. |
| Heap, stack and deadlines | A 32 MiB buffer succeeded and an 80 MiB buffer returned a bounded evaluation error under the 64 MiB heap limit. The pinned engine raises an uncatchable InternalError for OOM, which the transport surfaces as an evaluation error. A controlled recursive call reported stack overflow. A finite workload hit the cooperative deadline at 125 ms. |
| Death and recovery | The hard CPU limit and native wall timer killed their workers while the bindings were held. The named binding was released for normal completion, cancellation and a delayed job whose parent deadline expired. The parent confirmed Binder death, checked both pipe inodes, and recovered in a fresh worker. The existing isolation action separately delivered and discarded an intentionally late reply. |
| Existing regressions | Python subprocess, FFmpeg/FFprobe and offline processing, trusted QuickJS CLI, offline TLS, integrated engine and isolation passed. The fixed HTTPS checks returned HTTP 200 with TLS 1.3 on `www.python.org` and `pypi.org`, with certificate and hostname verification and the expected negative cases. |

ActivityManager recorded 60 distinct evaluator starts and all 60 process exits. The app confirmed Binder death and disappearance of both client pipe inodes for all 60 transactions. ADB found only the main process afterward, an empty cache and an empty crash buffer. The hard CPU workers (PIDs `24082`, `25644`) died 331 ms after arming, measured by the client. The hard wall workers (PIDs `24165`, `25752`) died after 744 and 739 ms. Zygote recorded SIGKILL for all four. The cancellation and parent-deadline cases released the binding and confirmed death within 58–83 ms of starting teardown.

| EJS input | Bytes in / out | Bind to armed | Evaluation |
| --- | ---: | ---: | ---: |
| Bundled solver plus arithmetic | 158,601 / 33 | 312–316 ms | 26 ms |
| Synthetic N and SIG bulk challenge | 159,451 / 4,131 | 323–334 ms | 34 ms |

During the EJS jobs, the main process sampled 231,445–239,386 KiB PSS. Workers sampled 35,607–36,125 KiB PSS at startup and 40,232–41,005 KiB after evaluation, with 121,012–122,232 KiB peak RSS. These are debug-device samples. The bind and evaluation measurements cover individual stages. ActivityManager wall timestamps spanned 284–6,835 ms per evaluator process, including 28 lifetimes above 5 s. The source of the additional time remains unresolved. Determine what delayed those exits and which limits ended them before relying on a live-test deadline.

| ARM64 debug measurement | Matched `3548a02` baseline | Evaluator build | Change |
| --- | ---: | ---: | ---: |
| APK file | 61,586,870 B | 61,587,414 B | +544 B |
| Compressed ZIP entry data | 57,506,063 B | 57,977,804 B | +471,741 B |
| Installed package directory | 80,015 KiB | 80,791 KiB | +776 KiB |
| Private app data after probes | 73,107 KiB | 73,115 KiB | +8 KiB |

The ZIP central directory starts at the same offset in both APKs. Its extra 544 bytes explain the measured APK file delta, while compressed entry totals show the extra payload. The installed evaluator and its JNI shim are 777,776 B and 9,304 B. The Python JNI bridge is 10,216 B, up from 7,664 B. The other 83 packaged ELFs match the baseline by digest.

## Controlled live metadata gate

The API 33 offline gate passed. Owner approval remains required before any external player JavaScript. Before the controlled run, characterize end-to-end bounds, explicitly accept the residual upstream and native-process risks for the tested device, and review how the live downloader selects this adapter, how requests stay within an approved allowlist, and how metadata-only mode disables media downloads, credentials, plugins and remote EJS components. Exercise one owner-authorized public video on the verified device. Check actual endpoints, normal TLS verification, the isolated runtime identity, bounded completion or explicit failure, worker death and cleanup. Stop on an unexpected endpoint, permission, worker capability or runtime fallback.

Public distribution has a separate gate, including API 29 and real 16 KB runtime tests, release build verification, a current upstream security review and an approved update or disable path. [Security gates](JS_SECURITY_REVIEW.md#approval-and-test-gates)
