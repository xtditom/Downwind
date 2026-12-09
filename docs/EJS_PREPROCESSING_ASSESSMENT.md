# EJS preprocessing assessment

Phase 1.2E.13 profiled three known-answer EJS fixtures using QuickJS-NG 0.18.0 on the Infinix X6837, Android 13 / API 33, ARM64, 4 KiB pages. The existing allocation-diagnostic core and JNI shim matched the verified Phase 1.2E.12 binaries. No native engine was rebuilt. Limits stayed at 3 s process CPU, 64 MiB engine allocation, 512 KiB stack, 6.5 s independent wall time, 8 MiB source and 256 KiB result. Each run used a focused caller and a fresh worker. All nine runs verified the same N and signature answers as the existing offline fixtures, and all nine had system exit, Binder death and pipe closure evidence. [Historical comparison](YOUTUBE_COMPATIBILITY_REASSESSMENT.md#device-results) · [Diagnostic accounting](EVALUATOR_RESOURCE_BUDGET.md#measurement-and-build)

The generator used the authenticated EJS 0.8.0 wheel, SHA-256 `79300e5fca7f937a1eeede11f0456862c1b41107ce1d726871e0207424f4bdb4`, and the existing count-checked phase wrapper. Instrumentation applied only to generated local fixtures. The pinned core and library digest and the packaged upstream wheel stayed unchanged. The diagnostic profile adds allocation accounting and timestamp observations.

| Fixture | Source bytes | SHA-256 |
| --- | ---: | --- |
| Small | 159,656 | `339eb2d36ab998b73504568e7ffac45a777a0fd0d34371150e962b39dc44bb40` |
| Packed table | 1,180,785 | `fb7656f3aebce9e7a17a3d89399568297a91b3f9d0131bbe59253d412bae3d3c` |
| Object records | 595,908 | `bcac8e300e0844f151e91a627052c4b93969d693352ff1e5ce285421fb20b99c` |

## Measured processing and memory

Times are ranges across three independent runs per input. Phase markers use JavaScript wall time. The `JS_Eval` process CPU delta covers compilation and execution of the full assembled payload. Parser CPU samples come from the existing 250 ms process sampler aligned by timestamp, and cover only windows fully within parsing. The generator had at most one process CPU sample per run. Its exact CPU time and allocation high-water mark are unavailable.

| Fixture | Parse / transform / generate wall ms | Prepared compile / setup / challenges wall ms | Full `JS_Eval` CPU ms | Engine current at return / peak B | Worker reply PSS / peak RSS KiB |
| --- | --- | --- | --- | --- | --- |
| Small | 1–2 / 4–5 / 1 | 0–1 / 0 / 0 | 63–85 | 1,239,240 / 1,590,689 | 33,285–33,364 / 119,612–120,036 |
| Packed table | 500–518 / 5 / 33–34 | 40 / 0–1 / 0–1 | 824–857 | 2,874,752 / 7,982,757 | 47,994–49,671 / 135,484–137,056 |
| Object records | 810–816 / 4–5 / 167–176 | 82–84 / 4 / 0–1 | 1,299–1,317 | 4,203,136 / 24,428,913 | 61,115–63,024 / 148,556–150,344 |

Within the observed parser windows, sampled process CPU increased by **252 ms** for each packed-table run and **497–502 ms** for object records. The largest current-allocation sample recorded during parsing ranged from **4,291,518–4,621,078 B** for packed data and **21,666,303–21,832,623 B** for object records. Early object-record parsing samples were around **8.5 MB**. The full evaluation peaks were higher than the sampled parsing allocations. The logs do not place those peaks in a specific stage. All runs reported zero engine ceiling rejections and zero underlying allocator failures. The engine allocation account includes more than reachable JavaScript objects. No object census or retention graph was captured. Reply PSS and peak RSS include the Android worker, native allocations and mappings.

## Retention and optimization options

The pinned core passes the full player string to Meriyah, holds the parsed tree while it searches and transforms candidate functions, and passes the modified tree to Astring. Generation necessarily receives the tree while producing transformed source. The returned string then feeds `Function("_result", …)` and initialization. The caller also holds the player input and challenge data. These overlapping lifetimes follow from source inspection. The logs do not assign bytes to individual AST nodes, strings or compiler structures. [Pinned EJS release](https://github.com/yt-dlp/ejs/tree/0.8.0)

The pinned provider groups N and signature requests by player URL within one bulk solve. The compact adapter already turns off returning the transformed player. The core still generates and compiles it for the current solve. A later independent bulk invocation can repeat preprocessing, but the earlier blocked live listing dispatched one player evaluation, and the successful replay dispatched one player evaluation after its readiness check. Repeated preprocessing across invocations therefore has no demonstrated role in either observed path.

| Option | Evidence and tradeoff |
| --- | --- |
| Reduce parser-side allocation | Highest priority for a focused diagnostic. Reproducible parse CPU and allocation growth justify locating the next allocation boundary. A production parser change needs compatibility evidence across player shapes and exact challenge results. |
| Reduce generator intermediates | Second priority. Object records spent substantial wall time generating code. The current measurements do not identify a generator-owned heap peak or a safe place to change buffering. Trimming statements or changing emission can alter semantics and source recognizer behavior. |
| Reuse preprocessing | The pinned provider contains a preprocessed-player path, with its cache disabled and no supported switch shown for reducing work on the first solve. Enabling it would add cross-job state, source identity and invalidation concerns and can reintroduce oversized result payloads. No cache was enabled. |
| Preserve the compact output and bulk grouping | Both are already active. They reduce result bytes and duplicate work within a request group. Neither removes parsing or generation from a first solve. |

The evidence is sufficient to prioritize a narrow parser allocation investigation and subsequently profile the generator at its entry and exit. It does not identify a specific safe optimization to implement and compare today. No solver variant was created. The exact allocation behind the earlier live listing failure remains unknown. Reuse these three pinned fixtures, fixed limits and known answers for any separately approved diagnostic change. [Original live allocation failure](LIVE_YOUTUBE_COMPATIBILITY.md#worker-evidence)

### Reproduction

```powershell
$python = "$env:APPDATA/uv/python/cpython-3.14-windows-x86_64-none/python.exe"
& $python -B tools/diagnostics/prepare_v8_fixtures.py .native-work/ejs-preprocessing-e13/fixtures --preprocessing
$runner = 'me.ditom.downwind.test/androidx.test.runner.AndroidJUnitRunner'
adb shell am instrument -w -r -e class 'me.ditom.downwind.V8DeviceQualificationTest#profileQuickJsPreprocessing' $runner
```

Use the opt-in QuickJS allocation-diagnostic APK and its instrumentation APK. Local evidence in `.native-work/ejs-preprocessing-e13/` contains the collected stage traces, process exits and timestamp correlation. [Offline listing and APK procedure](OFFLINE_LISTING_INTEGRATION.md)
