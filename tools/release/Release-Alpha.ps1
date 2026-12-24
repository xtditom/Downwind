<#
.SYNOPSIS
  Builds, signs and verifies a Downwind release candidate on this machine. Dry run by default.

.DESCRIPTION
  Steps: preflight checks, build inputs check, tests and the release build, zipalign (16 KB), apksigner,
  signer check, APK and 16 KB checks, checksums and the release manifest.

  Without -Execute nothing is built or signed: the script runs the preflight, checks that the tools and the
  keystore exist, and prints what it would do.

  It never creates a key, never commits, tags, pushes or publishes. Passwords are read from a hidden prompt (or
  from DOWNWIND_KEYSTORE_PASSWORD / DOWNWIND_KEY_PASSWORD in your session) and given to apksigner through
  environment variables of its own process only; they are never written to disk or printed.

  -RehearsalWithDebugKey signs with the existing Android debug key into a folder marked REHEARSAL, to prove the
  pipeline without the release key. Such output is never a release.

.EXAMPLE
  pwsh tools/release/Release-Alpha.ps1 -Keystore D:\keys\downwind-release.p12 -KeyAlias downwind        # dry run
  pwsh tools/release/Release-Alpha.ps1 -Keystore D:\keys\downwind-release.p12 -KeyAlias downwind -Execute
