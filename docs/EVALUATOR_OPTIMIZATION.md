# EJS output optimization and evaluation diagnosis

Phase 1.2C.9 started from clean `main` at `d345471`. The [previous calibration](EVALUATOR_CALIBRATION.md) isolated two failures at a temporary 4-second process CPU ceiling. The 1 MiB fixture exceeded the output limit, and the 2,866,721-byte fixture returned a generic evaluation failure before encoding a result.

## Changes

- The pinned provider disables its preprocessed-player cache but unconditionally requests `output_preprocessed` for raw player input. The bundled solver already honors that flag when returning its transformed player string. The shared Downwind adapter changes only the final Boolean in the pinned JSON argument and fails closed if the expected shape or cache policy changes. This preserves upstream player preprocessing, challenge construction, bundled lib/core verification and result parsing. Preprocessed input retains its existing path. [Pinned provider](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/jsc/_builtin/ejs.py#L150)
- The local JNI shim records the encoded result byte count before the 256 KiB cap. It inspects a pending QuickJS exception in a fresh diagnostic realm within the same runtime and heap ceiling. The pinned `Error.isError` checks native class identity before the diagnostic reads an own data descriptor and compares the original error prototype. It does not call thrown values, getters, coercion hooks or proxy traps. Logs contain fixed category names for allocation failure, stack limit, syntax/runtime, deadline interruption or unknown, with no exception text or script. If the engine cannot construct an error object or the classifier cannot run within the existing heap, the classification stays unknown. An error category is diagnostic evidence and has no effect on the returned status or job policy. [Pinned QuickJS source](https://github.com/quickjs-ng/quickjs/blob/ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed/quickjs.c)

## Matched offline runs

Three runs on the ARM64 Infinix X6837 (Android 13 / API 33, 4 KB pages) compared original and compact output using the same isolated engine, locally authored players and temporary 4-second process CPU ceiling. The larger cases kept their exact assembled byte counts. The 64 MiB QuickJS heap, 512 KiB stack, 6.5-second wall guard, parent deadlines, source ceiling and output ceiling remained in force.

Times are milliseconds. `JS_Eval` CPU is the process CPU delta in that call. Last CPU is cumulative worker-process CPU. RSS is peak whole-process memory. PSS is sampled at the end, in KiB. Neither measures engine heap usage.

| Workload (source bytes) | Output / result (3 runs) | `JS_Eval` CPU / wall | Last CPU | Job wall | Peak RSS KiB / end PSS KiB |
| --- | --- | --- | ---: | ---: | --- |
| Small original (159,451) | 4,131 B, correct | 63 / 32 | 603–634 | 377–424 | 125,212–126,968 / 37,841–38,739 |
| Small compact (159,452) | 119 B, correct | 62–63 / 31–33 | 606–638 | 364–428 | 125,348–127,060 / 37,870–38,628 |
| Structured control (1,048,576) | 16 B, correct | 213–314 / 108–160 | 763–1,015 | 445–611 | 138,736–140,472 / 50,418–53,247 |
| Structured control (2,866,721) | 17 B, correct | 447–630 / 291–477 | 1,005–1,257 | 637–915 | 163,204–164,960 / 72,600–73,447 |
| EJS original (1,048,576) | 1,216,324 B encoded, zero delivered | 2,492–2,525 / 2,336–2,369 | 3,068–3,115 | 2,760–2,827 | 193,088–194,460 / 102,986–103,921 |
| EJS compact (1,048,576) | 119 B, correct | 2,489–2,548 / 2,325–2,360 | 3,073–3,132 | 2,745–2,796 | 186,256–189,692 / 97,822–100,387 |
| EJS original (2,866,721) | `EVALUATION_ERROR` before encoding | 2,762–2,814 / 2,621–2,664 | 3,363–3,417 | 3,073–3,117 | 194,884–196,432 / 101,115–102,191 |
| EJS compact (2,866,721) | `EVALUATION_ERROR` before encoding | 2,782–2,830 / 2,628–2,674 | 3,366–3,433 | 3,078–3,119 | 194,664–197,936 / 100,916–103,302 |

For the small fixture, removing just `preprocessed_player` from the original parsed JSON made it identical to the compact result. At 1 MiB, the original exceeded the cap in all three runs and the compact form returned both expected challenge solutions in all three. Paired peak RSS fell by 4,768–6,832 KiB for the 1 MiB fixture. CPU measurements overlapped, consistent with both paths still preprocessing the player. The larger fixture failed before encoding with either output mode.

## Larger exception

A follow-up run split the unknown category into null, diagnostic-context failure and inspection failure. Both output modes for the 2,866,721-byte fixture returned a thrown JavaScript `null` before result encoding. The last exception markers were at 3,357 ms CPU for compact and 3,368 ms for original. Peak process RSS was 201,072 and 200,756 KiB, respectively. The 1 MiB compact case again returned the expected 119-byte result.

The pinned QuickJS exception path falls back to throwing `null` when it cannot allocate an Error object. This makes allocation failure the leading explanation for the larger fixture. JavaScript can also explicitly throw `null`, as verified by a separate fixture, so the safe category remains `exception_unknown_null`. The test identifies the thrown value and where the failure occurred. It does not establish that the 64 MiB engine allocation cap was the source of the failure. `JS_ComputeMemoryUsage` and custom allocator construction are outside the current pinned APK's exported evaluator ABI. No engine heap or allocator measurement was claimed from RSS. [Pinned Error allocation fallback](https://github.com/quickjs-ng/quickjs/blob/ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed/quickjs.c#L8638)

## Regressions and decision

Known fixture cases emitted the allocation, stack, syntax/runtime, interruption and unknown-null categories. The evaluator passed strict input and output bounds, heap and stack bounds, hard CPU and wall termination, cancellation, separate UID, private-file and socket denial, and recovery in a fresh worker. The separate isolation probe rejected late results, and the offline metadata fixtures exercised the shared adapter. No workload used the trusted CLI as fallback. All four 4-second runs recorded 204 identified worker exits and pipe cleanup for all 208 logged transactions.

The output correction removes a demonstrated blocker and stays in the debug app. Retain the original 3-second CPU, 64 MiB heap, 512 KiB stack and the existing wall, source and output ceilings. The 1 MiB synthetic EJS success at 4 seconds has insufficient margin at 3 seconds on the tested device. The larger synthetic workload still fails, so the evidence does not support another controlled live extraction. For separate approval, the smallest useful follow-up is bounded engine allocation telemetry at the failure point through the reviewed ABI, with the same heap limit. Distinguish limit rejection from other allocation failures before considering any resource change.

The original 3-second ceiling and 1-second hard-CPU test were restored. On the final locked APK, the 1-second fixture was killed before unbind and both larger compact EJS jobs again died near the normal CPU ceiling. The small challenge pair and direct workloads still passed. Offline Gradle assembly and the JVM smoke test passed. Only the local evaluator shim changed among the 86 native binaries. The shim and APK passed static 16 KB alignment verification. The locked ARM64 debug APK measured 58,574,938 B, with a 77,855 KiB installed directory and 73,183 KiB of private app data. The final calibration APK measured 58,798,574 B and 78,075 KiB installed. The final installed digest matched the locked APK and the approval prompt showed the live gate was false. Both calibration APKs were removed.
