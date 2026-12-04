# Evaluator allocation diagnosis and resource budget

Phase 1.2C.10 started from clean `main` at `490c9e2`. The [previous optimization](EVALUATOR_OPTIMIZATION.md) established compact 119-byte challenge output and a larger synthetic failure that threw `null` before encoding. This milestone tests only the existing locally authored fixtures. The live flag stays false.

## Measurement and build

Starting with Phase 1.2D.1, request the allocation-instrumented debug build with `-PdownwindEvaluatorDiagnostics=true`. Ordinary debug builds use the verified cloud library and a matching JNI shim. [Build separation](CORE_TRANSFER_FOUNDATION.md#build-and-verification)

The debug build uses NDK r28c to compile the same authenticated QuickJS-NG source revision `ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed` for Android ARM64 API 29. The task verifies the saved archive SHA-256 `3d5a8705df6a2b1b5ba93641711682872570c3722c210f99e4f68979f3f9dadf` before applying the checked-in local diagnostic patch. Place the previously verified source archive at `.native-work/inputs/quickjs-ng-ba8db47.tar.gz` for offline builds. The original verified cloud artifact still supplies the matching headers and license notices. The cloud build and its export map are unchanged. The local map adds one read-only `Downwind_GetAllocationStats` export to the existing 20 functions. [Source provenance](QUICKJS_EVALUATOR.md#source-and-build)

The patch tracks current and peak bytes in QuickJS's existing `malloc_state` and counts ceiling and underlying arena allocation failures at `malloc`, `calloc` and `realloc`. On the first rejection it records the cause, current account, requested bytes and any realloc credit. JNI reads snapshots at runtime setup, `JS_Eval` entry, during evaluation on the owning thread, immediately after `JS_Eval` and before runtime teardown. Post-exception diagnostic allocations can therefore be distinguished from failures inside evaluation. No addresses, source, allocation contents or exception text are recorded. This accounting targets the engine allocation ceiling. RSS and PSS are whole-process measurements. Allocator rounding can raise the recorded peak slightly above the nominal ceiling after a request passes the existing limit check.

## Baseline gate at 4 CPU seconds and 64 MiB

Both runs of the 2,866,721-byte EJS fixture hit the ceiling during `JS_Eval`, before the sanitized exception diagnostic. The first rejection was a 48-byte realloc with 32 bytes credited against the existing allocation. Current and peak were 67,108,859 bytes, five bytes below the configured 67,108,864-byte ceiling. The engine recorded four ceiling rejections and zero underlying arena failures before returning `exception_unknown_null`. This directly identifies limit rejection in the benign fixture. It does not diagnose the earlier live worker. This activated the approved 96 MiB test at the same 4-second CPU ceiling.

## CPU gate at 4 CPU seconds and 96 MiB

The larger EJS fixture passed the previous failure point. Its last engine sample recorded 79,517,091 B current, 79,517,699 B peak, and zero ceiling rejections or allocator failures. It received `SIGKILL` before unbind and before either wall deadline, with a last process sample of 3,979 ms CPU and 216,456 KiB peak RSS. The worker died roughly 70 ms after that CPU sample and 3,353 ms after arming, closely matching the deliberate 4-second CPU fixture. Android did not name the signal sender. This evidence activated the approved 5-second CPU comparison at the same heap limit.

## Last authorized profile and comparison

Both 5-second, 96 MiB runs reached a second allocation ceiling during evaluation. The first rejection was a 32-byte allocation with no credit at 100,663,283 bytes, 13 bytes below the limit. There were four limit rejections and zero underlying allocator failures per run. Both returned `exception_unknown_null` before result encoding. They still had 172–225 ms of process CPU and 2,363–2,408 ms on the independent wall timer when reporting the failure. No higher profile was tested.

Times are in milliseconds. Arm CPU includes process startup. Last CPU is cumulative through the result marker or the final sample. Engine current and peak are bytes at `JS_Eval` return, or the last sample for the killed worker. `JS_Eval` CPU includes any process activity during the call. RSS and end PSS are KiB. The killed worker has no end PSS or completed evaluation interval.

| CPU / heap | Workload, input bytes | Outcome and result bytes | Engine current / peak B | Arm / last CPU | `JS_Eval` CPU / wall | Job wall | Peak RSS / end PSS |
| --- | --- | --- | --- | --- | --- | ---: | --- |
| All five runs | Small EJS, 159,452 | 5/5 correct, 119 B | 1,236,679 / 1,589,360 | 488–511 / 600–623 | 62–63 / 31–32 | 353–416 | 126,280–129,664 / 39,751–40,787 |
| All five runs | Structured, 2,866,721 | 5/5 correct, 17 B | 98,952 / 26,566,663 | 486–494 / 1,011–1,049 | 452–486 / 293–295 | 646–675 | 164,756–168,660 / 73,865–75,757 |
| 4 s / 64 MiB | EJS, 1,048,576 | 2/2 correct, 119 B | 1,307,007 / 47,005,955 | 515–531 / 3,086–3,090 | 2,493–2,515 / 2,352–2,360 | 2,775–2,792 | 190,804–191,064 / 102,114–102,518 |
| 4 s / 64 MiB | EJS, 2,866,721 | 0/2, heap rejection | 1,348,591 / 67,108,859 | 511–517 / 3,429–3,455 | 2,828–2,872 / 2,685–2,717 | 3,098–3,149 | 197,284–199,452 / 103,560–105,625 |
| 4 s / 96 MiB | EJS, 1,048,576 | 1/1 correct, 119 B | 1,307,007 / 47,005,955 | 545 / 3,159 | 2,540 / 2,357 | 2,844 | 192,188 / 102,238 |
| 4 s / 96 MiB | EJS, 2,866,721 | 0/1, `SIGKILL` | 79,517,091 / 79,517,699 sampled | 520 / 3,979 sampled | Unfinished | 3,706 | 216,456 sampled / unavailable |
| 5 s / 96 MiB | EJS, 1,048,576 | 2/2 correct, 119 B | 1,307,007 / 47,005,955 | 518–527 / 3,077–3,105 | 2,500–2,517 / 2,343–2,360 | 2,773–2,806 | 188,816–190,184 / 101,244–101,379 |
| 5 s / 96 MiB | EJS, 2,866,721 | 0/2, heap rejection | 1,454,183 / 100,663,283 | 521–522 / 4,775–4,828 | 4,177–4,227 / 4,044–4,090 | 4,521–4,545 | 229,556–232,500 / 136,894–138,489 |

Successful EJS rows passed both expected N and signature results. Failed EJS rows delivered zero bytes. At 4 seconds and 64 MiB, the 1 MiB fixture sent its result with 4,104–4,112 ms remaining on the independent wall timer. At 5 seconds and 96 MiB, the larger fixture's apparent 13 bytes of engine headroom did not cover its next 32-byte request. No separate implementation defect was demonstrated by these runs.

## Regression and restoration evidence

The five calibration runs and the final locked run used the installed debug app through ADB UI automation. In each calibration run, the evaluator passed the source, output and stack bounds, explicit heap rejection, hard CPU and independent wall termination, cancellation, deadlines and recovery checks. All 250 calibration transactions reported worker teardown and closed pipes. Android exit records matched all 245 jobs that acquired a worker PID. One input per run was rejected before binding. The small EJS probe, compact result verification and fixed-fixture CLI comparison passed. The CLI was used only as a fixture reference.

The original 3-second CPU and 64 MiB heap configuration was restored. On the installed locked APK, the evaluator suite passed, including 50 transactions with worker teardown and pipe closure. Both large EJS fixtures again died near the CPU ceiling. The separate isolation probe verified private and cache file denial, IP socket denial, cancellation, late-result rejection and fresh-worker recovery. Offline metadata, policy and format projection checks passed. After the approval gate check, the app displayed `LOCKED | owner approval required`, only its main process remained and its cache was empty. Live extraction stayed disabled throughout.

The offline Gradle debug build and JVM test (1 passed) succeeded. The stripped diagnostic core passed AArch64, SONAME, dependency, export, import, RELRO, BIND_NOW, non-executable stack and 16 KB ELF alignment checks. Its SHA-256 was `4dc950a2aaead5e375b03bbe67df2953f6da62ee0994d6c178cf36789c6150d3`. Only the evaluator core and JNI shim changed among 86 packaged native files. Static APK alignment passed for each profile. The locked ARM64 debug APK was 58,575,510 B (SHA-256 `ed8b73f2d24d70c98d06cc997ca18da89613fca6fa5ae98fe2544663be204885` both locally and on-device), with a 77,855 KiB installed directory and 73,183 KiB of private app data. The temporary 4 s / 64 MiB APK was 58,799,146 B with a 78,075 KiB installed directory. The temporary 4 s and 5 s / 96 MiB APKs were each 58,575,758 B with a 77,855 KiB installed directory. Temporary APKs were removed after restoring the lock. API 29, real 16 KB and release builds remain unverified for this change.

## Budget decision

Keep the permanent 3-second process CPU ceiling, 64 MiB heap, 512 KiB stack, 6.5-second independent wall timer and existing parent, pipe and output bounds. No tested configuration completes both workloads. The 4-second, 64 MiB profile is the smallest tested configuration that reliably completes the 1 MiB fixture. It leaves about 19.17 MiB of engine-accounted headroom and about 0.91 seconds of process CPU at completion on this device. Those margins apply to the local fixture. The larger workload's sample at 4 seconds and failure at 5 seconds cannot establish a completion budget.

Each run used an ARM64 Infinix X6837 at Android 13 / API 33 with 4 KB pages. Slower CPUs may take more process time and hit the independent wall guard sooner. Higher engine memory allowances also raise the potential pressure from one worker alongside the main app. Peak RSS, end PSS and main-process telemetry were sampled at different stages and do not establish the concurrent memory total. A larger synthetic run still cannot establish live-player compatibility or low-memory Android behavior.

| Approach for owner review | Trade-off |
| --- | --- |
| Profile and reduce EJS preprocessing allocations in the same isolated evaluator | Start here. The pinned solver parses and generates source even with optional output disabled. Measure specific parser and generator stages on several locally authored player shapes and look for avoidable intermediate data. A narrow upstream-supported change would keep the same worker, deployment size and result verification. Solver divergence would add maintenance and challenge-compatibility risk. |
| Separate preprocessing from solving with a bounded intermediate representation | A second isolated phase could permit earlier reclamation of parse state if measurements show overlap between phases. It adds serialization, a second process startup and validation of intermediate data. It needs an explicit size/deadline contract and still fails if preprocessing alone exceeds the budget. |
| Evaluate another runtime in the existing OS isolation model | A different engine could improve parser throughput. Termux success does not establish equivalent Android isolation, APK cost, supported-device memory use or termination. A runtime port and pinned rebuild/upgrade path would increase maintenance and require separate approval. [Runtime trade-offs](JS_SECURITY_REVIEW.md#runtime-options) |

The evaluator is not ready for another controlled live extraction. Prioritize stage-level profiling of the pinned EJS preprocessing path. Keep the approved ceilings and the live lock pending evidence of repeatable completion with headroom.
