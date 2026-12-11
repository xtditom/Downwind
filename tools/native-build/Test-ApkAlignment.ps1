<#
.SYNOPSIS
Checks a built APK for 16 KB page-size compatibility.

.DESCRIPTION
Runs zipalign's 16 KB check (zipalign -c -P 16 -v 4) and checks every ELF file under lib/ and every
other .so file inside the APK. Each LOAD segment must have an alignment of at least 0x4000, and its virtual
address and file offset must agree modulo 0x4000.

This is static evidence only. It does not show that the app runs on a 16 KB device.

.EXAMPLE
pwsh tools/native-build/Test-ApkAlignment.ps1 app/build/outputs/apk/internal/app-internal.apk
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)] [string] $Apk,
    [string] $Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }),
    [string] $Ndk = '28.2.13676358'
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$Apk = (Resolve-Path -LiteralPath $Apk).Path
$buildTools = Get-ChildItem (Join-Path $Sdk 'build-tools') -Directory |
    Sort-Object { [version]($_.Name -replace '-.*$', '') } | Select-Object -Last 1
if (-not $buildTools) { throw "No Android build tools under $Sdk" }
$zipalign = Join-Path $buildTools.FullName 'zipalign.exe'
$readelf = Join-Path $Sdk "ndk\$Ndk\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe"
foreach ($tool in $zipalign, $readelf) { if (-not (Test-Path -LiteralPath $tool)) { throw "Missing $tool" } }

$failures = [System.Collections.Generic.List[string]]::new()

& $zipalign -c -P 16 -v 4 $Apk | Out-Null
if ($LASTEXITCODE -ne 0) { $failures.Add('zipalign -c -P 16 reported misaligned entries') }

Add-Type -AssemblyName System.IO.Compression.FileSystem
$work = Join-Path ([System.IO.Path]::GetTempPath()) ("apk-alignment-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $work | Out-Null
$checked = 0
$zip = [System.IO.Compression.ZipFile]::OpenRead($Apk)
try {
    # Python extension modules ship under assets/ and are loaded at runtime too.
    foreach ($entry in $zip.Entries | Where-Object { ($_.FullName -like 'lib/*' -or $_.FullName -like '*.so') -and $_.Length -ge 4 }) {
        $file = Join-Path $work ([guid]::NewGuid())
        [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $file)
        $magic = [byte[]]::new(4)
        $stream = [System.IO.File]::OpenRead($file)
        try { $read = $stream.Read($magic, 0, 4) } finally { $stream.Dispose() }
        if ($read -ne 4 -or [BitConverter]::ToString($magic) -ne '7F-45-4C-46') { continue }
        $loads = @(& $readelf --wide --program-headers $file | Where-Object { $_ -match '^\s*LOAD\s' })
        if ($LASTEXITCODE -ne 0 -or $loads.Count -eq 0) { $failures.Add("$($entry.FullName): no LOAD segments"); continue }
        foreach ($line in $loads) {
            $fields = $line.Trim() -split '\s+'
            $offset = [Convert]::ToUInt64($fields[1], 16)
            $vaddr = [Convert]::ToUInt64($fields[2], 16)
            $align = [Convert]::ToUInt64($fields[-1], 16)
            if ($align -lt 0x4000 -or (($vaddr - $offset) % 0x4000) -ne 0) {
                $failures.Add("$($entry.FullName): LOAD offset $($fields[1]) vaddr $($fields[2]) align $($fields[-1])")
            }
        }
        $checked++
    }
} finally {
    $zip.Dispose()
    Remove-Item -LiteralPath $work -Recurse -Force
}

if ($checked -eq 0) { $failures.Add('No ELF files found') }
if ($failures.Count) {
    $failures | ForEach-Object { Write-Error $_ -ErrorAction Continue }
    exit 1
}
"16 KB alignment checks passed: zipalign -P 16 and $checked ELF files ($(Split-Path -Leaf $Apk))"
