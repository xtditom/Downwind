# Offline embedded Python probe

This debug-only experiment uses the existing `:app` module and a physical ARM64 device. Android SDK 37, the existing Gradle wrapper, a full JDK 25, PowerShell 7 and Android NDK **28.2.13676358** are required. The probe uses no runtime network permission.

## Inputs

Current debug builds also require the pinned media archive and generated fixtures, the pinned QuickJS-NG CLI, and the verified isolated evaluator archive. [FFmpeg inputs](FFMPEG_PROBE.md#reproduce) · [Trusted CLI](QUICKJS_PROBE.md#reproduce) · [Evaluator](QUICKJS_INTEGRATION.md#reproduce)

Place the Python archive and its bundle under `.native-work/inputs/`. Place the Cosign executable under `.native-work/tools/`. Both folders are ignored by Git.

| File | SHA-256 |
| --- | --- |
| `python-3.14.10-aarch64-linux-android.tar.gz` | `423c80b957330cf0ebb92b9b20f2294c292144a441bdb0ceb8c69d14928e569b` |
| `python-3.14.10-aarch64-linux-android.tar.gz.sigstore` | `bbd27cdf1fe4e91707b3bdadaf31b831ec27c7df03dd1e588c32bafd5780e732` |
| `cosign-windows-amd64.exe` from Cosign v3.1.6 | `0a5abb35f16b18266d6f3991cb69f8933c4449c1eafb475ae57bde554b273ddf` |

The Python and Cosign executable digests are published by their upstream projects. The bundle digest records the file used for signature verification. Check the Cosign executable's digest before invoking it. Then verify the archive against the expected PSF release signer. [CPython release](https://www.python.org/downloads/release/python-31410/) · [Archive and bundle](https://www.python.org/ftp/python/3.14.10/) · [Cosign release assets](https://github.com/sigstore/cosign/releases/expanded_assets/v3.1.6) · [PSF signer identities](https://www.python.org/downloads/metadata/sigstore/)

```powershell
$archive = '.native-work/inputs/python-3.14.10-aarch64-linux-android.tar.gz'
.\.native-work\tools\cosign-windows-amd64.exe verify-blob --bundle "$archive.sigstore" --certificate-identity 'hugo@python.org' --certificate-oidc-issuer 'https://github.com/login/oauth' $archive
```

The APK retains the archive's `lib/python3.14/LICENSE.txt` covering CPython and its bundled notices. The PSF Android build includes native support libraries. The probe carries the original Python and support libraries, including OpenSSL 3.5.9 (Apache-2.0) and SQLite 3.53.4 (public domain), for offline testing. Cosign is Apache-2.0 and stays on the build host. Distribution and the planned OpenSSL update remain separate. [Pinned CPython build recipe](https://github.com/python/cpython/blob/v3.14.10/Android/android.py) · [OpenSSL license](https://openssl-library.org/license/) · [SQLite copyright](https://sqlite.org/copyright.html) · [Cosign license](https://github.com/sigstore/cosign/blob/v3.1.6/LICENSE)

## Build and run

For Phase 1.2B.4 and later, also stage the pinned wheels listed in the [engine probe reproduction guide](ENGINE_PROBE.md#reproduce).

Use the Gradle wrapper from the repository root. Point the current PowerShell process at a full JDK 25 that contains `bin/jlink.exe` before running it. The preflight machine also has a VS Code JRE that matched the daemon's version rule but lacked this tool.

```powershell
$probeJdk = Join-Path $env:USERPROFILE '.gradle\jdks\eclipse_adoptium-25-amd64-windows.2'
$previousJavaHome = $env:JAVA_HOME
try {
    $env:JAVA_HOME = $probeJdk
    .\gradlew.bat :app:assembleDebug --offline --no-daemon --max-workers=2 '-Dorg.gradle.java.installations.auto-detect=false' "-Dorg.gradle.java.installations.paths=$probeJdk"
} finally {
    $env:JAVA_HOME = $previousJavaHome
}
```

Gradle invokes the [native preparation script](../tools/native-probe/Prepare-Probe.ps1) for debug builds. Its declared inputs include the archive, probe sources and pinned NDK toolchain. It checks the archive digest again, stages CPython and builds the JNI bridge and ARM64 position-independent helper with NDK Clang. Generated libraries and assets go under `app/build/generated/pythonProbe/`, with extraction under `app/build/tmp/pythonProbe/`. The installer extracts the helper to `nativeLibraryDir`. Python standard-library files are private app assets.

On the authorized ARM64 device, install `app/build/outputs/apk/debug/app-debug.apk` with `adb -d install -r`. Open **Downwind Python Probe**, tap **Run Probe**, and wait for the result. Tap it again without restarting the application. The report should show the same PID, run 2 and a reused interpreter. The expected child behavior is separate stdout and stderr, exit codes 0 and 7, a killed and reaped timed-out child, and a successful launch afterward. Filter Logcat by the app PID and tag `DownwindProbe` for detailed results.
