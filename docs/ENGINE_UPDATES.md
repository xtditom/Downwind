# Player compatibility and engine updates

Phases 1.2E.21 and 1.2E.22, updated in 1.2E.25 when the engine moved to [JavaScriptSandbox](JAVASCRIPT_SANDBOX.md) and in 1.2E.26, when the update check began solving known challenges and the release build gained the downloader. Debug shows no downloader.

## Player admission

A player revision no longer needs a reviewed catalog record. The evaluator admits a job when either of these holds:

1. **Reviewed record.** The executable digest matches the APK catalog, as before.
2. **Solver program.** The source is the active engine's own solver program followed by one data argument.
   - The engine's program (everything ahead of the data) is registered by SHA-256 before the job makes any network request. Later content cannot change it.
   - The argument must be strict `json.dumps` output with exactly `type: "player"`, the player string, bounded `n` and `sig` challenges and `output_preprocessed: false`. Nothing may follow the call.
   - Python also requires the player string to hash to a body this job received from `www.youtube.com` over verified TLS.

The host applies the structural check ([SolverProgram](../app/src/engine/kotlin/me/ditom/downwind/probe/SolverProgram.kt)) before anything reaches the runtime. The former V8 worker repeated it inside its own process; the sandbox is WebView code, so there is now one check.

