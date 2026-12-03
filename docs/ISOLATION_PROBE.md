# Android isolated-service feasibility

Phase 1.2B.5B starts from `f33f342` on `main`. This debug-only probe uses a small C JNI library built by the existing NDK r28c preparation task. The non-exported `IsolationProbeService` uses `android:isolatedProcess="true"`. The app calls it from a worker, and the service runs one job on its own worker while its control looper remains available. The service loads the diagnostic JNI library itself. No engine runs in the isolated service.

## IPC and boundary

The private Messenger protocol uses fixed diagnostic commands, request IDs and a 1,024-byte UTF-8 payload limit in each direction. It checks caller UID, operation, payload size and command-specific arguments. The app creates randomized synthetic files under its own `files` and `cache` directories and verifies their contents. The service derives only those two names from a strictly validated token and checks `open` and `read` with JNI. It reports native errno values without sending the file contents or paths back. No arbitrary filesystem or network operation is exposed.

The app confirms its debug INTERNET permission and opens an actual IPv4 loopback listener. The same app process connects and accepts a local connection as a positive control. The isolated service checks its own permission, attempts to create IPv4 TCP, IPv6 TCP and IPv4 UDP sockets, and tries only the fixed loopback peer if IPv4 socket creation succeeds. An `AF_UNIX` socket pair is a separate local IPC control. The probe distinguishes direct `EACCES` or `EPERM` from hidden app data. The visibility test requires matching hashes of the two exact paths, readable main-process fixtures before and after the check, and `ENOENT` for the worker's lookup of the entire app-data directory and both files. It reports mount namespace IDs if readable. No public host is involved in these isolation checks. [Android isolated services](https://developer.android.com/guide/topics/manifest/service-element#isolated) · [Android application sandbox](https://source.android.com/docs/security/app-sandbox) · [AOSP app-data isolation](https://android.googlesource.com/platform/frameworks/base/+/31b731c2de27/core/jni/com_android_internal_os_Zygote.cpp)

## Deadlines and recovery

