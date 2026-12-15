param(
    [Parameter(Mandatory)][string]$Archive,
    [Parameter(Mandatory)][string]$MediaArchive,
    [Parameter(Mandatory)][string]$QuickJsArchive,
    [Parameter(Mandatory)][string]$EvaluatorArchive,
    [string]$EvaluatorSource,
    [string]$EvaluatorExports,
    [Parameter(Mandatory)][string]$OpenSslArchive,
    [Parameter(Mandatory)][string]$PythonWheels,
    [Parameter(Mandatory)][string]$MediaFixtures,
    [Parameter(Mandatory)][string]$Toolchain,
    [Parameter(Mandatory)][string]$JniLibs,
    [Parameter(Mandatory)][string]$Assets,
    [Parameter(Mandatory)][string]$Scratch,
    # Application builds package the engine only: no probe scripts, probe executables or fixtures.
    [switch]$Production
)

$ErrorActionPreference = 'Stop'
$expectedHash = '423c80b957330cf0ebb92b9b20f2294c292144a441bdb0ceb8c69d14928e569b'
if ((Get-FileHash -LiteralPath $Archive -Algorithm SHA256).Hash -ne $expectedHash) {
    throw 'CPython archive SHA-256 does not match the pinned upstream digest.'
}

$workspace = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..\..')).Path
$buildRoot = [IO.Path]::GetFullPath((Join-Path $workspace 'app\build'))
foreach ($outputPath in @($JniLibs, $Assets, $Scratch)) {
    $absolutePath = [IO.Path]::GetFullPath($outputPath)
    if (-not $absolutePath.StartsWith("$buildRoot\", [StringComparison]::OrdinalIgnoreCase)) {
        throw "Generated output must be under app/build. Received $outputPath"
    }
    $currentPath = $absolutePath
    while ($currentPath.Length -ge $workspace.Length) {
        if ((Test-Path -LiteralPath $currentPath) -and
            ((Get-Item -LiteralPath $currentPath -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw "Generated output cannot use a reparse point. Found $currentPath"
        }
        $currentPath = Split-Path -Parent $currentPath
    }
    if (Test-Path -LiteralPath $absolutePath) {
        Remove-Item -LiteralPath (Resolve-Path -LiteralPath $absolutePath).Path -Recurse -Force
    }
    New-Item -ItemType Directory -Path $absolutePath | Out-Null
}

$clang = Join-Path $Toolchain 'bin\clang.exe'
$verifiedMedia = Join-Path $Scratch 'media'
$verifiedQuickJs = Join-Path $Scratch 'quickjs'
$verifiedEvaluator = Join-Path $Scratch 'quickjs-evaluator'
$verifiedOpenSsl = Join-Path $Scratch 'openssl'
& (Join-Path $PSScriptRoot 'Verify-MediaArtifact.ps1') -Archive $MediaArchive -Destination $verifiedMedia
& (Join-Path $PSScriptRoot 'Verify-MediaArtifact.ps1') -Engine quickjs -Archive $QuickJsArchive -Destination $verifiedQuickJs
& (Join-Path $PSScriptRoot 'Verify-MediaArtifact.ps1') -Engine quickjs-evaluator -Archive $EvaluatorArchive -Destination $verifiedEvaluator
& (Join-Path $PSScriptRoot 'Verify-MediaArtifact.ps1') -Engine openssl -Archive $OpenSslArchive -Destination $verifiedOpenSsl
$upstreamLibraries = @('libpython3.14.so', 'libsqlite3_python.so')
$archivePaths = @('./prefix/include/python3.14', './prefix/lib/python3.14')
$archivePaths += $upstreamLibraries | ForEach-Object { "./prefix/lib/$_" }
& tar.exe -xf $Archive -C $Scratch @archivePaths
if ($LASTEXITCODE -ne 0) { throw 'Could not extract the pinned CPython embedding package.' }

$prefix = Join-Path $Scratch 'prefix'
$arm64 = Join-Path $JniLibs 'arm64-v8a'
New-Item -ItemType Directory -Path $arm64 | Out-Null
foreach ($library in $upstreamLibraries) {
    Copy-Item -LiteralPath (Join-Path $prefix "lib\$library") -Destination $arm64
}
foreach ($library in @('libcrypto_python.so', 'libssl_python.so')) {
    Copy-Item -LiteralPath (Join-Path $verifiedOpenSsl "lib/arm64-v8a/$library") -Destination $arm64
}
Get-ChildItem -LiteralPath (Join-Path $verifiedMedia 'lib/arm64-v8a') -File | ForEach-Object {
    Copy-Item -LiteralPath $_.FullName -Destination $arm64
}
if (-not $Production) {
    Copy-Item -LiteralPath (Join-Path $verifiedQuickJs 'lib/arm64-v8a/libqjs.so') -Destination $arm64
}
# The QuickJS-NG evaluator serves only the debug probes.
if (-not $Production) {
    $evaluator = Join-Path $arm64 'libdownwind_quickjs.so'
    $evaluatorFlags = @()
    if ($EvaluatorSource) {
        & (Join-Path $PSScriptRoot 'Build-DiagnosticEvaluator.ps1') -SourceArchive $EvaluatorSource `
            -ExportMap $EvaluatorExports -Toolchain $Toolchain -Scratch $Scratch -Library $evaluator
        $evaluatorFlags += '-DDOWNWIND_ALLOCATION_DIAGNOSTICS'
    } else {
        Copy-Item -LiteralPath (Join-Path $verifiedEvaluator 'lib/arm64-v8a/libdownwind_quickjs.so') -Destination $evaluator
    }
}

$pythonAssets = Join-Path $Assets 'python-probe'
$pythonLib = Join-Path $pythonAssets 'lib'
New-Item -ItemType Directory -Path $pythonLib -Force | Out-Null
Copy-Item -LiteralPath (Join-Path $prefix 'lib\python3.14') -Destination $pythonLib -Recurse
$wheelPayload = (New-Item -ItemType Directory -Path (Join-Path $Scratch 'python-wheels')).FullName
& (Join-Path $PSScriptRoot 'Prepare-PythonWheels.ps1') -WheelDirectory $PythonWheels -PythonLibrary $wheelPayload
# Android's default asset filters omit underscore-prefixed directories in both layouts.
$stdlib = Join-Path $pythonLib 'python3.14'
foreach ($relative in @('zipfile/_path', 'compression/_common')) {
    $target = Join-Path $wheelPayload $relative
    [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($target)) | Out-Null
    Copy-Item -LiteralPath (Join-Path $stdlib $relative) -Destination $target -Recurse
}
[IO.Compression.ZipFile]::CreateFromDirectory($wheelPayload, (Join-Path $Assets 'python-wheels.zip'),
    [IO.Compression.CompressionLevel]::NoCompression, $false)
if ($Production) {
    # CPython's own test suite and desktop tools: nothing in the engine imports them.
    foreach ($unused in @('test', 'idlelib', 'turtledemo', 'tkinter')) {
        $path = Join-Path $stdlib $unused
        if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path -Recurse -Force }
    }
    # Documentation text for help() and CPython's own build files (Makefile, Setup, makesetup, config.c). Neither is
    # code: nothing imports them, and an engine update cannot need them. Importable modules and extension modules stay.
    $docs = Join-Path $stdlib 'pydoc_data'
    if (Test-Path -LiteralPath $docs) { Remove-Item -LiteralPath $docs -Recurse -Force }
    Get-ChildItem -LiteralPath $stdlib -Directory -Filter 'config-3.14-*' | Remove-Item -Recurse -Force
    # Its extension modules for that suite, which are native code that would otherwise ship unused.
    Get-ChildItem -LiteralPath (Join-Path $stdlib 'lib-dynload') -File |
        Where-Object Name -Match '^(_test|_xxtestfuzz|_ctypes_test|xxlimited|xxsubtype)' |
        Remove-Item -Force
}
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'downwind_ejs.py') -Destination $stdlib
foreach ($module in @('downwind_transfer.py', 'downwind_https.py', 'downwind_media.py')) {
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot $module) -Destination $stdlib
}
if (-not $Production) {
    foreach ($script in @('probe.py', 'media_probe.py', 'javascript_subprocess.py', 'tls_probe.py', 'https_probe.py',
            'engine_probe.py', 'isolated_engine_probe.py', 'downwind_https_checks.py')) {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot $script) -Destination $pythonAssets
    }
    foreach ($module in @('downwind_transfer_fixture.py', 'downwind_transfer_controlled.py')) {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot $module) -Destination $stdlib
    }
    & (Join-Path $PSScriptRoot 'New-TlsFixtures.ps1') -Destination (Join-Path $Assets 'tls-probe')
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'javascript-probe') -Destination $Assets -Recurse
    $fixtures = (New-Item -ItemType Directory -Path (Join-Path $pythonAssets 'media-fixtures')).FullName
    foreach ($fixture in @('h264.mp4', 'aac.m4a', 'vp9.webm', 'opus.webm', 'combined.mp4', 'aac.mp4', 'av1.mp4')) {
        Copy-Item -LiteralPath (Join-Path $MediaFixtures $fixture) -Destination $fixtures
    }
    Copy-Item -LiteralPath (Join-Path $verifiedQuickJs 'licenses') -Destination (Join-Path $Assets 'quickjs-licenses') -Recurse
    Copy-Item -LiteralPath (Join-Path $verifiedEvaluator 'licenses') -Destination (Join-Path $Assets 'quickjs-evaluator-licenses') -Recurse
}
Copy-Item -LiteralPath (Join-Path $verifiedMedia 'licenses') -Destination (Join-Path $Assets 'ffmpeg-licenses') -Recurse
Copy-Item -LiteralPath (Join-Path $verifiedOpenSsl 'licenses') -Destination (Join-Path $Assets 'openssl-licenses') -Recurse

$flags = @('--target=aarch64-linux-android29', '-O2', '-Wall', '-Wextra', '-Werror')
& $clang @flags '-shared' '-fPIC' '-I' (Join-Path $prefix 'include\python3.14') (Join-Path $PSScriptRoot 'python_bridge.c') (Join-Path $arm64 'libpython3.14.so') '-o' (Join-Path $arm64 'libdownwind_python_probe.so')
if ($LASTEXITCODE -ne 0) { throw 'JNI bridge compilation failed.' }
if (-not $Production) {
    & $clang @flags '-fPIE' '-pie' (Join-Path $PSScriptRoot 'probe_child.c') '-o' (Join-Path $arm64 'libdownwind_probe_child.so')
    if ($LASTEXITCODE -ne 0) { throw 'Probe executable compilation failed.' }
    & $clang @flags '-shared' '-fPIC' '-Wl,-z,max-page-size=16384,-z,relro,-z,now,-z,noexecstack' (Join-Path $PSScriptRoot 'isolation_probe.c') '-o' (Join-Path $arm64 'libdownwind_isolation_probe.so')
    if ($LASTEXITCODE -ne 0) { throw 'Isolation probe JNI compilation failed.' }
}
if (-not $Production) {
    $hardening = @('-fvisibility=hidden', '-fstack-protector-strong', '-D_FORTIFY_SOURCE=2',
        '-Wl,--no-undefined,-z,max-page-size=16384,-z,relro,-z,now,-z,noexecstack,-soname,libdownwind_evaluator_jni.so')
    & $clang @flags @hardening @evaluatorFlags '-shared' '-fPIC' '-I' (Join-Path $verifiedEvaluator 'include') (Join-Path $PSScriptRoot 'quickjs_evaluator_jni.c') $evaluator '-llog' '-o' (Join-Path $arm64 'libdownwind_evaluator_jni.so')
    if ($LASTEXITCODE -ne 0) { throw 'Evaluator JNI compilation failed.' }
}
