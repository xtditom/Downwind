# Listing workload and runtime architecture assessment

Phase 1.2E.13 followed this assessment with the [offline listing integration](OFFLINE_LISTING_INTEGRATION.md) and [targeted QuickJS preprocessing measurements](EJS_PREPROCESSING_ASSESSMENT.md).

**Decision.** Keep QuickJS-NG as the ordinary evaluator and investigate the shared EJS preprocessing workload before selecting a replacement. With the existing limits, V8 completed the 1 MiB repeated-helper fixture twice where QuickJS-NG completed neither run. Neither engine completed the mixed listing-shaped input or the larger repeated-helper input. The narrower advantage does not establish that V8 can unblock the first YouTube listing.

## Why these inputs

The earlier controlled listing delivered one **2,866,722-byte** player job. Reading and validating the source took 20 ms. QuickJS reached `JS_Eval`, used 4,350 ms of process CPU during evaluation and recorded four allocation-ceiling rejections against the then-approved **96 MiB** diagnostic heap with zero underlying allocator failures. It returned no result before format projection. The exact EJS statement is unknown. An earlier live worker died with SIGKILL and fewer stage markers. In previous offline cases, EJS parsing and source generation dominated elapsed time. Challenge invocation took at most 1 ms, and equally sized structured JavaScript was cheaper. [Live failure evidence](LIVE_YOUTUBE_COMPATIBILITY.md#worker-evidence) · [Stage timing](YOUTUBE_COMPATIBILITY_REASSESSMENT.md#device-results) · [Repeated-helper resource history](EVALUATOR_RESOURCE_BUDGET.md)

The generator uses the pinned yt-dlp 2026.11.23 and EJS 0.8.0 wheel hashes from the existing comparison. It assembles only checked-in local player shapes with the compact result adapter. The mixed player combines a packed string, numeric lookups, 24,000 object records and both challenge types. Its phase wrapper is the existing offline diagnostic. The two repeated-helper inputs reuse the historical generator and assembled sizes. Their 6,097 and 18,492 synthetic declarations exercise parser and AST traversal pressure. Managed-heap controls retain fixed arrays of 240,000 and 1,280,000 ordinary JS objects. They allocate no fixture ArrayBuffers. Repeated generation produced identical hashes, and regeneration preserved all four Phase 1.2E.8 fixture digests.

| Fixture | Source B | SHA-256 | Independently derived expected output |
| --- | ---: | --- | --- |
| Listing mixed | 2,521,762 | `830858442a25876067c2fadaa20d0837380fb1a79dde478b3a30a95896248662` | `119-clip-g17-17-xyz` from fixed index 17 and `dcba` by reversal |
| Helpers 1 MiB | 1,048,576 | `af8a531d35b56ed048176598e659905ec10113b283f855ec9ab085e3613a3664` | `fixture-xyz` and `dcba` from the base local player |
| Helpers large | 2,866,721 | `9b54628880361b68e0f2278f2d19bb1d6fb6b1a560ec88ecd23a6735eb650e5a` | `fixture-xyz` and `dcba` from the base local player |
| Heap lower | 284 | `679f6bba80a897571f7a099b57e32da094304381bb92703a3c1e670ac578a3e7` | 240,000 objects and sum 28,799,880,000 |
| Heap upper | 285 | `76fdb511cf13ebfa598a53ac1d27148492a3556ad70165412b46abdc69261f6c` | 1,280,000 objects and sum 819,199,360,000 |

The object sums use `count × (count − 1) / 2`. The mixed and repeated-helper inputs exercise representation and preprocessing costs with known answers. They contain no captured player, metadata response, format eligibility check or network path. The mixed run returned no timing envelope from either engine, so its internal parser and generator costs cannot be measured separately.

## Device results

Phase 1.2E.12 began December 10, 2026 at clean `main` and local `origin/main` commit `fbc751ae9caf0acdac9ad0e66719e883e5a6db4a`. The Infinix X6837 used Android 13 / API 33, ARM64, and 4 KiB pages. The tested V8 DSO was the digest-verified XT-VM Node.js 24.24.0 build #10, SHA-256 `6ce9505b3a553612e1df1cd9be022519e80a3240e9313630d33e9595a519199a`. Its JNI bridge matched Phase 1.2E.11. QuickJS-NG 0.18.0 used the existing allocation diagnostic core built from the authenticated `ba8db47` source, matching historical SHA-256 `4dc950a2aaead5e375b03bbe67df2953f6da62ee0994d6c178cf36789c6150d3`. The diagnostic profile adds accounting, so timings include its instrumentation. [V8 artifact qualification](NODE_ANDROID_QUALIFICATION.md#phase-12e10-build-10-qualification) · [QuickJS accounting](EVALUATOR_RESOURCE_BUDGET.md#measurement-and-build)

QuickJS kept **3 s cumulative process CPU and 64 MiB engine allocation**. V8 kept **5 s CPU**, 64/16 MiB old/young generation targets, an observed **88 MiB managed-heap limit** and an **8 MiB external backing-store cap**. Both kept 6.5 s independent wall, the existing parent budgets, 512 KiB stack, 8 MiB source cap and 256 KiB result cap. Differences in completion include the different CPU and memory profiles.

Evaluation wall gives the JavaScript call followed by end-to-end time, both in ms. Evaluation CPU measures the process delta around the runtime call, including native setup and cleanup. For killed workers the table gives the last cumulative CPU and RSS sample, where available. Reply PSS and RSS are in KiB. QuickJS allocation peak and V8 managed live heap after evaluation are in bytes and are different measurements.

| Fixture | Runtime | Correct / attempted | JS wall / end-to-end ms | Runtime CPU ms | Managed allocation and process memory |
| --- | --- | ---: | --- | --- | --- |
| Listing mixed | QuickJS-NG | 0/1 | — / 2,590 | 2,886 cumulative sample | 51,226,113 allocation peak sampled, zero recorded rejects, RSS sample 178,772 |
| Listing mixed | V8 | 0/1 | — / 3,591 | 3,247 cumulative sample | Native `FatalOOM`, no final heap or PSS, RSS sample 257,004 |
| Helpers 1 MiB | QuickJS-NG | 0/2 | — / 2,634–2,724 | 2,880–2,996 cumulative samples | 46,356,558–46,480,842 peak sampled, zero recorded rejects, RSS samples 164,064–172,676 |
| Helpers 1 MiB | V8 | 2/2 | 1,186–1,234 / 1,679–1,749 | 1,602–1,614 | 20,843,240 managed used, 278,528 external, PSS 67,354–67,375, peak RSS 209,464–209,644 |
| Helpers large | QuickJS-NG | 0/1 | — / 2,662 | 2,905 cumulative sample | 55,210,859 peak sampled, zero recorded rejects, RSS sample 174,840 |
| Helpers large | V8 | 0/1 | — / 3,963 | 4,833 cumulative sample | Native `FatalOOM`, no final heap or PSS, RSS sample 233,720 |
| Heap lower | QuickJS-NG | 2/2 | 210–233 / 594–764 | 484–522 | 37,718,072 allocation peak, PSS 69,034–69,184, peak RSS 159,728–159,820 |
| Heap lower | V8 | 2/2 | 89–90 / 512–514 | 309–313 | 16,169,416 managed used, zero external, PSS 65,080–65,734, peak RSS 177,252–177,864 |
| Heap upper | QuickJS-NG | 0/1 | 303 / 906 | 590 | `EVALUATION_ERROR`, 67,108,848 peak, two limit rejections and zero allocator failures, PSS 94,418, peak RSS 189,980 |
| Heap upper | V8 | 0/1 | — / 1,389 | 555 cumulative sample before the abort | Native `FatalOOM`, no final heap, RSS or PSS sample |

The successful V8 helper calls used 1,158–1,176 ms of JavaScript thread CPU, and the successful V8 lower-heap calls used 87–88 ms. Process CPU also counts other worker threads and runtime startup. QuickJS's helper and mixed deaths occurred before unbind with CPU samples near 3 s and no sampled heap rejection. This is consistent with its CPU guard, without independent identification of the SIGKILL sender. V8's Android crash reports matched the audited Build ID and contained `v8::base::FatalOOM`. They establish engine-fatal allocation failure, with the exact allocation and peak managed usage unavailable.

The test stopped its mixed run at the first V8 native death. After confirming `FatalOOM` and retirement, the remaining workloads ran individually. The upper heap and large helpers each stopped after one failed V8 attempt. A separate guarded startup verified V8 fresh-worker recovery after those failures. QuickJS recovered in a fresh worker with the pinned small EJS fixture after each of its five failures. Across both device passes, all 23 workers had system exit, Binder death and pipe closure evidence. All 46 foreground checks passed. The eight V8 invocations that reached the code-event report recorded zero machine-code events. The guarded startup boundary checks passed, and guards retained at least 3,340 ms of parent deadline margin where measured.

## Packaging, restoration and next product work

The ARM64 diagnostic app measured **100,019,772 B** and **220,691 KiB** readable installed size. It includes both runtimes and the QuickJS allocation diagnostics. The ordinary app measured **58,845,348 B** and **78,123 KiB**. Phase 1.2E.11 independently measured the V8 opt-in increment at approximately 41 MB. The exact original app and test APK hashes and USB keep-awake setting `0` were restored. Both ordinary APKs excluded experimental V8 and listing fixtures and passed the static alignment check. Private data remained 73,262 KiB and both existing exports retained their hashes. Eight JVM tests and 11 ordinary offline Android cases passed with three opt-in cases skipped. No worker remained. [Historical package comparison](V8_DEVICE_QUALIFICATION.md#packaging-and-restoration)

The final ordinary test APK replacement stalled twice in Android's package installer. Abandoning those two install sessions and retrying with `adb install --no-incremental -r -t` restored the exact test APK. The application was already restored, and the retry required no device reboot or data reset.

For a separately approved product milestone, exercise the existing format projection and download coordinator end to end with replayed trusted metadata, and isolate where the pinned EJS parser and generator retain intermediate data using the smaller completing offline shapes. Preserve exact challenge results, bounded transport, worker retirement and the current product limits. Favor an upstream-supported preprocessing reduction if it demonstrates meaningful headroom. Keep V8 available for debug comparison while both engines lack evidence of completing the larger listing-shaped workload. Bundling V8 adds native build, patch, security-update and Android compatibility maintenance. Process isolation, API 29 runtime, real 16 KB operation, background behavior and bundled dependency reachability remain separate qualification topics. Live YouTube compatibility requires separately approved evidence. The mandatory alpha, optional beta and qualified stable roadmap still applies. [Roadmap](ROADMAP.md#release-sequence)

### Reproduction

```powershell
$python = "$env:APPDATA/uv/python/cpython-3.14-windows-x86_64-none/python.exe"
& $python -B tools/diagnostics/prepare_v8_fixtures.py .native-work/v8-listing-e12/fixtures --listing
$env:GRADLE_USER_HOME = "$env:USERPROFILE/.gradle"
.\gradlew.bat --no-daemon --offline -PdownwindV8DeviceProbe=true -PdownwindEvaluatorDiagnostics=true :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest
$runner = 'me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner'
adb shell am instrument -w -r -e class 'me.ditom.downwind.V8DeviceQualificationTest#assessListingWorkloads' -e listingFixture helpers-1m $runner
```

Local evidence under `.native-work/v8-listing-e12/` contains the package and fixture audits, per-workload traces, matched crash frames, device regressions and summary. The device runner uses the previous milestone's backup, digest verification, keep-awake restoration and offline regression procedure.
