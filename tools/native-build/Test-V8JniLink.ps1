[CmdletBinding(DefaultParameterSetName = 'Link')]
param(
    [Parameter(Mandatory, ParameterSetName = 'Link')]
    [Parameter(Mandatory, ParameterSetName = 'Device')][string]$Candidate,
    [Parameter(Mandatory)][string]$Ndk,
    [Parameter(ParameterSetName = 'Link')]
    [Parameter(ParameterSetName = 'Device')]
    [ValidateSet('GitHub9', 'GitHub10', 'XtVm10')][string]$CandidateBuild = 'GitHub9',
    [Parameter(ParameterSetName = 'Link')][switch]$AuditDeviceProbe,
    [Parameter(Mandatory, ParameterSetName = 'Device')][string]$DeviceSource,
    [Parameter(Mandatory, ParameterSetName = 'Device')][string]$DeviceJniLibs,
    [Parameter(Mandatory, ParameterSetName = 'Device')][string]$DeviceAssets,
    [Parameter(Mandatory, ParameterSetName = 'Device')][string]$DeviceFixtures,
    # Application builds stage the runtime and notices without the diagnostic fixtures.
    [Parameter(ParameterSetName = 'Device')][switch]$NoFixtures
)

$ErrorActionPreference = 'Stop'
$candidatePath = (Resolve-Path -LiteralPath $Candidate).Path
$ndkPath = (Resolve-Path -LiteralPath $Ndk).Path
$manifest = Join-Path $candidatePath 'SHA256SUMS'
$libnode = Join-Path $candidatePath 'lib/arm64-v8a/libnode.so'
$include = Join-Path $candidatePath 'include'
$stageDevice = $PSCmdlet.ParameterSetName -eq 'Device'
$device = $stageDevice -or $AuditDeviceProbe
$pins = @{
    GitHub9 = @{
        Library = '17d62cfd8a1bb16178a63b3a88db161973fe9837d6e251ebefdca1d31d09dad5'
        Manifest = '45d267a942470e5e1eda66571280c045d975a292a8c025b869d56503057ed395'
        Bytes = 104593640
    }
    GitHub10 = @{
        Library = '926324570d395c7caa23e272c550a295c08cdf51145227262288c8aee2846488'
        Manifest = '8cd9f7fef6557f2ed4b7d3cef1a9eb39ade4345267b18d6c2ddb2db052f30394'
        Bytes = 104642792
    }
    XtVm10 = @{
        Library = '6ce9505b3a553612e1df1cd9be022519e80a3240e9313630d33e9595a519199a'
        Manifest = '505170ae24ae0123cd5ef66be61ce334a2f10c376a11b0f7185f06490cbb8849'
        Bytes = 104642792
    }
}[$CandidateBuild]
if ((Get-FileHash -LiteralPath $manifest).Hash -ne $pins.Manifest -or
    (Get-FileHash -LiteralPath $libnode).Hash -ne $pins.Library -or
    (Get-Item -LiteralPath $libnode).Length -ne $pins.Bytes) {
    throw "Candidate does not match the pinned $CandidateBuild library and manifest."
}
$headerCount = 0
foreach ($entry in Get-Content -LiteralPath $manifest) {
    if ($entry -cmatch '^([a-f0-9]{64})  \./(include/.+|evidence/config\.gypi|evidence/source\.properties|licenses/.+)$') {
        $expected = $Matches[1]
        $name = $Matches[2]
        if ((Get-FileHash -LiteralPath (Join-Path $candidatePath $name)).Hash -ne $expected) {
            throw "Candidate input digest differs: $name"
        }
        if ($name.StartsWith('include/')) { $headerCount++ }
    }
}
if ($headerCount -ne 121 -or @(Get-ChildItem -LiteralPath $include -Recurse -File -Force).Count -ne $headerCount) {
    throw 'Unexpected candidate header tree.'
}
if ('Pkg.Revision = 28.2.13676358' -cnotin (Get-Content -LiteralPath (Join-Path $ndkPath 'source.properties'))) {
    throw 'Expected Android NDK r28c (28.2.13676358).'
}

function Invoke-NdkTool {
    param([string]$Name, [string[]]$Arguments)
    & (Join-Path $bin "$Name.exe") @Arguments
    if ($LASTEXITCODE) { throw "$Name exited with code $LASTEXITCODE." }
}