#>
[CmdletBinding()]
param(
    [string]$Keystore,
    [string]$KeyAlias = 'downwind',
    [switch]$Execute,
    [switch]$SkipBuild,
    [switch]$RehearsalWithDebugKey,
    [switch]$AllowDateMismatch
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../..").Path
Set-Location $root
$problems = New-Object System.Collections.Generic.List[string]
function Fail($m) { $script:problems.Add($m); Write-Host "  FAIL  $m" -ForegroundColor Red }
function Ok($m) { Write-Host "  ok    $m" -ForegroundColor Green }
function Step($m) { Write-Host "`n== $m" -ForegroundColor Cyan }
function Run($file, [string[]]$arguments) {
    & $file @arguments
    if ($LASTEXITCODE -ne 0) { throw "$file failed with exit code $LASTEXITCODE" }
}

# ---- 1. Version from the one source -------------------------------------------------------------------------
Step 'Version'
$props = @{}
Get-Content gradle.properties | Where-Object { $_ -match '^\s*[^#=\s][^=]*=' } | ForEach-Object {
    $k, $v = $_ -split '=', 2; $props[$k.Trim()] = $v.Trim()
}
$name = $props['downwindVersionName']; $code = [int]$props['downwindVersionCode']
$m = [regex]::Match($name, '^(\d{2})\.([0-9a-f]{2})\.([0-9a-f]{2})-(alpha|beta|rc|stable)\.(\d+)$')
if (-not $m.Success) { Fail "version name '$name' is not YY.MM.DD-stage.revision (lowercase hex month and day, no suffix)" }
else {
    try {
        $date = [datetime]::new(2000 + [int]$m.Groups[1].Value, [Convert]::ToInt32($m.Groups[2].Value, 16), [Convert]::ToInt32($m.Groups[3].Value, 16))
        Ok "name $name = $($date.ToString('d MMMM yyyy', [cultureinfo]::InvariantCulture)), stage $($m.Groups[4].Value), revision $($m.Groups[5].Value); code $code"
        if ($date.Date -ne (Get-Date).Date -and -not $AllowDateMismatch) { Fail "the date in the name is not today; set the real release date in gradle.properties (or -AllowDateMismatch)" }
    } catch { Fail "the date in '$name' does not exist" }
}
$lastTag = (git tag --list 'v*' --sort=-creatordate | Select-Object -First 1)
if ($lastTag) {
    $old = (git show "${lastTag}:gradle.properties" | Select-String 'downwindVersionCode=(\d+)').Matches.Groups[1].Value
    if ($old -and $code -le [int]$old) { Fail "version code $code is not above $old of $lastTag" } else { Ok "code $code is above $old of $lastTag" }
    if ($lastTag -eq "v$name") { Fail "tag v$name already exists" }
} else { Ok 'no earlier release tag; the code only needs to be above every earlier internal build (1)'; if ($code -lt 2) { Fail 'code must be at least 2' } }

# ---- 2. Preflight ---------------------------------------------------------------------------------------------
Step 'Repository'
if ((git status --porcelain)) { Fail 'the working tree is not clean (commit or stash first)' } else { Ok 'working tree clean' }
if ((git rev-parse --abbrev-ref HEAD) -ne 'main') { Fail 'not on main' } else { Ok 'on main' }
git fetch --quiet origin 2>$null
if ((git rev-parse HEAD) -ne (git rev-parse origin/main 2>$null)) { Fail 'HEAD differs from origin/main (push first, so the tag matches published source)' } else { Ok 'HEAD equals origin/main' }
foreach ($f in 'LICENSE', 'PRIVACY.md', 'THIRD_PARTY_NOTICES.md', 'README.md', 'CHANGELOG.md') { if (-not (Test-Path $f)) { Fail "$f is missing" } }
if (-not (Select-String -Path CHANGELOG.md -Pattern ([regex]::Escape($name)) -Quiet)) { Fail "CHANGELOG.md has no entry for $name" } else { Ok 'CHANGELOG mentions this version' }
$notes = Join-Path $root "docs/releases/$name.notes.txt"
try { & "$PSScriptRoot/New-ReleaseManifest.ps1" -Notes $notes -NotesOnly; Ok "docs/releases/$name.notes.txt (the notes the app shows)" }
catch { Fail "$($_.Exception.Message) (docs/releases/$name.notes.txt: 1 to 20 lines of plain text, 300 characters each)" }
if (Select-String -Path CHANGELOG.md -Pattern '^## Unreleased' -Quiet) { Write-Host '  note  CHANGELOG still has an "Unreleased" heading; rename it to this version and date before release' -ForegroundColor Yellow }

Step 'Tools'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { (Select-String -Path local.properties -Pattern '^sdk.dir=(.*)$').Matches.Groups[1].Value -replace '\\\\', '\' -replace '\\:', ':' }
$bt = Get-ChildItem "$sdk/build-tools" -Directory | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
$aapt2 = Join-Path $bt.FullName 'aapt2.exe'
$zipalign = Join-Path $bt.FullName 'zipalign.exe'; $apksigner = Join-Path $bt.FullName 'apksigner.bat'; $dexdump = Join-Path $bt.FullName 'dexdump.exe'
foreach ($t in $zipalign, $apksigner, $dexdump, $aapt2) { if (Test-Path $t) { Ok (Split-Path $t -Leaf) + " ($($bt.Name))" } else { Fail "$t not found" } }
$studioJbr = 'C:\Program Files\Android\Android Studio\jbr'
# The Android Studio JBR has jlink; a plain JDK without it breaks the Android build (see docs/TESTING.md).
if (Test-Path $studioJbr) { $env:JAVA_HOME = $studioJbr }
if (-not $env:JAVA_HOME) { Fail 'JAVA_HOME is not set (the Android Studio JBR works)' } else { Ok "JAVA_HOME $env:JAVA_HOME" }

Step 'Signing key'
if ($RehearsalWithDebugKey) {
    $Keystore = Join-Path $HOME '.android\debug.keystore'; $KeyAlias = 'androiddebugkey'
    Write-Host '  REHEARSAL: signing with the Android debug key. The output is not a release.' -ForegroundColor Yellow
}
if (-not $Keystore) { Fail 'give -Keystore (the permanent release keystore outside the repository)' }
elseif (-not (Test-Path $Keystore)) { Fail "keystore not found: $Keystore" }
else {
    Ok "keystore found ($((Get-Item $Keystore).Length) bytes)"
    $full = (Resolve-Path $Keystore).Path
    if ($full.StartsWith($root, [StringComparison]::OrdinalIgnoreCase)) { Fail 'the keystore is inside the repository folder; keep it elsewhere' }
}

Step 'Build inputs'
Run python @('tools/build-inputs/build_inputs.py', 'verify', '--scope', 'release')

$outDir = Join-Path $root ("build/release/" + $(if ($RehearsalWithDebugKey) { "REHEARSAL-$name" } else { $name }))
if ($problems.Count) { Write-Host "`n$($problems.Count) problem(s); nothing was built or signed." -ForegroundColor Red; exit 1 }

if (-not $Execute) {
    Step 'Dry run: what -Execute would do'
    @("1. $(if ($SkipBuild) { 'reuse the existing unsigned release APK' } else { 'gradlew :app:testDebugUnitTest :app:assembleRelease :app:lintRelease (--no-daemon --no-configuration-cache)' })",
      '2. zipalign -P 16 -f, then apksigner sign (v2 and v3; v1 and v4 off)',
      '   (also copies the FFmpeg and OpenSSL engine ZIPs and the FFmpeg source from the build inputs, after checking their digests against tools/build-inputs/manifest.json, and LICENSE)',
      '3. apksigner verify --print-certs and a check that the signer is not the debug key',
      '4. tools/diagnostics/check_release_apk.py and tools/native-build/Test-ApkAlignment.ps1 on the signed APK',
      "5. write Downwind-$name-arm64-v8a.apk, SHA256SUMS.txt and release-manifest.json to $outDir",
      '6. print the summary to copy into STATUS and the release notes') | ForEach-Object { Write-Host "  $_" }
    Write-Host "`nDry run passed. Nothing was built, signed, committed, tagged or published." -ForegroundColor Green
    exit 0
}

# ---- 3. Build, sign, verify -------------------------------------------------------------------------------------
Step 'Passwords (hidden; used only for this run)'
function Plain($s) { [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)) }
if (-not $env:DOWNWIND_KEYSTORE_PASSWORD) { $env:DOWNWIND_KEYSTORE_PASSWORD = Plain (Read-Host 'Keystore password' -AsSecureString) }
if (-not $env:DOWNWIND_KEY_PASSWORD) { $kp = Read-Host 'Key password (Enter = same as keystore)' -AsSecureString; $env:DOWNWIND_KEY_PASSWORD = if ($kp.Length) { Plain $kp } else { $env:DOWNWIND_KEYSTORE_PASSWORD } }
try {
    $unsigned = Join-Path $root 'app/build/outputs/apk/release/app-release-unsigned.apk'
    if (-not $SkipBuild) {
        Step 'Build'
        Run "$root/gradlew.bat" @(':app:testDebugUnitTest', ':app:assembleRelease', ':app:lintRelease', '-q', '--console=plain', '--no-daemon', '--no-configuration-cache')
    }
    if (-not (Test-Path $unsigned)) { throw "unsigned APK not found: $unsigned" }
    New-Item -ItemType Directory -Force $outDir | Out-Null
    $final = Join-Path $outDir "Downwind-$name-arm64-v8a.apk"
    $aligned = Join-Path $outDir 'aligned.tmp.apk'
    Step 'Align and sign'
    Run $zipalign @('-P', '16', '-f', '4', $unsigned, $aligned)
    Run $apksigner @('sign', '--ks', $Keystore, '--ks-key-alias', $KeyAlias, '--ks-pass', 'env:DOWNWIND_KEYSTORE_PASSWORD', '--key-pass', 'env:DOWNWIND_KEY_PASSWORD',
        '--v1-signing-enabled', 'false', '--v2-signing-enabled', 'true', '--v4-signing-enabled', 'false', '--v3-signing-enabled', 'true', '--out', $final, $aligned)
    Remove-Item $aligned -Force

    Step 'Verify'
    $certs = & $apksigner verify --verbose --print-certs $final
    if ($LASTEXITCODE -ne 0) { throw 'apksigner verify failed' }
    $sha = ($certs | Select-String 'Signer #1 certificate SHA-256 digest: (\w+)').Matches.Groups[1].Value
    $dn = ($certs | Select-String 'Signer #1 certificate DN: (.*)').Matches.Groups[1].Value
    if (-not $sha) { throw 'could not read the signer certificate digest' }
    if (-not $RehearsalWithDebugKey -and $dn -match 'Android Debug') { throw 'the APK is signed with the debug key; refusing' }
    if ($RehearsalWithDebugKey -and $dn -notmatch 'Android Debug') { throw 'rehearsal expected the debug key' }
    Ok "signed by $dn, SHA-256 $sha"
    Run python @('tools/diagnostics/check_release_apk.py', $final, $dexdump)
    Run pwsh @('-NoProfile', '-File', 'tools/native-build/Test-ApkAlignment.ps1', $final)

    Step 'Checksums and manifest'
    $apkSha = (Get-FileHash $final -Algorithm SHA256).Hash.ToLowerInvariant()
    $apkName = Split-Path $final -Leaf
    $sums = @("$apkSha  $apkName")
    # The exact engine archives the APK was built from, and FFmpeg's source, ship as separate release assets.
    $manifest = Get-Content (Join-Path $root 'tools/build-inputs/manifest.json') -Raw | ConvertFrom-Json
    foreach ($id in 'ffmpeg-android-zip', 'openssl-android-zip', 'ffmpeg-source') {
        $entry = $manifest.inputs | Where-Object { $_.id -eq $id }
        $src = Join-Path $root ".native-work/$($entry.path)"
        $h = (Get-FileHash $src -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($h -ne $entry.sha256) { throw "$id does not match tools/build-inputs/manifest.json" }
        Copy-Item $src $outDir -Force
        $sums += "$h  $(Split-Path $src -Leaf)"
    }
    # The license text travels with the binary.
    Copy-Item (Join-Path $root 'LICENSE') $outDir -Force
    $sums += "$((Get-FileHash (Join-Path $outDir 'LICENSE') -Algorithm SHA256).Hash.ToLowerInvariant())  LICENSE"
    $sums | Set-Content (Join-Path $outDir 'SHA256SUMS.txt') -Encoding ascii
    & "$PSScriptRoot/New-ReleaseManifest.ps1" -Notes $notes -Apk $final -Aapt2 $aapt2 -VersionName $name -VersionCode $code `
        -ReleasedAt $date.ToString('yyyy-MM-dd') -Stage $m.Groups[4].Value -SignerSha256 $sha -SourceCommit (git rev-parse HEAD) `
        -Rehearsal:$RehearsalWithDebugKey -Out (Join-Path $outDir 'release-manifest.json')
    Write-Host "`nDone: $outDir" -ForegroundColor Green
    Write-Host "  $apkName  $((Get-Item $final).Length) bytes`n  SHA-256 $apkSha`n  signer  $sha`n  commit  $(git rev-parse --short HEAD)"
    Write-Host '  Next (each needs the owner''s approval): install-test the exact file, tag, push the tag, publish the pre-release (as a draft until every asset is attached).'
} finally {
    Remove-Item Env:DOWNWIND_KEYSTORE_PASSWORD, Env:DOWNWIND_KEY_PASSWORD -ErrorAction SilentlyContinue
}
