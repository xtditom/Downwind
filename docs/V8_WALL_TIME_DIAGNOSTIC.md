# Isolated evaluator wall-time lifecycle diagnosis

Phase 1.2E.7.1 started from clean `main` and `origin/main` at `cfc256ba7ce8459d280f75d90be88ec5a84a12c6`. All six foreground wall controls passed. The original delay did not recur, so its cause remains unresolved and the lifecycle qualification gate remains open. The larger fixture comparison stayed gated.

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

## Next approval gate

Approve one paired replay with the same trace hooks and the original E.7 control order. Compare the original instrumentation-only caller with the focused foreground caller on the same device and capture scheduling and death delivery in both. Use demonstrated evidence to choose a correction, or explicitly narrow future qualification to the verified conditions. Keep larger comparisons gated until the owner reviews that result. Node 24.23.0 remains for trusted offline fixtures only. Authenticate, rebuild and requalify the applicable Node security release before untrusted execution or distribution.