$workspace = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$scratch = Join-Path $workspace ".native-work/v8-jni-bridge/$([Guid]::NewGuid().ToString('N'))"
$null = New-Item -ItemType Directory -Path $scratch
$tools = Join-Path $ndkPath 'toolchains/llvm/prebuilt/windows-x86_64'
$bin = Join-Path $tools 'bin'
$stubs = Join-Path $tools 'sysroot/usr/lib/aarch64-linux-android/29'
$target = @('--driver-mode=g++', '--target=aarch64-linux-android29')
$name = 'libdownwind_v8_link_probe.so'
$logLibrary = @()
$allocatorFlags = @()
if ($device) {
    $name = 'libdownwind_v8_device_probe.so'
    $logLibrary = @('-llog')
    # Use baseline ARM64 instructions for allocator atomics instead of the
    # outlined compiler-rt helper that brings a weak memfd_create import.
    $allocatorFlags = @('-mno-outline-atomics')
}
$output = Join-Path $scratch $name
$object = Join-Path $scratch 'v8_jni_link_probe.o'
$source = if ($stageDevice) { $DeviceSource } elseif ($AuditDeviceProbe) {
    Join-Path $PSScriptRoot 'v8_device_probe.cpp'
} else {
    Join-Path $PSScriptRoot 'v8_jni_link_probe.cpp'
}
Invoke-NdkTool clang @('--version') | Set-Content "$scratch/clang-version.txt"
Invoke-NdkTool clang ($target + @(
    '-std=gnu++20', '-fno-exceptions', '-fno-rtti', '-fno-strict-aliasing', '-DNDEBUG',
    '-DV8_TARGET_ARCH_ARM64', '-DV8_HAVE_TARGET_OS', '-DV8_TARGET_OS_ANDROID',
    '-DV8_PROMISE_INTERNAL_FIELD_COUNT=1',
    '-O2', '-fPIC', '-fvisibility=hidden', '-fvisibility-inlines-hidden',
    '-fstack-protector-strong', '-D_FORTIFY_SOURCE=2', '-Wall', '-Wextra', '-Werror',
    '-isystem', $include, '-c', $source, '-o', $object
) + $allocatorFlags)
Invoke-NdkTool clang ($target + @(
    '-nostdlib++', '-shared', '-Wl,-z,defs,--no-allow-shlib-undefined',
    '-Wl,-z,max-page-size=16384,-z,relro,-z,now,-z,noexecstack,--build-id=sha1',
    "-Wl,-soname,$name", $object, $libnode, '-o', $output
) + $logLibrary)

$elf = @(Invoke-NdkTool llvm-readelf @('-W', '-h', '-l', '-d', '--notes', '--dyn-syms', $output))
$elf | Set-Content "$scratch/elf.txt"
$needed = @($elf | ForEach-Object { if ($_ -match '\(NEEDED\).*\[([^]]+)\]') { $Matches[1] } } | Sort-Object)
$segments = @($elf -match '^\s+LOAD\s')
$expectedNeeded = if ($device) { 'libc.so|libdl.so|liblog.so|libm.so|libnode.so' } else { 'libc.so|libdl.so|libm.so|libnode.so' }
if (!($elf -match 'Class:\s+ELF64') -or !($elf -match 'Machine:\s+AArch64') -or
    !($elf -match 'Type:\s+DYN') -or !($elf -match "\(SONAME\).*\[$([regex]::Escape($name))\]") -or
    (($needed -join '|') -cne $expectedNeeded) -or
    !$segments.Count -or !($elf -match '^\s+GNU_STACK.*\sRW\s+0x[a-f0-9]+\s*$') -or
    !($elf -match '^\s+GNU_RELRO\s') -or !($elf -match '\(FLAGS_1\).*\bNOW\b') -or
    ($elf -match '\((?:RPATH|RUNPATH|TEXTREL)\)|\bPIE\b|\bTEXTREL\b|^\s+INTERP\s')) {
    throw 'Bridge ELF type, hardening, or dependency closure differs from the expected result.'
}
foreach ($segment in $segments) {
    if ($segment -notmatch '^\s+LOAD\s+0x([a-f0-9]+)\s+0x([a-f0-9]+)\s+\S+\s+\S+\s+\S+\s+([RWE ]+)\s+0x([a-f0-9]+)\s*$') {
        throw "Unexpected LOAD row: $segment"
    }
    $offset = [Convert]::ToInt64($Matches[1], 16)
    $address = [Convert]::ToInt64($Matches[2], 16)
    if ([Convert]::ToInt64($Matches[4], 16) -lt 16384 -or ($address - $offset) % 16384 -ne 0 -or
        $Matches[3] -match 'W.*E|E.*W') { throw "Unsafe LOAD row: $segment" }
}

