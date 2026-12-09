# Isolated evaluator wall-time lifecycle diagnosis

Phase 1.2E.7.1 started from clean `main` and `origin/main` at `cfc256ba7ce8459d280f75d90be88ec5a84a12c6`. All six foreground wall controls passed. The original delay did not recur in that phase and the larger fixture comparison stayed gated. The paired replay below reproduced the delay and identified caller freezing.

## Original failure and lifecycle review

In Phase 1.2E.7, ActivityManager logged the V8 wall-control worker's death 6.519 s after its 6.5 s guard was armed. The parent observed Binder death roughly 20 s after the system event. It returned `TIMEOUT` after 26.890 s and confirmed both pipes closed. This shows a late app-side result despite timely system-observed worker death. The retained trace lacks the per-thread markers required to place the delay. [Original device evidence](V8_DEVICE_QUALIFICATION.md)

Both runtimes use the same evaluator client and service. Evaluation is synchronous on the calling thread. Normal app calls run on the dedicated Python worker, and this test called from the instrumentation runner. The path uses no coroutine dispatcher. Android's main looper handles service connection, Binder pool threads deliver death, a `HandlerThread` receives Messenger replies, and two executor threads own source and result pipe I/O. The client first binds for up to 5 s, then sets a job deadline of 7 s from the connected Binder, bounded by the enclosing operation. Its wait loop polls at most every 25 ms. On completion, deadline or cancellation, it stops accepting replies, unbinds, requires Binder death, closes and drains the pipes, and only then returns and releases job admission. Death and pipe-drain waits occur after the result decision. An unconfirmed retirement blocks further jobs. [Binder death callback](https://developer.android.com/reference/android/os/IBinder.DeathRecipient)

## Foreground reproduction

