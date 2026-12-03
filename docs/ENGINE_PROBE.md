# Debug engine and HTTPS probes

Phase 1.2B.4 starts at `9fb05fa` and keeps the verified native versions. The debug task stages the three inspected Python wheels, with their metadata and licenses, in a single ZIP asset. This preserves yt-dlp's `_builtin` directories, which Android's default asset filter omits. The probe extracts the asset into the private embedded runtime before initialization. It verifies the yt-dlp wheel's five CLI and documentation data files during build preparation and excludes them from the staged asset. No host Python or pip is required.

## Package inputs and security review

| PyPI wheel | SHA-256 | Python minimum | Staged bytes |
| --- | --- | ---: | ---: |
| `yt_dlp-2026.11.23-py3-none-any.whl` | `e9188e0c559905f7ee05acc1ba0b6fb3f310e7565bf6dea5f62b5300e0775e35` | 3.11 | 10,293,121 |
| `yt_dlp_ejs-0.8.0-py3-none-any.whl` | `79300e5fca7f937a1eeede11f0456862c1b41107ce1d726871e0207424f4bdb4` | 3.10 | 165,368 |
| `certifi-2026.11.20-py3-none-any.whl` | `7422df25243767b9877031a2248cb14d09ddac9beee846f4cef3d5c9191d488f` | 3.7 | 232,408 |