$symbolRow = '^\s*\d+:\s+[a-f0-9]+\s+\d+\s+\S+\s+(?:GLOBAL|WEAK)\s+(?:DEFAULT|PROTECTED)\s+(\S+)\s+(\S+)'
$imports = @($elf | ForEach-Object {
    if ($_ -match $symbolRow -and $Matches[1] -eq 'UND') { $Matches[2] }
})
$exports = @($elf | ForEach-Object {
    if ($_ -match $symbolRow -and $Matches[1] -ne 'UND') { $Matches[2] }
})
$expectedExport = if ($device) { 'Java_me_ditom_downwind_probe_V8DeviceProbe_nativeEvaluate' } else {
    'Java_me_ditom_downwind_probe_V8LinkProbe_nativeCheck'
}
if (($exports -join '|') -cne $expectedExport) {
    throw 'Bridge JNI export surface differs.'
}
$resolved = foreach ($provider in $needed) {
    $path = if ($provider -ceq 'libnode.so') { $libnode } else { Join-Path $stubs $provider }
    $provided = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($row in Invoke-NdkTool llvm-readelf @('-W', '--dyn-syms', $path)) {
        if ($row -match $symbolRow -and $Matches[1] -ne 'UND') {
            $symbol = $Matches[2]
            if ($symbol.Contains('@@')) { $null = $provided.Add(($symbol -split '@@')[0]) }
            $null = $provided.Add($symbol.Replace('@@', '@'))
        }
    }
    foreach ($import in $imports) { if ($provided.Contains($import)) { "$import $provider" } }
}
foreach ($import in $imports) {
    $expectedProvider = if ($import -cmatch '^_ZNK?2v8') { 'libnode.so' } elseif ($import.StartsWith('__android_log_')) {
        'liblog.so'
    } else { 'libc.so' }
    $providers = @($resolved | Where-Object { $_.StartsWith("$import ", [StringComparison]::Ordinal) })
    if ($providers.Count -ne 1 -or $providers[0] -cne "$import $expectedProvider") {
        throw "Unexpected resolution for $import."
    }
}
if (!$imports.Count -or '_ZN2v82V810InitializeEi' -cnotin $imports) {
    throw 'Missing V8 initialization import.'
}
$resolved | Sort-Object | Set-Content "$scratch/resolved-imports.txt"
"Linked and audited $($imports.Count) imports in $output"
"SHA-256: $((Get-FileHash -LiteralPath $output).Hash.ToLowerInvariant())"
if ($stageDevice) {
    $arm64 = Join-Path $DeviceJniLibs 'arm64-v8a'
    $notices = Join-Path $DeviceAssets 'v8-device-licenses'
    $null = New-Item -ItemType Directory -Path $arm64, $notices -Force
    Copy-Item -LiteralPath $libnode, $output -Destination $arm64
    foreach ($entry in Get-Content -LiteralPath $manifest) {
        if ($entry -cmatch '^[a-f0-9]{64}  \./licenses/([^/]+)$') {
            Copy-Item -LiteralPath (Join-Path $candidatePath "licenses/$($Matches[1])") -Destination $notices
        }
    }
}
if ($stageDevice -and -not $NoFixtures) {
    $fixtureAssets = Join-Path $DeviceAssets 'v8-device-fixtures'
    $null = New-Item -ItemType Directory -Path $fixtureAssets -Force
    $digests = @{
        'small.js' = 'b0a7d5ddcef4135a1e81bf2b3dd2499a28311b34458a8c2f21c84effcedab6e7'
        'packed-table.js' = '25eb848b67bfee15ec61de0a764615b7071bcb56e833d9d6cfda663b375058cd'
        'object-records.js' = '20fe888ab5b092e00596ab3d82fb098ea72d1405860800a0ac65bfc54a19a686'
        'structured.js' = '1126877694966d3764765f5d09d49d3789b6e3b8eec9c51529e053ac8223b30d'
    }
    foreach ($fixture in $digests.Keys) {
        $file = Join-Path $DeviceFixtures $fixture
        if ((Get-FileHash -LiteralPath $file).Hash -ine $digests[$fixture]) { throw "Unexpected fixture input: $fixture" }
        Copy-Item -LiteralPath $file -Destination $fixtureAssets
    }
}
