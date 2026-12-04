# Offline evaluator CPU calibration

Phase 1.2C.8 started from clean `main` at `9429e07`. The [3-second workload diagnosis](EVALUATOR_WORKLOAD.md) reproduced `SIGKILL` in the 1 MiB and 2,866,721-byte synthetic EJS jobs. Structured JavaScript at those sizes completed. The earlier live worker's signal sender remains unknown.

## Test setup

The temporary ARM64 debug APK set both `RLIMIT_CPU` values to 4 seconds for the isolated evaluator, including the existing hard-CPU test. The limit counts cumulative worker process CPU across threads, including CPU already spent during Android startup and JNI load. Arming the limit does not reset that accounting. The separate 6.5-second native wall timer starts when armed. Its dedicated fixture still uses 700 ms. The parent still applies its existing binding, job and teardown deadlines.

The calibration used only the checked-in local player and workload fixtures through **Run Isolated Engine Probe** on the Infinix X6837 (Android 13 / API 33, ARM64, 4 KB pages). The worker recorded a marker after successfully arming the temporary ceiling. The live flag stayed false. Each fixture used a fresh isolated process and runtime. The 64 MiB QuickJS heap, 512 KiB stack, 8 MiB source and 256 KiB result bounds, networking policy and isolation stayed in force. The JVM smoke test passed, the temporary APK passed static 16 KB ZIP alignment, and all 86 packaged native binary hashes matched the saved APK. No upstream engine was rebuilt.

## Three-run results at 4 seconds

Timings are ranges across three runs, in milliseconds. Arm and final CPU are cumulative process CPU. `JS_Eval` CPU is the change in process CPU across that call, which includes parsing, compilation and execution in the pinned ABI. Memory is per worker in KiB. Start/end PSS are sampled around the job, and peak RSS includes Android and native allocations. Neither reports actual QuickJS heap usage.

| Fixture | Source bytes | Correct results | Arm / final CPU | `JS_Eval` CPU / wall | Job wall | Peak RSS | Start / end PSS | Result bytes |
| --- | ---: | --- | --- | --- | ---: | ---: | --- | ---: |
| Small EJS, N and signature | 159,451 | 3/3 | 489–509 / 595–618 | 62–66 / 31–34 | 371–395 | 126,156–127,188 | 35,123–36,303 / 38,672–39,873 | 4,131 |
| Structured control | 1,048,576 | 3/3 | 483–497 / 748–762 | 210–216 / 106–109 | 456–461 | 139,208–140,848 | 35,325–36,259 / 50,819–51,804 | 16 |
| Structured control | 2,866,721 | 3/3 | 485–491 / 1,014–1,025 | 457–467 / 295–298 | 667–673 | 162,416–165,764 | 35,057–36,040 / 73,314–74,375 | 17 |
| Synthetic EJS | 1,048,576 | 0/3, `OUTPUT_LIMIT` | 491–512 / 3,030–3,066 | 2,487–2,509 / 2,326–2,349 | 2,723–2,778 | 192,872–195,096 | 35,102–36,291 / 102,468–104,963 | 0 delivered |
| Synthetic EJS | 2,866,721 | 0/3, `EVALUATION_ERROR` | 503–520 / 3,357–3,377 | 2,770–2,789 / 2,619–2,641 | 3,068–3,087 | 197,284–199,116 | 35,151–35,797 / 103,602–104,226 | 0 delivered |

The structured controls were close to the earlier 765 ms and 1,006 ms CPU readings. Both EJS workloads had previously died near the 3-second process ceiling. At 4 seconds, all six large EJS workers returned explicit failure statuses, exited after unbind and closed their pipes. The higher ceiling allowed the jobs to reach their next limiting stages. The comparison strengthens the CPU-limit explanation for the offline kills. The original live `SIGKILL` remains unconfirmed.

- **1 MiB.** `JS_Eval` reached the result callback. The native `OUTPUT_LIMIT` path confirms that the UTF-8 result exceeded 262,144 bytes. Existing telemetry records zero bytes delivered and does not give the rejected length. The pinned provider requests a `preprocessed_player` copy in the result even though its cache is disabled. The solver appends that string to the challenge response. It is the first field to remove in a focused offline comparison. That would still leave the required player preprocessing and may save little CPU before result generation. [Pinned assembly and cache behavior](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/extractor/youtube/jsc/_builtin/ejs.py#L150)
- **2,866,721 bytes.** `JS_Eval` returned `EVALUATION_ERROR` before the result encoding marker. The worker sent the status with approximately 0.62 seconds of CPU headroom at its last marker. The parent confirmed worker death after unbind. The shim groups JavaScript exceptions under a generic error and the current telemetry cannot identify the exception. The measured RSS is insufficient to conclude the 64 MiB engine heap was exhausted. A bounded exception category, without exposing source or raw exception text, would distinguish allocation, stack and other evaluation failures.

## Containment and termination

The hard-CPU fixture died before unbind in all three runs, 3,302–3,357 ms after arming. It had already consumed 487–500 ms of process CPU when armed. The independent 700 ms wall fixture died before unbind in 714–735 ms. Android recorded `SIGNALED` with status 9 for all six fixture workers. These intentional deaths preceded the parent's deadline. The ordinary 6.5-second wall timer stayed configured for normal jobs.

All three evaluator suites passed their expected resource and lifecycle cases, including heap and stack bounds, cooperative timeout, cancellation, separate UID/PID, private-file and socket denial, source and output limits, and fresh-worker recovery. The separate isolation action rejected a late response, and the offline metadata action passed. No larger EJS failure used the trusted CLI. ActivityManager confirmed exits for all 132 identified workers, and all 135 logged evaluator transactions reported closed pipes.

## Decision

Keep the existing 3-second process CPU ceiling and all other limits as the permanent budget for now. The 4-second experiment exposed distinct result and evaluation failures, so increased CPU did not produce a working realistic EJS path. Even the CPU and wall headroom measured on the Infinix is headroom to failure. A slower supported device can spend more CPU time on the same work and can also hit the fixed wall guard. Peak process RSS was about 194 MiB in the larger EJS test, so its memory footprint also needs evaluation before choosing a different budget.

The smallest next offline comparison is to omit the unused preprocessed output while preserving the 256 KiB cap and to classify the larger job's evaluation exception. Establish a completion budget and memory headroom with repeatable workloads before seeking a permanent change. The evaluator is not ready for another controlled live extraction, and synthetic completion would still leave the actual live workload unverified.

## Restored checkpoint

The original source and saved APK were restored. After reinstalling, the original 1-second hard-CPU fixture died 354 ms after arming, and the two large EJS jobs again returned `WORKER_DIED` under the normal 3-second ceiling. The restored APK matched SHA-256 `992c9aa544a6eb258d979c579ec0a3679e3c6c1548ead5e23d00110854d076ef` and showed the approval lock for a synthetic URL. No temporary APK remains installed or in the local evidence directory. Only the documentation is retained in the working tree.

The temporary debug APK measured 58,794,094 B, with a 78,071 KiB installed directory. The restored debug APK measured 58,793,846 B and 78,067 KiB installed. Private app data was 73,179 KiB for both measurements.