**What this changes.** Unreviewed player code from YouTube runs. Admission limits the shape and origin of what runs; the sandbox process is what contains it: separate UID, no network or app files, a heap limit and a wall-clock stop. JIT is no longer forced off and there is no CPU limit. A V8 or kernel flaw reachable from this code remains a residual risk. V8 fixes arrive with WebView updates. [Boundary comparison](JAVASCRIPT_SANDBOX.md#changes-to-the-security-boundary)

## Request policy changes

Needed so that a newer engine can behave like standard yt-dlp. All stay on `www.youtube.com`, for the one video of the job, without credentials.

| Before | Now |
| --- | --- |
| Two exact player paths | Any `/s/player/<revision>/<variant>.vflset/…js`, at most two per job |
| Clients limited to `tv_samsung` and `visionos` | The clients the engine selects by default, once each |
| Client configs skipped | The fixed, query-less `/tv` config page is allowed once |
| Six requests (four for the reference) | Eight |
| 5 s per request, 30 s per listing (1.2E.22) | 10 s and 45 s |

`player_skip: configs` was removed because yt-dlp 2026.12.06 raises `UnboundLocalError` with it set. Standard yt-dlp does not set it.

## Engine updates

**Source.** Official stable [yt-dlp releases](https://github.com/yt-dlp/yt-dlp/releases). The single `yt-dlp` file is a Python zip holding yt-dlp and the matching EJS scripts.

**What upstream guarantees.** `SHA2-256SUMS` lists the file's digest and `SHA2-256SUMS.sig` is a detached OpenPGP signature (RSA-4096, SHA-512) by the yt-dlp release key, fingerprint `AC0C BBE6 848D 6A87 3464 AF4E 57CF 6593 3B5A 7581` ([public key](https://github.com/yt-dlp/yt-dlp/blob/master/public.key)). This shows that the holder of that key signed the list. It does not show that the code is safe, and the signature does not name a release version or expiry.

**Checks before activation**, in order:

1. Signature verifies against the pinned key, which ships as an APK asset and must match the pinned fingerprint.
2. The file's SHA-256 matches its single entry in the signed list.
3. The version inside the signed file equals the requested tag, and is newer than the bundled and active engines. This blocks a replayed older release.
4. Offline compatibility check in the app ([internal_engine_check.py](../app/src/engine/assets/internal_engine_check.py)):
   - the release imports, and both yt-dlp and EJS come from the candidate file;
   - the extractor hooks the app depends on exist, and yt-dlp accepts its own EJS scripts;
   - **it solves a known `n` and a known `sig` challenge** through the same director, provider, player admission and JavaScriptSandbox as a live listing, with a synthetic player in place of a download.

**The synthetic player** has transforms of our own, so its answers are known without running any solver. Its shape is the oldest one EJS recognizes: a function that sets `"alr"` to `"yes"`. **Trade-off:** a future EJS release that stops recognizing that shape is rejected, although it might solve YouTube's players, until the app updates the fixture. The bundled or earlier engine keeps working.

**Rechecked after a runtime change.** The check result belongs to the WebView package and version and to this installation of the app. Before the first listing after either changes, a downloaded engine is checked again (about 2 s on the test device). Nothing runs at startup, and the bundled engine is never rechecked, since there is nothing to switch to. The engine is replaced only if it fails twice **and** the engine that would take its place passes on the same runtime. A runtime that fails both, or a cancelled check, changes nothing and is tried again.

**Activation and recovery.** Releases live in `noBackupFilesDir/engines/<version>/` with their signed list. A pointer file is replaced atomically. Signature and digest are checked again on every use. A damaged release, or one that no longer imports, falls back to the previous download and then to the bundled engine. **Use earlier engine** does the same by hand. A bundled engine that is newer than a download supersedes it.

A listing that falls back says so and shows the engine now in use. Update cancellation, a failed download and a failed check all remove the staged files and leave the active engine in place.

**Entry point.** Settings, Engine has **Check for update**, **Install** and **Use earlier engine**. By default nothing checks by itself. Since the Alpha Settings Expansion the user may choose **When opening Downwind** ([DEC-18](BACKLOG.md#closed)): each time the app comes forward it asks GitHub for the newest version, only on a validated network, with no engine operation under way and at most once in 24 hours ([`automaticCheckDue`](../app/src/engine/kotlin/me/ditom/downwind/presentation/EnginePresentation.kt)). It runs off the lookup thread, downloads and installs nothing, starts no service or scheduled work, and a failure changes nothing on screen.

## Verification (December 10, 2026)

Infinix X6837, Android 13 / API 33, ARM64, 4 KiB pages, internal debug build, approved reference video.

| Check | Result |
| --- | --- |
| Bundled 2026.11.23 listing and 144p download | Reviewed record matched; file byte-identical to the 1.2E.20 export |
| Update to 2026.12.06 (EJS 0.9.0) | Detected, authenticated, checked in V8 and activated |
| Live listing on 2026.12.06 | Two runs admitted as `dynamic` (2,903,076 and 2,911,643 B sources), ten options |
| 1080p and 720p downloads on 2026.12.06 | 32,782,331 and 18,829,201 B, byte-identical to the decode-verified 1.2E.20 exports |
| Damaged active release | Fell back to bundled; reinstall succeeded |
| Use earlier engine | Returned to bundled |
| Worker admission device test and `MultistreamDownloadDeviceTest` | 7 tests passed |

JVM tests (19) cover the upstream signature, tampering, a wrong key, replayed and mislabelled releases, a missing EJS, activation, rollback and the admission grammar. On the host, the compatibility check passed for both releases and the offline preflight fixtures passed for the bundled one, with Node in place of the isolated runtime. Lint passed.

Wi-Fi stayed on. The original APKs were restored by hash and the downloaded engine removed. The three new reference exports (names ending ` (1)`) were retained.

Sizes: internal ARM64 debug APK 99,823,985 B, 220,503 KiB installed code; ordinary ARM64 debug APK 58,944,100 B; unsigned release APK 1,576,585 B.

## Recovery verification (Phase 1.2E.22)

Same device. [EngineRecoveryDeviceTest](../app/src/androidTest/java/me/ditom/downwind/EngineRecoveryDeviceTest.kt) holds the device cases; the network case runs only with `-e engineNetwork <release tag>` (add `-e restoreData true` when mobile data was on).

| Case | Result |
| --- | --- |
| Engine package that raises on import (offline) | Reported as `engine_load_failed`; the listing path emitted its fallback marker; the same interpreter then passed the full check on a working engine |
| Cancel while the engine file was downloading | Failed in 102 ms |
| Wi-Fi and mobile data turned off mid-download | Failed in 435 ms |
| In the app: **Cancel**, install with no network, then install | "Update cancelled.", "Could not download the update. Nothing changed.", then 2026.12.06 activated with no staged files left |
| JVM: cancel or reset mid-file, early end, cancel during the check, incompatible release | Active engine unchanged, staging removed |

Not exercised end to end: the pointer rollback after a failed import in the running app, which would need a validly signed release that cannot import. Cancelling a connection that stalls without dropping was not timed; the read timeout is 15 s.

## Known-answer check (Phase 1.2E.26)

Same Infinix, WebView 160. [EngineCheckDeviceTest](../app/src/androidTest/java/me/ditom/downwind/EngineCheckDeviceTest.kt) holds the device cases; the downloaded release runs only with `-e engineNetwork <tag>`.

| Case | Result |
| --- | --- |
| Bundled engine, and a copy of it as a candidate | Pass |
| Candidate whose solving throws, after loading cleanly | `evaluator_failed` |
| Candidate that returns altered answers | `challenge_mismatch` |
| Authenticated 2026.12.06 | Pass, on its own solver scripts |
| 2026.12.06 with sandbox strict mode restored (the Phase 1.2E.25 defect) | `evaluator_failed`: the former load-only check passed this |
| Bundled engine after each rejection | Pass |
| Release build: reinstall, then two listings | Rechecked once, passed, not repeated |
| API 29 with WebView 74: install 2026.12.06 | Refused, nothing changed |
| JVM: recheck once, one-off failure, failing runtime, cancellation, switch to the earlier or bundled engine | As described above |

A real WebView update was not performed.

## Limitations

- **A new release can still need an app change.** The app depends on private extractor hooks, the EJS provider, its request allowlist and the embedded Python version (2026.12.06 already requires Python 3.11). 2026.12.06 needed the request policy changes above. The check shows that a release can solve its stand-in player on this device, not that it can solve YouTube's current one or that its requests still fit the allowlist. A WebView change during a running job is only seen at the next listing.
- **Updated engine code is trusted code.** It runs in the main app process with the app's permissions. The Python request policy is not a boundary against it. Authenticity of the release is the protection.
- The pinned key came from the upstream repository over TLS. Rotating it needs an app update. Nothing detects a withheld update.
- Only yt-dlp and EJS update in the app. CPython, certifi, OpenSSL and FFmpeg need a new APK. V8 updates with WebView.
- Not exercised on the device: the QuickJS debug probe. Live `sig` challenges, the engine on API 29 and 16 KB devices remain open. The offline check does solve a synthetic `sig`. Other videos are covered in [Live compatibility](LIVE_YOUTUBE_COMPATIBILITY.md#phase-12e22-general-videos-and-recovery).
- Google Play restricts downloading executable code. Review this before any Play distribution.
