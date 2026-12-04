# Offline evaluator workload diagnosis

Phase 1.2C.7 started from clean `main` at `a08a761`. The prior live run dispatched 2,866,721 bytes of assembled EJS source and received `SIGKILL` 2,126 ms after the isolated service armed its limits. Android recorded an unknown signal subreason and no crash entry. [Prior device evidence](NETWORK_COMPATIBILITY.md#single-live-result)

## Measurement and boundaries

The debug worker records stage entries and completions in Logcat tag `DownwindEvaluator`. Markers cover job entry, JNI load, hard-limit activation, pipe reads, UTF-8 validation, JNI copy, QuickJS runtime and context creation, evaluation, result encoding and output transfer. The parent records binding, source write and close, Binder death and pipe cleanup under `DownwindProbe`. Worker timestamps use monotonic elapsed time and cumulative process CPU. Native markers also record peak process RSS from `getrusage`; parent results keep the existing PSS samples. The pinned ABI exposes `JS_Eval` as one call, so native parsing, compilation and execution share one interval. The structured and EJS fixtures exercise differing work within that interval. Logs contain stage names, sizes and metrics without source or result contents.

Each job uses a fresh isolated process and runtime. The 8 MiB input limit, 256 KiB result limit, 64 MiB QuickJS heap, 512 KiB stack, 3-second process CPU cap, 6.5-second worker wall timer and parent deadlines are unchanged. A hard CPU limit, native wall timer, Android or kernel process management, or a native crash can terminate an active worker. Cancellation, parent deadlines, binding loss and caller teardown can end the job or cause Android to remove the service. The parent's Binder death timestamp distinguishes death reported before unbind from cleanup after unbind. A signal alone does not establish its sender or an out-of-memory condition. [Isolation and evaluator limits](QUICKJS_INTEGRATION.md#runtime-and-adapter)

Run **Run Isolated Engine Probe** in the installed debug app. The workload matrix compares comment-heavy transport fixtures with same-size scripts that compile and call harmless functions, create objects and arrays, and validate a deterministic sum. The EJS cases use the pinned provider and locally authored player code with sibling functions, objects and array transforms. They verify both existing challenge results and use the actual assembled byte count. No player code was fetched or reused from a live session.

## Source validation correction

The original worker strictly decoded the source into a character buffer and materialized a full `String` it immediately discarded. It also scanned for embedded NUL before the JNI shim copied the input and checked for NUL again. The first physical run measured 347–410 ms of process CPU across validation for the 1–4 MiB direct cases. The worker now uses the same reporting UTF-8 decoder with a reusable scratch buffer of at most 8,192 UTF-16 code units. It drains and flushes the decoder because Android deferred a truncated UTF-8 error in the new boundary fixture. JNI remains the final NUL check before the engine. The final run rejected malformed and truncated UTF-8 and accepted valid multibyte input across the decoder buffer boundary. For source of at least 256 KiB, a sample every 250 ms during native evaluation records process CPU and peak RSS, including when a native call cannot return its status. The worker interrupts the sampler when native evaluation returns.

## Infinix results

Tested December 4, 2026 on the Infinix X6837, ARM64, Android 13 / API 33, 4 KB pages. Direct fixtures checked their JSON result and each used a different worker. The table shows the final run. CPU is cumulative worker-process time at the last marker. An asterisk marks the last sample before an unfinished job. RSS is process-wide and includes Android, JNI and the engine.

| Workload | Source bytes | Result | Pipe read / UTF-8 wall ms | `JS_Eval` wall ms | Job wall ms | Process CPU ms | Peak RSS KiB |
| --- | ---: | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Small baseline | 157 | Correct | 0 / 1 | 0 | 337 | 532 | 126,292 |
| Transfer | 262,144 | Correct | 2 / 2 | 1 | 344 | 541 | 127,036 |
| Structured | 262,144 | Correct | 1 / 2 | 27 | 371 | 636 | 128,996 |
| Transfer | 1,048,576 | Correct | 3 / 4 | 3 | 353 | 555 | 128,508 |
| Structured | 1,048,576 | Correct | 4 / 4 | 107 | 447 | 765 | 141,964 |
| Transfer | 2,866,721 | Correct | 6 / 8 | 8 | 346 | 575 | 131,500 |
| Structured | 2,866,721 | Correct | 8 / 8 | 291 | 661 | 1,006 | 165,936 |
| Transfer | 4,194,304 | Correct | 9 / 11 | 12 | 365 | 608 | 134,608 |
| Structured | 4,194,304 | Correct | 11 / 11 | 432 | 832 | 1,159 | 184,848 |
| EJS, 6,097 helper functions | 1,048,576 | `WORKER_DIED` | 4 / 4 | 2,320 | 2,663 | 3,007 | 197,104 |
| EJS, 18,492 helper functions | 2,866,721 | `WORKER_DIED` | 9 / 8 | Unfinished | 2,671 | 2,943* | 189,856* |

Direct jobs took 257–285 ms to bind and 2–3 ms to initialize JNI. The source writer finished within 30 ms of starting, and runtime and context creation took around 1 ms or less. Output writes took 0–1 ms. Successful direct jobs completed bound-service and pipe teardown in 33–83 ms. For the 1–4 MiB direct cases the validation stage used 5–21 ms of process CPU after the correction, compared with 347–410 ms before it. The size-matched structured job's worker PSS went from 34,886/85,595 KiB to 35,114/71,790 KiB across the start/end samples. These are debug samples from one device.

## Termination diagnosis

The first telemetry run reproduced the failure at 1 MiB after source reading, UTF-8 validation, JNI copy and context creation. The final run reproduced it at both EJS sizes. For 1 MiB, `JS_Eval` returned after about 2.478 seconds of additional process CPU. The last worker marker was pipe closure at 3.007 seconds of process CPU. The parent received no result. For 2,866,721 bytes, the last marker was inside `JS_Eval`, at 2.943 seconds of CPU and about 93 ms before Binder death. Both workers died before unbind, about 2.37 seconds after arming. Android recorded `SIGNALED` with status 9 (`SIGKILL`) and an unknown subreason for both. The crash buffer contained neither PID.

The 3-second process CPU cap is the leading explanation for the offline kills. Roughly 0.49 seconds of process CPU had already been spent before arming. Successful direct evaluation of larger inputs and the stage traces rule out a pipe or byte-count failure for these two EJS jobs. The deaths preceded the 6.5-second wall guard and parent deadlines. The measurements do not identify the signal sender, an OOM event, the exact solver step within `JS_Eval`, or what killed the earlier live worker. The locally authored EJS fixtures approximate workload size and AST complexity. They do not establish a completion budget for the observed live input.

## Regressions and next approval

The installed **Run Isolated Engine Probe**, **Run Isolation Probe** and **Run Offline Metadata Probe** actions passed their existing regressions. These covered distinct UID/PID, denied private files and network sockets, strict input/output bounds, heap and stack ceilings, interrupts, hard CPU and wall kills, cancellation, late output, recovery, and isolated execution of the original N and signature challenge fixtures. The original trusted CLI comparison ran for the small local fixtures only, with no fallback for the workload failures. The final engine run recorded 44 distinct worker PIDs and 44 ActivityManager exit events. All 45 transactions that reached the cleanup report confirmed pipe closure, including one rejected before a worker PID was reported. Only the main app remained, and the cache was empty.

Offline Gradle assembly and the JVM smoke test passed. Only the local evaluator JNI file changed among the 86 packaged native binaries. The shim remained AArch64 with 16 KB LOAD alignment, RELRO, immediate binding and a non-executable stack. `liblog` supplies the new native markers. APK ZIP alignment passed. The final ARM64 debug APK measured 58,793,846 B, its installed directory 78,067 KiB and private app data 73,179 KiB. The installed digest and approval prompt verified the locked APK. The live flag stayed false throughout.

The evaluator is not ready for another live extraction. For separate approval, use an offline-only calibration with a 4-second process CPU ceiling for the synthetic EJS cases while retaining the 6.5-second wall guard and all memory, output, timeout and containment controls. The measurements put the 1 MiB result near 3.01 seconds and the size-matched job above a 2.94-second lower bound. One extra CPU second is a bounded calibration step, with a 33% higher worst-case CPU allowance per worker. It does not establish that either workload will complete at that ceiling. Measure completion, result size and peak memory before proposing a permanent budget or another live test. No resource limit changed in this milestone.
