# OpenSSL debug probe

Phase 1.2B.3D.2 replaces CPython 3.14.10's OpenSSL 3.5.9 libraries in the ARM64 debug APK. The original PSF archive remains intact. Debug preparation verifies the pinned artifact, takes both OpenSSL libraries exclusively from that artifact and preserves their bytes through APK packaging. Optional `legacy.so`, `afalg.so`, `capi.so`, `loader_attic.so` and `padlock.so` were verified for ABI comparison and are outside the APK. The tested crypto and TLS paths use the built-in default provider.

## Artifact and ABI

Build native engines run #4 succeeded on `main` at `fa046f49da81fb343f7e78ea3263214e41fa5dfa`. Only the OpenSSL job ran. The GitHub artifact metadata and local 3,742,066-byte ZIP both matched SHA-256 `4ab71c7f442b54a0b5a73f029a84bf676936464901a602da5653c7d6ecc5b309`. The 3,741,870-byte tarball matched the job log's SHA-256 `7d06c01bedce0abbd898dc9f4cfa4be258ed063fa36c8dc0db396562862c8479`. The verifier allowed only the expected regular files and directories and checked all 87 internal digests. [Run #4](https://github.com/xtditom/Downwind/actions/runs/47114564080)

The archived signature passed local GnuPG verification against the pinned OpenSSL source and both published fingerprints. The evidence records the pinned r28c NDK, API 29 `android-arm64` Configure flags, naming and AF_ALG patches, and successful sequential build stages. The OpenSSL Apache-2.0 license, acknowledgements and BeeWare MIT patch notice are included in the debug assets. NDK publisher signature and independent BeeWare commit signature verification remain gaps documented in the build guide. [Build provenance and recipe](NATIVE_BUILD.md#source-verification-and-build-recipe)

| Filename and SONAME | Original 3.5.9 | Replacement 3.5.10 | Replacement SHA-256 |
| --- | ---: | ---: | --- |
| `libcrypto_python.so` | 4,544,368 B | 6,509,696 B | `3cbf1744e3e6b41c82f805b0efdd5714e5eaeb7b56bbb573222ec51f6aa6f026` |
| `libssl_python.so` | 963,112 B | 1,201,960 B | `4573d90245d9214127d06682f51c68b3faf0cebf4fadb244e5b6d41f50448ec7` |

Independent r28c `llvm-readelf` checks passed on the two libraries and five modules. They are AArch64 shared objects with 16 KB LOAD alignment, expected SONAMEs, non-executable stacks, RELRO, immediate binding, and permitted dependencies. The ABI checker verified all baseline versioned exports and 895 provider-qualified requirements against the pinned CPython archive. SSL links to `libcrypto_python.so`, and both use only Android `libc.so`, `libdl.so` and `libm.so` as system dependencies.

## Reproduce the offline probe

Place the verified ZIP at `.native-work/downloads/openssl-3.5.10-android-arm64-api29.zip` and use the [offline Gradle build](PYTHON_PROBE.md#build-and-run). The existing PowerShell runtime generates a disposable CA, valid and expired server certificates and a fixture server key for debug assets. The probe copies those fixtures to a private temporary directory and deletes it after each invocation. `SSLObject` and `MemoryBIO` exchange data in memory using only the fixture trust store and enabled hostname and certificate verification. Install the ARM64 debug APK with ADB, open **Downwind Python Probe** and tap **Run TLS Probe**, the three existing probe buttons, then **Run TLS Probe** again. Read the reports in the app or under Logcat tag `DownwindProbe` for that process.

## Physical-device results

The offline wrapper build and ADB update passed on the Infinix X6837, Android 13 (API 33), `arm64-v8a`, 4 KB pages. ADB tapped the normal app controls. Both TLS runs passed in PID 21666, with worker-thread CPython initialization on the first run and interpreter reuse on the second. The first diagnostic build checked the wrong layout for `ssl.OPENSSL_VERSION_INFO`. The final check uses CPython's major, minor, fix and patch fields and separately checks the loaded version string. [CPython version parsing](https://github.com/python/cpython/blob/v3.14.10/Modules/_ssl.c#L6374)

| Check | Observed result on both TLS runs |
| --- | --- |
| CPython and library identity | `ssl`, `_ssl`, `hashlib` and `_hashlib` imported and reported `OpenSSL 3.5.10 1 Dec 2026`. The app matched `/proc/self/maps` paths and inodes to both libraries in Android's installer-managed `lib/arm64` directory. Both mapped files matched the artifact hashes. |
| Cryptographic functions | SHA-256, SHA-512 and HMAC-SHA256 known-answer tests passed. OpenSSL RAND was ready and returned two distinct 32-byte outputs. `EVP_MD_fetch` resolved SHA-256 with `provider=default`. |
| Trusted TLS | TLS 1.2 negotiated `ECDHE-RSA-AES128-GCM-SHA256` and TLS 1.3 negotiated `TLS_AES_256_GCM_SHA384`. Both parsed the peer certificate and exchanged encrypted application data in both directions. The TLS 1.3 contexts also exposed `TLS_AES_128_GCM_SHA256`. |
| Rejections | Untrusted CA failed with code 20, wrong hostname with code 62 and expired leaf with code 10. |
| Recovery and cleanup | A fresh trusted TLS 1.3 exchange succeeded after the failures. Both temporary fixture directories were removed and the app cache was empty afterward. |

Between TLS runs, the embedded Python subprocess probe passed exit, output, timeout, reaping and recovery checks. FFmpeg and FFprobe 8.1.4 passed direct and Python launches, invalid-input handling, JSON inspection, H.264/AAC and VP9/Opus merges, audio extraction and conversion, and remuxing. QuickJS-NG 0.18.0 passed direct and Python launches, classic scripts, standard modules, error handling, timeout and recovery. Logcat showed the previously observed `FBI` startup message about `libmagtsync.so`, which is absent from the engine dependency graphs. The app PID and crash buffer showed no engine symbol, duplicate-load or native crash errors.

## Size and static compatibility

| ARM64 debug measurement | Prior QuickJS checkpoint | OpenSSL 3.5.10 probe | Change |
| --- | ---: | ---: | ---: |
| APK | 53,858,424 B | 56,703,260 B | +2,844,836 B |
| Installed package directory (`du -sk`) | 70,307 KiB | 75,235 KiB | +4,928 KiB |
| Private app data (`run-as`, `du -sk`) | 60,305 KiB | 60,313 KiB | +8 KiB |

All 83 APK ELFs passed static AArch64 and 16 KB LOAD checks, and `zipalign -c -P 16 -v 4` passed. The APK contains exactly the two expected OpenSSL files, byte-identical to the artifact, with minSdk 29, targetSdk 37 and no INTERNET permission. API 29 and real 16 KB runtime behavior, release builds, production trust-store selection and live HTTPS remain separate verification gates. The QuickJS security decision for externally sourced scripts remains open.

<details>
<summary>Complete APK ELF inventory</summary>

`lib/arm64-v8a/` (16 files)

```text
libandroidx.graphics.path.so  libavcodec.so       libavfilter.so     libavformat.so
libavutil.so                  libcrypto_python.so libdownwind_probe_child.so
libdownwind_python_probe.so   libffmpeg.so        libffprobe.so      libpython3.14.so
libqjs.so                     libsqlite3_python.so libssl_python.so  libswresample.so
libswscale.so
```

`assets/python-probe/lib/python3.14/lib-dynload/` (67 files with suffix `.cpython-314-aarch64-linux-android.so`)

```text
_asyncio _bisect _blake2 _bz2 _codecs_cn _codecs_hk _codecs_iso2022 _codecs_jp
_codecs_kr _codecs_tw _csv _ctypes_test _ctypes _decimal _elementtree _hashlib
_heapq _hmac _interpchannels _interpqueues _interpreters _json _lsprof _lzma
_md5 _multibytecodec _pickle _posixsubprocess _queue _random _remote_debugging
_sha1 _sha2 _sha3 _socket _sqlite3 _ssl _statistics _struct _testbuffer _testcapi
_testclinic_limited _testclinic _testimportmultiple _testinternalcapi _testlimitedcapi
_testmultiphase _testsinglephase _xxtestfuzz _zoneinfo _zstd array binascii cmath
fcntl math mmap pyexpat resource select syslog termios unicodedata xxlimited_35
xxlimited xxsubtype zlib
```

</details>