The client holds a 125 ms deadline for a deliberately delayed reply, retires the request ID and verifies that its later response is discarded. A separate case cancels fixed JNI sleep by sending a termination command to the service control looper. Another worker installs and reads back a one-second hard `RLIMIT_CPU` and enters a synthetic loop with a five-second wall-clock guard. Its expected termination is kernel-driven, without a client cancellation. The client requires Binder death and `onServiceDisconnected` before reporting worker termination. It then binds a fresh worker and verifies recovery. Local fixture files, sockets, bindings, death registrations and callback threads are cleaned up. [Binder death callbacks](https://developer.android.com/reference/android/os/IBinder#linkToDeath(android.os.IBinder.DeathRecipient,%20int)) · [Linux process resource limits](https://man7.org/linux/man-pages/man2/getrlimit.2.html)

## Future evaluator and limits

The small Messenger protocol is suitable for control messages. Larger bounded UTF-8 input and structured output should travel through job-scoped pipes with Binder passing only the necessary ends. The parent should cap input and result sizes, close pipe ends on every exit, reject output past a deadline and validate any structured result. Preserve a fresh QuickJS runtime per job with explicit heap and stack limits, a bounded output helper and no filesystem, socket or URL broker. An interrupt deadline is useful for cooperative evaluation. Keep independent termination and OS resource verification as separate tests. The app-level deadline rejects results, and the CPU limit bounds CPU time. A CPU limit may leave a sleeping worker alive. The control-looper cancellation test does not prove termination if the entire isolated process, including its control path, is wedged or compromised. Confirm wall-time enforcement for that case before exposing untrusted source. [Binder buffer limits](https://developer.android.com/reference/android/os/TransactionTooLargeException) · [QuickJS runtime limits](https://quickjs-ng.github.io/quickjs/developer-guide/intro/)

## Reproduce

Use the existing [offline Gradle debug build](PYTHON_PROBE.md#build-and-run) and [verified input layout](ENGINE_PROBE.md#reproduce). Install with `adb -d install -r app/build/outputs/apk/debug/app-debug.apk`, open **Downwind Python Probe**, tap **Run Isolation Probe**, run the six existing probes, then run the isolation probe again in the same app process. Filter Logcat on `DownwindIsolation` for the isolation evidence and `DownwindProbe` for the engine probes. Compare worker PIDs from the report to `adb -d shell ps -A` after completion. The PSS readings come from `Debug.getPss()` in each process. Bind time runs through the connection callback and death registration. The echo round trip includes request dispatch and reply processing.

## Build and static verification

The offline debug build and ADB installation succeeded on the Infinix X6837. The APK is 61,586,870 bytes against the 61,586,780-byte baseline (+90 bytes). The combined APK delta includes compression and packaging variation. The new packaged JNI ELF is 6,576 bytes, depends on Android `libc.so` and `libdl.so` and has 16 KB LOAD alignment, RELRO, immediate binding and a non-executable stack. The other 83 native files matched the prior checkpoint byte for byte. All 84 ELFs and ZIP alignment passed static checks. The packaged manifest confirms minSdk 29, targetSdk 37, debug INTERNET permission and the non-exported isolated service. The production manifest and Gradle configuration are unchanged.

## Physical-device results

On December 3, 2026, the Infinix X6837 ran Android 13 (API 33), `arm64-v8a`, with 4 KB pages. ADB drove the normal app buttons. Both isolation runs passed in app PID 9003, UID 10233. JNI loaded and completed work in a distinct worker process each time.

| Run and worker purpose | PID | UID | Bind latency | Worker PSS | Outcome |
| --- | ---: | ---: | ---: | ---: | --- |
| 1 · Boundary and IPC | 19643 | 99270 | 347 ms | 35,915 KiB | Cancellation and disconnection in 23 ms |
| 1 · Kernel CPU limit | 19672 | 99271 | 273 ms | 35,773 KiB | Terminated 292 ms after the limit acknowledgment |
| 1 · Recovery | 19714 | 99272 | 269 ms | 35,895 KiB | Fresh worker replied and terminated |
| 2 · Boundary and IPC | 20000 | 99273 | 282 ms | 35,899 KiB | Cancellation and disconnection in 22 ms |
| 2 · Kernel CPU limit | 20030 | 99274 | 265 ms | 36,006 KiB | Terminated 336 ms after the limit acknowledgment |
| 2 · Recovery | 20060 | 99275 | 265 ms | 36,073 KiB | Fresh worker replied and terminated |

- **Private files.** The main process read both fixtures before and after the check. Hashes of the worker's exact paths matched. The worker saw `ENOENT` (`2`) for the app-data root and both files. The processes reported different mount namespaces (`4026534770` and `4026534787`). The first diagnostic attempt recognized only direct permission errors. The final test verified the hidden-directory case using exact-path and namespace controls.
- **Network.** The main process accepted its loopback connection. The isolated UID lacked INTERNET permission and socket creation returned `EACCES` (`13`) for IPv4 TCP, IPv6 TCP and IPv4 UDP. The worker could not attempt a loopback connection because it could not create the IPv4 socket. A local Unix socket pair succeeded.
- **IPC.** The 1,024-byte echo took 5.603 ms and 2.927 ms. Oversized input and output, an unknown command and a malformed fixture token were rejected in both runs. Overlapping work was rejected. The 125 ms deadline expired and the late reply was discarded. The controlled failure was followed by a successful request in the same worker.
- **Termination and cleanup.** Binder death and disconnection agreed on all six exits. ActivityManager recorded all six deaths and Zygote reported signal 9, including the CPU-bound workers for which the client sent no stop command. The one-second limit counts cumulative process CPU, including startup, and the table records wall time after acknowledgment. ADB found no surviving isolated worker, reply thread or synthetic fixture after the second run. Native file and socket handles, the main loopback pair and listener, and Binder bindings were closed through their lifecycle paths.
- **Regression.** Python subprocess handling, FFmpeg/FFprobe and offline media, trusted local QuickJS, offline TLS, controlled HTTPS and the integrated yt-dlp/EJS engine probe all passed between isolation runs. Logcat showed the existing `libmagtsync.so` startup warning and no unexpected engine load failure.

Main-process PSS samples were 159,179–162,021 KiB before the engine regressions and 225,210–242,442 KiB afterward. Worker measurements are snapshots taken during JNI initialization checks, not peak memory or QuickJS estimates. The installed package directory measured 80,015 KiB (+8 KiB), and private app data measured 73,107 KiB (unchanged).

**Phase 1.2B.5B verdict:** the debug isolation architecture was feasible on the tested device. API 29 runtime, a real 16 KB environment, hard wall-clock termination of an unresponsive service, pipe transport and evaluator-level limits remained open at that checkpoint.

## Phase 1.2B.5C wall-clock follow-up

On the same Infinix X6837 (API 33, 4 KB), two runs in main PID `4976` tested a four-second native sleep on the **service control looper**. Each named isolated instance acknowledged the stall, then failed to answer a separate bounded echo within 125 ms. The original worker-thread cancellation and CPU-limit cases still passed.

| Mechanism | Worker PIDs | Observed termination |
| --- | --- | --- |
| Last named binding released | `10990`, `11482` | Binder death after 23 and 27 ms. ActivityManager logged `isolated not needed` and Zygote recorded signal 9 before the native guard. The process never handled a stop command. |
| One-second monotonic POSIX timer | `11012`, `11504` | With the binding still held, Binder death and disconnection arrived after 1,020 and 1,038 ms from the arm acknowledgment. Zygote recorded signal 9. The client sent no cancellation. |

Both results use independent process-death evidence. Next, use one named binding per evaluator job and release the last connection at the parent deadline, observing death before admitting another job. Android documents separate instances through `bindIsolatedService`, with no cross-version teardown deadline guarantee. Keep the POSIX timer as a secondary limit for hangs. The timer is armed by the worker, so a native compromise could disarm it. `CLOCK_MONOTONIC` excludes suspend time. Neither test proves hostile native containment or deadline behavior on API 29, newer Android versions or a 16 KB device. The API 33 result clears the benign blocked-control feasibility question. Keep cross-device and evaluator-specific termination checks as gates for externally sourced input. [Named isolated bindings](https://developer.android.com/reference/android/content/Context#bindIsolatedService(android.content.Intent,%20int,%20java.lang.String,%20java.util.concurrent.Executor,%20android.content.ServiceConnection)) · [POSIX timers](https://man7.org/linux/man-pages/man2/timer_create.2.html)

All six existing probes passed between the two runs. ADB found no remaining isolated service afterward. The updated debug APK still measured 61,586,870 bytes, with an installed directory of 80,015 KiB and private data of 73,107 KiB. Only the diagnostic JNI changed among the 84 native files, which passed static alignment verification. The candidate evaluator is outside this APK. [Evaluator preparation](QUICKJS_EVALUATOR.md)
