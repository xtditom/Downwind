param(
    [Parameter(Mandatory)][string]$SourceArchive,
    [Parameter(Mandatory)][string]$ExportMap,
    [Parameter(Mandatory)][string]$Toolchain,
    [Parameter(Mandatory)][string]$Scratch,
    [Parameter(Mandatory)][string]$Library
)

$ErrorActionPreference = 'Stop'
$revision = 'ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed'
$sourceHash = '3d5a8705df6a2b1b5ba93641711682872570c3722c210f99e4f68979f3f9dadf'
if ((Get-FileHash -LiteralPath $SourceArchive).Hash -ne $sourceHash) { throw 'Evaluator source digest differs' }

$workspace = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$source = Join-Path $Scratch "quickjs-$revision"
& tar.exe -xf $SourceArchive -C $Scratch
if ($LASTEXITCODE) { throw 'Could not extract the verified evaluator source' }
$relative = [IO.Path]::GetRelativePath($workspace, $source).Replace('\', '/')
$patch = Join-Path $PSScriptRoot 'quickjs-allocation.patch'
& git -C $workspace apply --whitespace=error --directory=$relative -- $patch
if ($LASTEXITCODE) { throw 'Could not apply the local allocation diagnostics' }

$map = Join-Path $Scratch 'diagnostic-evaluator.map'
$baseMap = [IO.File]::ReadAllText($ExportMap)
$global = '    global:'
if (!$baseMap.Contains($global)) { throw 'Unexpected evaluator export map' }
[IO.File]::WriteAllText($map, $baseMap.Replace($global, "$global`n        Downwind_GetAllocationStats;"))
$bin = Join-Path $Toolchain 'bin'
$sources = @('quickjs.c', 'dtoa.c', 'libregexp.c', 'libunicode.c') | ForEach-Object { Join-Path $source $_ }
& (Join-Path $bin 'clang.exe') '--target=aarch64-linux-android29' '-D_GNU_SOURCE' '-DBUILDING_QJS_SHARED' '-DNDEBUG' `
    '-Os' '-fPIC' '-fvisibility=hidden' '-ffunction-sections' '-fdata-sections' '-fstack-protector-strong' '-D_FORTIFY_SOURCE=2' `
    '-shared' '-Wl,--no-undefined,--gc-sections,-z,max-page-size=16384,-z,relro,-z,now,-z,noexecstack' `
    '-Wl,-soname,libdownwind_quickjs.so' "-Wl,--version-script,$map" '-I' $source '-I' $PSScriptRoot @sources '-lm' '-o' $Library
if ($LASTEXITCODE) { throw 'Local evaluator compilation failed' }

$nm = Join-Path $bin 'llvm-nm.exe'
$symbols = @(& $nm -D --defined-only --format=posix $Library)
if ($LASTEXITCODE) { throw 'Could not read evaluator exports' }
$exports = @($symbols | ForEach-Object { ($_ -split '\s+')[0] } | Sort-Object)
$expected = @([regex]::Matches([IO.File]::ReadAllText($map), '(?m)^\s+((?:JS_|Downwind_)\w+);') |
    ForEach-Object { $_.Groups[1].Value } | Sort-Object)
if (($exports -join '|') -cne ($expected -join '|')) { throw 'Unexpected local evaluator exports' }
$imports = @(& $nm -D --undefined-only --format=posix $Library)
if ($LASTEXITCODE -or ($imports -match '^(__)?(dlopen|dlsym|socket|connect|execve|posix_spawn|fopen|open|openat|readlink)(@|\s)')) {
    throw 'Unexpected evaluator imports'
}
& (Join-Path $bin 'llvm-strip.exe') --strip-unneeded $Library
if ($LASTEXITCODE) { throw 'Could not strip the evaluator' }

$elf = @(& (Join-Path $bin 'llvm-readelf.exe') -W -h -l -d $Library)
$segments = @($elf -match '^\s+LOAD\s')
$needed = @($elf | ForEach-Object { if ($_ -match '\(NEEDED\).*\[([^]]+)\]') { $Matches[1] } } | Sort-Object)
if ($LASTEXITCODE -or !($elf -match 'Class:\s+ELF64') -or !($elf -match 'Machine:\s+AArch64') -or
    !($elf -match '\(SONAME\).*\[libdownwind_quickjs\.so\]') -or
    !$segments.Count -or ($segments -notmatch '\s0x4000\s*$') -or ($segments -match '\sRW\s*E\s') -or
    !($elf -match '^\s+GNU_STACK.*\sRW\s') -or !($elf -match '^\s+GNU_RELRO\s') -or
    !($elf -match 'BIND_NOW') -or ($elf -match '\(TEXTREL\)') -or
    (($needed -join '|') -cne 'libc.so|libdl.so|libm.so')) { throw 'Evaluator ELF verification failed' }
$elf | Set-Content -LiteralPath (Join-Path $Scratch 'diagnostic-evaluator-elf.txt')
$exports | Set-Content -LiteralPath (Join-Path $Scratch 'diagnostic-evaluator-exports.txt')
"Verified diagnostic evaluator at $revision, $($exports.Count) exports, SHA-256 $((Get-FileHash -LiteralPath $Library).Hash)"