The same Infinix X6837 ran Android 13 / API 33, `arm64-v8a`, with 4,096-byte pages. The test launched `MainActivity` with its window kept awake, confirmed it was resumed and focused, and logged the screen interactive, keyguard unlocked and process importance `100`. A main-looper heartbeat ran every 500 ms. The longest observed interval was 504 ms, and the difference between elapsed time and uptime varied by at most 1 ms. This measures the conditions of the new trials only. [Android elapsed and uptime clocks](https://developer.android.com/reference/android/os/SystemClock)

The test used GitHub build #9, Node 24.23.0 and V8 13.6.233.17. Its packaged `libnode.so` and the V8 JNI bridge matched the preceding on-device binaries byte-for-byte. Each fixed fixture finished before the worker waited for its existing 6.5 s wall guard. The V8 worker kept its 5 s CPU cap and the QuickJS control kept its ordinary 3 s CPU cap. The comparator applies the same waiting condition and wall guard to QuickJS while preserving its existing resource profile. Only Downwind diagnostic messages and Downwind's process events were collected.

Markers use `elapsedRealtime()` for ordering. PID-matched ActivityManager events are expressed on the same timeline by mapping their log epoch to the adjacent worker marker's paired epoch and elapsed clocks. The system event is an observation of death with millisecond precision. A Binder marker can therefore precede that log event by a millisecond or two.

### Six wall attempts

Times in milliseconds from each parent job's creation. The deadline column is the scheduled expiration after bind. Binder entry and callback completion had the same elapsed timestamp in all six attempts.

| Attempt | Bind connected | Worker admitted | Guard armed | Fixture done | System death | Binder callback | Result pipe closed | Parent decision | Cleanup done | Returned | Deadline |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| V8 1 | 430 | 454 | 460 | 528 | 7,003 | 7,002 | 7,001 | 7,008 | 7,036 | 7,072 | 7,430 |
| QuickJS 1 | 308 | 316 | 321 | 332 | 6,860 | 6,859 | 6,859 | 6,872 | 6,899 | 6,929 | 7,308 |
| V8 2 | 306 | 325 | 333 | 404 | 6,875 | 6,875 | 6,874 | 6,899 | 6,908 | 6,929 | 7,306 |
| QuickJS 2 | 298 | 307 | 315 | 329 | 6,855 | 6,854 | 6,854 | 6,868 | 6,881 | 6,911 | 7,299 |
| V8 3 | 309 | 329 | 337 | 405 | 6,885 | 6,885 | 6,884 | 6,888 | 6,914 | 6,941 | 7,310 |
| QuickJS 3 | 290 | 298 | 308 | 321 | 6,838 | 6,836 | 6,835 | 6,840 | 6,858 | 6,886 | 7,290 |

All six workers died before the client unbound and all six calls returned `WORKER_DIED` with an empty result, 358–404 ms before the job deadline. The source writer closed 291–434 ms after creation. The instrumentation runner processed death 3–24 ms after Binder callback entry. No recorded timed poll exceeded 100 ms. At entry to retirement a competing request returned `BUSY`. Cleanup confirmed death and both pipe closures before return. Every following job used a different PID and returned `42`.

### Deadline, cancellation and regression controls

- With an intentionally delayed fixture and a 450 ms job budget, V8 chose `TIMEOUT` 1 ms after the scheduled deadline and QuickJS chose it at the deadline. They returned 53 ms and 41 ms after the deadline once retirement and pipe closure were confirmed. These runs distinguish the response cutoff from synchronous cleanup. The worker never delivered either withheld result. Separately, the V8 test recorded an injected wrong request ID being discarded and accepted only the matching `42` result. Delivery of a late reply with the correct ID was not observed.
- Cancellation returned `CANCELLED` with no output on both engines. Both CPU controls and the existing 700 ms QuickJS wall control exited before unbinding, with death and pipe closure confirmed. Both evaluators then returned `42` in fresh workers.
- The prior V8 startup test, both foreground instrumentation tests and all eight offline JVM tests passed. No larger fixture was run.

## Decision and restoration

The new traces locate the decision, Binder callback, unbind and cleanup in passing runs. They show no comparable delay in either runtime under focused foreground conditions. The foreground state and request sequence differ from the original instrumented run. The evidence does not establish whether the original delay came from scheduling, Binder delivery or another part of the app path. `TIMEOUT` selection precedes synchronous retirement by design, which accounts for the short controlled overruns. It does not account for the earlier 20 s without a Binder callback.

Changes are limited to [client tracing](../app/src/debug/java/me/ditom/downwind/probe/IsolatedEvaluator.kt), [service tracing and the trusted QuickJS comparator](../app/src/debug/java/me/ditom/downwind/probe/IsolatedEvaluatorService.kt), a [clock marker](../app/src/debug/java/me/ditom/downwind/probe/EvaluatorLifecycleTrace.kt), [foreground tests](../app/src/androidTest/java/me/ditom/downwind/EvaluatorWallTimeDeviceTest.kt) and documentation. No correction to timeouts, admissions, cleanup, JNI or native guards was made without a reproduced defect.

The offline ordinary debug APK built successfully at 58,845,057 B with 19 native entries and no V8 libraries or fixture assets. The 99,903,873 B diagnostic APK had 21 native entries and its V8 assets matched the previous experiment. Both passed static 16 KB ZIP alignment. ADB restored the exact original ordinary app and test APKs and verified both SHA-256 digests. The original app digest remains `c3f9cb4fe7abed11d5b2d96c6a5e101f8e4fc1b27ce1cbc323daa96cd555d810`. All 11 offline Android regressions passed. The restored app's existing **Run Isolated Engine Probe** also passed its QuickJS-NG lifecycle, known-answer EJS and recovery checks. The two pre-existing Downwind exports retained their hashes. No app data was cleared. Live approval remained false. Actual API 29 and 16 KB operation remain untested.

```powershell
./gradlew.bat --no-daemon --offline -PdownwindV8DeviceProbe=true :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest
adb shell am instrument -w -r -e class me.ditom.downwind.EvaluatorWallTimeDeviceTest#foregroundWall me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r -e class me.ditom.downwind.EvaluatorWallTimeDeviceTest#foregroundTimeoutAndCancellation me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner
```

## Phase 1.2E.7.2 paired replay

The paired replay started from clean `main` and `origin/main` at `385193f1c556ae980d790acfdd501dbc864be06b`. All trials used the same authorized Infinix, diagnostic APK, native binaries, fixtures, guards and trace hooks. The V8 runs used the original ordered admission, resource, stale response, delay, CPU and recovery controls before entering the wall wait. The QuickJS comparator used its fixed wall fixture and immediate recovery in both conditions. Every trial started from the launcher. The foreground condition then launched the focused test activity, and the instrumentation-only condition kept the app without a resumed, started or paused activity. A temporary USB keep-awake setting held the device awake in both conditions.

The test used app importance and activity state to verify the conditions. The instrumented foreground caller reported importance `100` and window focus. The instrumentation-only caller reported importance `125` with no visible Downwind activity. Both reported an interactive screen and unlocked keyguard. Timing uses the same marker and clock mapping described above. Parent thread, main-looper heartbeat, Binder pool, reply looper and pipe executor markers provide separate observations. A read-only shell sampler collected only the Downwind process's cgroup membership, freezer state and main-thread scheduling counters during the latter part of the replay.

| Engine | Caller | Deadline met | Guard armed to system death | System death to Binder entry | Return relative to job deadline |
| --- | --- | ---: | ---: | ---: | ---: |
| V8 | Focused foreground | 3/3 | 6,542–6,547 ms | −2 to 0 ms | 357–376 ms early |
| V8 | Instrumentation only | 0/3 | 6,534–6,548 ms | 20,011–20,015 ms | 19,614–19,626 ms late |
| QuickJS-NG | Focused foreground | 3/3 | 6,514–6,544 ms | −1 to 0 ms | 369–388 ms early |
| QuickJS-NG | Instrumentation only | 0/3 | 6,514–6,541 ms | 20,008–20,015 ms | 19,584–19,594 ms late |

All twelve controls completed. Every focused run returned `WORKER_DIED`. Every instrumentation-only run returned `TIMEOUT`. Every worker died before the caller unbound. Both runtimes confirmed death, closed both pipes and returned `42` in a fresh worker after every attempt. A competing admission during retirement was rejected as `BUSY`. The guard remained effective when the parent could not observe its deadline on time.

### Event timeline

All offsets are milliseconds from the wall job's creation. The starting elapsed timestamp is included for each attempt. Bind marks service connection. Binder marks callback entry and completion.

| Trial | Engine and caller | Start elapsed | Bind | Admitted | Armed | Fixture done | System death | Binder entry / exit |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 01 | V8 instrumentation | 493261386 | 301 | 320 | 329 | 398 | 6865 | 26876 / 26876 |
| 02 | V8 foreground | 493302491 | 307 | 326 | 333 | 401 | 6879 | 6879 / 6879 |
| 03 | QuickJS foreground | 493312507 | 381 | 396 | 402 | 429 | 6946 | 6945 / 6945 |
| 04 | QuickJS instrumentation | 493322050 | 285 | 295 | 302 | 320 | 6843 | 26851 / 26851 |
| 05 | V8 foreground | 493362710 | 312 | 331 | 340 | 410 | 6887 | 6885 / 6886 |
| 06 | V8 instrumentation | 493383025 | 291 | 310 | 319 | 389 | 6853 | 26865 / 26865 |
| 07 | QuickJS instrumentation | 493411955 | 283 | 292 | 300 | 318 | 6826 | 26839 / 26839 |
| 08 | QuickJS foreground | 493441372 | 399 | 422 | 431 | 453 | 6945 | 6945 / 6945 |
| 09 | V8 instrumentation | 493461407 | 311 | 330 | 338 | 408 | 6886 | 26901 / 26901 |
| 10 | V8 foreground | 493501761 | 282 | 301 | 309 | 378 | 6851 | 6851 / 6851 |
| 11 | QuickJS foreground | 493511608 | 391 | 406 | 413 | 429 | 6950 | 6949 / 6949 |
| 12 | QuickJS instrumentation | 493521532 | 307 | 323 | 329 | 345 | 6843 | 26858 / 26858 |

| Trial | Job deadline | Parent decision | Source writer closed | Result reader closed | Death confirmed | Cleanup complete | Returned |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 01 | 7301 | 26876 | 303 | 26876 | 26881 | 26897 | 26916 |
| 02 | 7308 | 6900 | 308 | 6879 | 6905 | 6928 | 6951 |
| 03 | 7382 | 6948 | 384 | 6944 | 6958 | 6977 | 7013 |
| 04 | 7286 | 26852 | 289 | 26851 | 26855 | 26863 | 26876 |
| 05 | 7312 | 6886 | 313 | 6885 | 6897 | 6914 | 6941 |
| 06 | 7291 | 26865 | 292 | 26865 | 26871 | 26884 | 26905 |
| 07 | 7283 | 26840 | 286 | 26839 | 26845 | 26857 | 26877 |
| 08 | 7400 | 6950 | 403 | 6944 | 6959 | 6977 | 7012 |
| 09 | 7312 | 26902 | 313 | 26901 | 26907 | 26922 | 26938 |
| 10 | 7282 | 6860 | 284 | 6850 | 6863 | 6884 | 6906 |
| 11 | 7392 | 6973 | 394 | 6950 | 6977 | 6987 | 7005 |
| 12 | 7308 | 26858 | 312 | 26857 | 26862 | 26871 | 26892 |

### Cause and scope

**The device froze the instrumentation-only caller.** In four sampled deadline misses, the caller moved into `/frozen` on the kernel's legacy freezer hierarchy. `/dev/freezer/frozen/freezer.state` read `FROZEN` and main-thread scheduler counters stopped advancing across sustained samples. In trial 07, the sampler read `FROZEN` from epoch `1796828334.854` through `1796828356.094`. Binder entry, pipe EOF handling and the main heartbeat resumed together. The separate v2 per-process freezer reported `0`, and ActivityManager reported `isFrozen=false` in a contemporaneous sample. The mechanism is confirmed at the legacy freezer layer. Which device component moved the process and why it resumed at that interval remain unverified. [Linux cgroup-v1 freezer](https://docs.kernel.org/admin-guide/cgroup-v1/freezer-subsystem.html)

In all six instrumentation-only wall runs, the main-looper gap was 22.385–22.858 s. The stalled timed poll resumed as Binder death and pipe EOF became observable. Elapsed time and uptime remained within 1 ms of their prior offset, which rules out device suspend during the observed gaps. The parent decided `TIMEOUT` when it resumed, and synchronous retirement then completed in 11–21 ms. The four freezer samples directly explain the parent-side part of the reproduced failure. The matching timeline in the earlier E.7 run is consistent with this mechanism, although that run has no kernel state sample. All focused runs had a maximum 504 ms heartbeat interval and finished with ample time for confirmed retirement.

No runtime correction was justified. A frozen caller cannot observe its deadline until it is scheduled again. The existing checks discarded output on expiry and preserved exclusive admission until retirement was confirmed. Changes in this phase are limited to the [paired instrumentation entry point](../app/src/androidTest/java/me/ditom/downwind/EvaluatorWallTimeDeviceTest.kt), reuse of the [original V8 control sequence](../app/src/androidTest/java/me/ditom/downwind/V8DeviceQualificationTest.kt) and documentation.

### Regression and restoration

Offline Gradle built the opt-in debug app, instrumentation APK and ordinary debug APK. All eight JVM tests passed. The final argument-gated instrumentation code compiled after the paired run. The ordinary debug APK measured 58,845,049 B, with 19 native entries and no experimental V8 libraries or fixture assets. The measured diagnostic APK was 99,589,297 B with 21 native entries. Its QuickJS and V8 libraries and fixture inputs matched the previous diagnostic APK. Both APKs passed static 16 KB ZIP alignment.

ADB restored the exact ordinary app and instrumentation APKs and confirmed both SHA-256 digests. The prior USB keep-awake setting was restored to `0`. All 11 offline Android regressions passed on the restored APK. Private app data measured 73,262 KiB before and after, and both existing Downwind exports retained their SHA-256 digests. Live metadata approval remained false. No API 29 or actual 16 KB runtime coverage was added.

The instrumentation selector takes `-e engine v8` or `-e engine quickjs` and `-e caller instrumentation` or `-e caller foreground`. Each invocation runs one wall control in the chosen condition.

```powershell
./gradlew.bat --no-daemon --offline -PdownwindV8DeviceProbe=true :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest
adb shell am instrument -w -r -e engine v8 -e caller instrumentation -e class me.ditom.downwind.EvaluatorWallTimeDeviceTest#pairedReplay me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner
```

## Next approval gate

The owner approved the fixed trusted QuickJS–V8 fixture comparison. Phase 1.2E.8 completed all 24 jobs with the Infinix awake and `MainActivity` in focus. All jobs met the deadline and confirmed retirement. Background, interrupted and intermittently delayed operation remain unresolved lifecycle requirements. Node 24.23.0 remains restricted to trusted offline fixtures. The next decision is whether to qualify an authenticated Node security release for further offline work. [Comparison results and next approval gate](V8_DEVICE_QUALIFICATION.md#runtime-recommendation-and-next-approval-gate)