The published PyPI digests and PEP 740 publish attestations were checked against the downloaded bytes. Existing pinned Cosign v3.1.6 verified the signed statements, Fulcio certificates and transparency entries. The OIDC issuer was `https://token.actions.githubusercontent.com`. Expected workflow identities were `yt-dlp/yt-dlp/.github/workflows/release.yml@refs/heads/master`, `yt-dlp/ejs/.github/workflows/release.yml@refs/tags/0.8.0` and `certifi/python-certifi/.github/workflows/release.yml@refs/tags/2026.11.20`, each under `https://github.com/`. The verified yt-dlp publisher workflow used `master`. [yt-dlp wheel](https://pypi.org/project/yt-dlp/2026.11.23/#files) · [EJS wheel](https://pypi.org/project/yt-dlp-ejs/0.8.0/#files) · [certifi wheel](https://pypi.org/project/certifi/2026.11.20/#files) · [PyPI provenance verification](https://docs.pypi.org/attestations/consuming-attestations/)

All wheels are `py3-none-any`. Their 1,056, 10 and 12 RECORD entries respectively were checked before extraction. yt-dlp declares no mandatory third-party packages. Its `default` extra selects EJS `0.8.0` and certifi `>=2026.10.19` among optional packages. Only these two dependencies are staged. EJS and certifi declare no runtime dependencies. The retained notices cover Unlicense for yt-dlp and EJS, MIT for EJS's bundled astring, ISC for its bundled meriyah and MPL-2.0 for certifi. Review certifi covered-source availability before distribution. [yt-dlp metadata](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/pyproject.toml) · [EJS licenses](https://github.com/yt-dlp/ejs/blob/0.8.0/LICENSE) · [certifi license](https://github.com/certifi/python-certifi/blob/2026.11.20/LICENSE)

The December 3, 2026 advisory review found no published blocker for the three pins in this probe. The certifi pin is newer than the recommended version for the compromised emSign intermediates advisory. The yt-dlp pin is newer than the fix for the June 2026 filename advisory. QuickJS-NG review remains open for externally sourced JavaScript. [certifi advisory](https://github.com/advisories/GHSA-6q48-6c7w-9gw2) · [yt-dlp advisories](https://github.com/yt-dlp/yt-dlp/security/advisories) · [EJS advisories](https://github.com/yt-dlp/ejs/security/advisories) · [QuickJS approval gate](QUICKJS_PROBE.md#security-gate)

## Certificate trust and probe boundaries

Python explicitly loads the unmodified `certifi.where()` PEM with SHA-256 `bb92c6ac31c92f4f553bffd6bf093db02c858c23e111b0b4df9bafa3fdbe00d1`. The pinned yt-dlp Urllib handler loads that file when certifi is present and `no-certifi` is absent from compatibility options. The probe compares the actual handler opener's TLS trust anchors to the explicit Python context and checks `CERT_REQUIRED` and hostname verification in both. Mozilla roots come from this pinned APK payload, independent of Android's platform and user-installed roots. Android root updates therefore do not update the embedded bundle. The offline TLS fixture CA remains isolated. [Pinned trust loader](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/networking/_helper.py)

The HTTPS action uses `http.client` with the two verified contexts, direct HTTPS on port 443 and fixed paths `www.python.org/robots.txt` and `pypi.org/robots.txt`. It reads at most 2,048 response bytes per request. It follows no redirects and uses no proxy, cookies or credentials. Loopback connection refusal and a stalled TLS handshake exercise failure reporting and timeout without sending requests to another public endpoint. The existing offline TLS probe supplies negative certificate tests. INTERNET permission is scoped to the debug manifest.

The engine action disables plugins, remote components, cache and all runtime discovery except the explicitly configured `libqjs.so`. The diagnostic's `YoutubeDL` instance rejects all URL opens. The fixed `ffmpeg_location` points to `libffmpeg.so`. The pinned postprocessor uses basename substitution to resolve its sibling `libffprobe.so`. EJS lib and core are selected through the provider's normal local version and hash checks. Only the attested package scripts and a fixed local fixture are passed to QuickJS. [Pinned FFmpeg discovery](https://github.com/yt-dlp/yt-dlp/blob/2026.11.23/yt_dlp/postprocessor/ffmpeg.py)

## Reproduce

Place the three verified wheels in `.native-work/python-wheels/` alongside the existing native inputs in their documented locations. Use the [offline Gradle build](PYTHON_PROBE.md#build-and-run), install the debug APK via ADB and open **Downwind Python Probe**. Run the four existing buttons and then **Run HTTPS Probe** and **Run Engine Probe** twice without restarting the app. Filter Logcat by the app PID and `DownwindProbe` for the actual trust, protocol, cipher, package, subprocess and cleanup results.

## Static APK verification

All 1,073 wheel payload files and four CPython helper files in the APK asset matched their verified inputs byte for byte. The initial device import failed on `zipfile._path`. The asset now also includes the verified `zipfile/_path` and `compression/_common` files that the default asset filter omits. All 83 native files matched the complete [OpenSSL APK ELF inventory](OPENSSL_PROBE.md#size-and-static-compatibility) by path, size and digest. All passed static 16 KB LOAD checks and the APK passed ZIP alignment. The APK metadata remains minSdk 29 and targetSdk 37. The debug APK includes INTERNET and the merged release manifest excludes it.

## Physical-device results

The offline Gradle build and ADB update passed on the Infinix X6837 (Android 13, API 33, ARM64, 4 KB). Automated ADB taps exercised the app's normal buttons after the owner unlocked it. All results below came from one app process, PID 32606.

| Probe | Observed result |
| --- | --- |
| Existing regressions | Python subprocess exits 0 and 7, timeout, reap and recovery passed. FFmpeg and FFprobe direct and Python launches, JSON inspection, offline merge, audio extraction, conversion and remux passed. The QuickJS offline scripts, failure, timeout and recovery checks passed. The offline TLS trusted, untrusted, hostname and expiry cases passed. |
| Engine probe, twice | Imported the three pinned Python packages. Confirmed CPython 3.14.10, OpenSSL 3.5.10, FFmpeg and FFprobe 8.1.4, and QuickJS-NG 0.18.0. The pinned yt-dlp postprocessor accepted the existing installer-managed `libffmpeg.so` and resolved `libffprobe.so` using its supported path option. `FFmpegMergerPP` produced H.264/AAC and `FFmpegExtractAudioPP` converted Opus to AAC in M4A. yt-dlp's FFprobe interface verified both outputs. Missing input produced the expected error without a file. |
| EJS provider, twice | The actual yt-dlp provider selected the wheel's 0.8.0 lib and core, accepted their version and hashes and detected the explicit installer-managed QuickJS-NG path. It executed both EJS modules and the trusted fixture, returned solver type `function` and value `42`, and cleaned the private temporary directory. |
| HTTPS probe, twice | The Python and actual yt-dlp Urllib opener contexts had the same 113 certifi roots, with certificate and hostname verification enabled. Both domains resolved and returned HTTP 200 over TLS 1.3 with `TLS_AES_128_GCM_SHA256`. The Python context read 537 bytes from `www.python.org`, and the handler's context read 325 bytes from `pypi.org`. The fixed HTTPS transport used both contexts. The loopback connection refusal and stalled TLS handshake timeout passed on both runs. |

The app reused its interpreter. The cache was empty after the sequence. Process Logcat repeated the known startup warning about `libmagtsync.so` from the `FBI` tag. The final probes showed no missing engine symbols or native crashes. The probes generated no YouTube traffic, retrieved no remote components and ran only local JavaScript.

| ARM64 debug measurement | OpenSSL baseline | Phase 1.2B.4 | Change |
| --- | ---: | ---: | ---: |
| APK | 56,703,260 B | 61,586,780 B | +4,883,520 B |
| Installed package directory | 75,235 KiB | 80,007 KiB | +4,772 KiB |
| Private app data after probes | 60,313 KiB | 73,107 KiB | +12,794 KiB |

The milestone covers the two fixed HTTPS hosts and local media and JavaScript fixtures. Live YouTube extraction, external JavaScript approval, API 29 runtime, actual 16 KB runtime and optimized release behavior remain separate gates.
