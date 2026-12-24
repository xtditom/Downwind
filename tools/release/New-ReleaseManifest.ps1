<#
.SYNOPSIS
  Writes release-manifest.json for one APK, or only checks the release notes file the manifest carries.

.DESCRIPTION
  The app reads this file to offer an update (docs/ARCHITECTURE.md, "App updates"), so its limits match
  appupdate/AppRelease.kt. The minimum Android version and the ABI are read from the APK itself. No key is used:
  Release-Alpha.ps1 passes the certificate digest it read from the signed file.

.EXAMPLE
  pwsh tools/release/New-ReleaseManifest.ps1 -Notes docs/releases/<name>.notes.txt -NotesOnly
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Notes,
    [switch]$NotesOnly,
    [string]$Apk,
    [string]$Aapt2,
    [string]$VersionName,
    [int]$VersionCode,
    [string]$ReleasedAt,
    [string]$Stage,
    [string]$SignerSha256,
    [string]$SourceCommit,
    [switch]$Rehearsal,
    [string]$Out
)
$ErrorActionPreference = 'Stop'

if (-not (Test-Path -LiteralPath $Notes)) { throw "release notes not found: $Notes" }
$lines = [string[]]@([IO.File]::ReadAllLines((Resolve-Path -LiteralPath $Notes).Path) | ForEach-Object { $_.Trim() } | Where-Object { $_ })
if (-not $lines.Count) { throw "$Notes is empty" }
if ($lines.Count -gt 20) { throw "$Notes has $($lines.Count) lines; at most 20" }
$long = @($lines | Where-Object { $_.Length -gt 300 })
if ($long.Count) { throw "$Notes has a line over 300 characters" }
if ($NotesOnly) { return }

foreach ($p in 'Apk', 'Aapt2', 'VersionName', 'VersionCode', 'ReleasedAt', 'Stage', 'SignerSha256', 'SourceCommit', 'Out') {
    if (-not (Get-Variable $p -ValueOnly)) { throw "-$p is required" }
}
$badging = & $Aapt2 dump badging $Apk
if ($LASTEXITCODE -ne 0) { throw 'aapt2 could not read the APK' }
$minSdk = [regex]::Match(($badging -join "`n"), "(?m)^(?:sdkVersion|minSdkVersion):'(\d+)'").Groups[1].Value
$native = [regex]::Match(($badging -join "`n"), "(?m)^native-code: (.*)$").Groups[1].Value
$abis = @([regex]::Matches($native, "'([^']+)'") | ForEach-Object { $_.Groups[1].Value })
if (-not $minSdk) { throw 'no minimum Android version in the APK' }
if ($abis.Count -ne 1) { throw "expected exactly one ABI in the APK, found: $($abis -join ', ')" }
$apkName = "Downwind-$VersionName-$($abis[0]).apk"
if ((Split-Path $Apk -Leaf) -ne $apkName) { throw "the APK must be named $apkName" }

[ordered]@{
    schema = 2
    versionName = $VersionName; versionCode = $VersionCode; releasedAt = $ReleasedAt; stage = $Stage
    apk = $apkName
    apkSha256 = (Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash.ToLowerInvariant()
    apkBytes = (Get-Item -LiteralPath $Apk).Length
    signerCertSha256 = $SignerSha256.ToLowerInvariant()
    minSdk = [int]$minSdk; abi = $abis[0]; notes = $lines
    sourceCommit = $SourceCommit; rehearsal = [bool]$Rehearsal
} | ConvertTo-Json | Set-Content -LiteralPath $Out -Encoding utf8
