<#
.SYNOPSIS
    OPTIONAL: encrypts, verifies, stages and decrypts the private build-input archives with GnuPG.

    The everyday backup is `python tools/build-inputs/build_inputs.py backup` and needs no passphrase. Use this
    helper only for material that should not be stored in the clear, and for the encrypted v1 archives.

.DESCRIPTION
    Works on the archives written by `build_inputs.py pack`. It never asks for, receives, logs or stores a
    passphrase: GnuPG itself asks for it (a pinentry window, or this console with -Loopback). The passphrase is
    therefore never in a command line, a variable, a file or this script.

    Modes
      Plan     Show what each other mode would read and write. Changes nothing. This is the default.
      Encrypt  Make <name>.tar.gz.gpg (AES-256, iterated and salted passphrase key) and its SHA-256 file in the
               encrypted work folder. The work folder must not be inside the cloud-ready folder or the repository.
      Verify   Check the encrypted files without the passphrase: SHA-256 against the recorded digest and the
               OpenPGP packet structure. Does not prove the passphrase works. Use Decrypt for that.
      Decrypt  Decrypt one archive into a folder you name (outside the cloud-ready folder and the repository),
               compare it with the recorded plaintext SHA-256, run build_inputs.py check and, with -Restore,
               restore its files into -RestoreTo.
      Stage    Copy only the approved files into the cloud-ready folder after re-verifying them. Asks for
               confirmation, never overwrites a version, marks the copies read-only. The plaintext .tar.gz is never
               copied. Run it only after the owner has authorized staging.

    Default folders are relative to the folder that contains the repository, so no machine path is recorded here.

.EXAMPLE
    pwsh -File tools/build-inputs/Protect-Archives.ps1                      # plan
    pwsh -File tools/build-inputs/Protect-Archives.ps1 -Mode Encrypt        # asks for the passphrase per archive
    pwsh -File tools/build-inputs/Protect-Archives.ps1 -Mode Verify
    pwsh -File tools/build-inputs/Protect-Archives.ps1 -Mode Decrypt -Name downwind-tier-c-e30-evidence-v1 -DecryptTo <empty folder>
    pwsh -File tools/build-inputs/Protect-Archives.ps1 -Mode Stage -WhatIf  # preview what would be copied
#>
[CmdletBinding(SupportsShouldProcess = $true, ConfirmImpact = 'High')]
param(
    [ValidateSet('Plan', 'Encrypt', 'Verify', 'Decrypt', 'Stage')]
    [string]$Mode = 'Plan',

    # Archive base names without extension, for example downwind-tier-a-release-inputs-v1. Default: every archive found.
    [string[]]$Name,

    # Folder with the plaintext archives and their sidecars (not synced).
    [string]$PrivateRoot,

    # Folder for encrypted files before staging (not synced). Default: <PrivateRoot>/encrypted
    [string]$WorkRoot,

    # The folder Google Drive for desktop will mirror. Default: <repo parent>/Downwind-cloud-backup
    [string]$CloudRoot,

    # Decrypt: where the plaintext archive is written.
    [string]$DecryptTo,

    # Decrypt: also restore the archive's files into -RestoreTo.
    [switch]$Restore,
    [string]$RestoreTo,

    # Ask for the passphrase in this console instead of a window (GnuPG loopback prompt).
    [switch]$Loopback,

    [string]$Gpg,
    [string]$Python = 'python'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$RepoRoot = (Resolve-Path (Join-Path (Join-Path $PSScriptRoot '..') '..')).Path
$Parent = Split-Path $RepoRoot -Parent
if (-not $PrivateRoot) { $PrivateRoot = Join-Path $Parent 'Downwind-private-backups' | Join-Path -ChildPath 'E31.0' }
if (-not $WorkRoot) { $WorkRoot = Join-Path $PrivateRoot 'encrypted' }
if (-not $CloudRoot) { $CloudRoot = Join-Path $Parent 'Downwind-cloud-backup' }
$Tool = Join-Path $PSScriptRoot 'build_inputs.py'

$CloudFolders = [ordered]@{
    'tier-a' = '01-Release-Build-Inputs'
    'tier-b' = '02-Experimental-Native-Builds'
    'tier-c' = '03-Development-Evidence'
}

function Get-FullPath([string]$Path) { [System.IO.Path]::GetFullPath($Path) }

function Test-Inside([string]$Child, [string]$Folder) {
    $c = (Get-FullPath $Child).TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
    $f = (Get-FullPath $Folder).TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
    return $c.StartsWith($f, [System.StringComparison]::OrdinalIgnoreCase)
}

function Find-Gpg {
    if ($Gpg) { return $Gpg }
    $found = Get-Command gpg -ErrorAction SilentlyContinue
    if ($found) { return $found.Source }
    foreach ($base in @($env:ProgramFiles, ${env:ProgramFiles(x86)})) {
        if ($base) {
            $candidate = Join-Path $base 'Git\usr\bin\gpg.exe'
            if (Test-Path $candidate) { return $candidate }
        }
    }
    throw 'GnuPG (gpg) was not found. Install it or pass -Gpg <path to gpg.exe>.'
}

function Get-RecordedDigest([string]$SidecarPath) {
    if (-not (Test-Path $SidecarPath)) { throw "Missing checksum file: $(Split-Path $SidecarPath -Leaf)" }
    $first = (Get-Content -LiteralPath $SidecarPath -TotalCount 1).Trim()
    $digest = ($first -split '\s+')[0].ToLowerInvariant()
    if ($digest -notmatch '^[0-9a-f]{64}$') { throw "Not a SHA-256 digest: $(Split-Path $SidecarPath -Leaf)" }
    return $digest
}

function Get-Digest([string]$Path) { (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant() }

function Assert-Digest([string]$Path, [string]$SidecarPath) {
    $want = Get-RecordedDigest $SidecarPath
    $have = Get-Digest $Path
    if ($want -ne $have) { throw "SHA-256 mismatch for $(Split-Path $Path -Leaf). Recorded $want, found $have." }
}

function Write-DigestFile([string]$Path, [string]$Target) {
    $line = '{0}  {1}' -f (Get-Digest $Target), (Split-Path $Target -Leaf)
    [System.IO.File]::WriteAllText($Path, $line + "`n", (New-Object System.Text.ASCIIEncoding))
}

function Assert-OpenPgpStructure([string]$Path) {
    # --pinentry-mode error stops GnuPG from asking for a passphrase while it lists the packets.
    # No passphrase needed. Expect one symmetric-key packet (AES-256, iterated and salted s2k) and an integrity-protected
    # data packet. Newer GnuPG may write AEAD data instead; both mean the content is encrypted.
    $text = (& $script:GpgPath --batch --no-tty --pinentry-mode error --list-packets $Path 2>&1 | Out-String)
    if ($text -notmatch ':symkey enc packet:.*cipher 9') { throw "$(Split-Path $Path -Leaf) is not AES-256 symmetric OpenPGP data." }
    if ($text -notmatch ':encrypted data packet:|:aead encrypted packet:') { throw "$(Split-Path $Path -Leaf) has no encrypted data packet." }
    if ($text -notmatch 's2k 3') { throw "$(Split-Path $Path -Leaf) does not use an iterated and salted key derivation." }
}

function Get-ArchiveNames {
    if ($Name) { return $Name }
    if (-not (Test-Path $PrivateRoot)) { throw 'The private archive folder does not exist.' }
    return @(Get-ChildItem -LiteralPath $PrivateRoot -Filter 'downwind-tier-*.tar.gz' -File | ForEach-Object { $_.Name -replace '\.tar\.gz$', '' })
}

function Get-TierKey([string]$ArchiveName) {
    if ($ArchiveName -notmatch '^downwind-(tier-[abc])-[A-Za-z0-9.-]+-v\d+$') { throw "Unexpected archive name: $ArchiveName" }
    return $Matches[1]
}

function Assert-Folders {
    foreach ($folder in @($WorkRoot, $DecryptTo, $RestoreTo)) {
        if ($folder -and (Test-Inside $folder $CloudRoot)) { throw 'Encrypted work, decrypted and restored files must stay outside the cloud-ready folder.' }
        if ($folder -and (Test-Inside $folder $RepoRoot)) { throw 'Refusing to write inside the repository.' }
    }
    if (Test-Inside $PrivateRoot $CloudRoot) { throw 'The private folder must not be inside the cloud-ready folder.' }
}

function Invoke-Plan {
    Write-Host "Private archives : $PrivateRoot"
    Write-Host "Encrypted work   : $WorkRoot"
    Write-Host "Cloud-ready      : $CloudRoot"
    foreach ($n in Get-ArchiveNames) {
        $tier = Get-TierKey $n
        $plain = Join-Path $PrivateRoot "$n.tar.gz"
        $enc = Join-Path $WorkRoot "$n.tar.gz.gpg"
        Write-Host ''
        Write-Host $n
        Write-Host ('  plaintext   {0}' -f $(if (Test-Path $plain) { 'present' } else { 'MISSING' }))
        Write-Host ('  encrypted   {0}' -f $(if (Test-Path $enc) { 'present' } else { 'not yet' }))
        Write-Host ('  would stage to {0}' -f $CloudFolders[$tier])
        $staged = Join-Path (Join-Path $CloudRoot $CloudFolders[$tier]) "$n.tar.gz.gpg"
        Write-Host ('  staged      {0}' -f $(if (Test-Path $staged) { 'yes' } else { 'no' }))
    }
}

function Invoke-Encrypt {
    New-Item -ItemType Directory -Force -Path $WorkRoot | Out-Null
    foreach ($n in Get-ArchiveNames) {
        $plain = Join-Path $PrivateRoot "$n.tar.gz"
        $out = Join-Path $WorkRoot "$n.tar.gz.gpg"
        if (-not (Test-Path $plain)) { throw "Missing plaintext archive: $n.tar.gz" }
        if (Test-Path $out) { Write-Host "Skipping $n : an encrypted file already exists. Versions are never overwritten."; continue }
        Assert-Digest $plain (Join-Path $PrivateRoot "$n.tar.gz.sha256")
        if (-not $PSCmdlet.ShouldProcess("$n.tar.gz", 'Encrypt with a passphrase you enter at the GnuPG prompt')) { continue }
        $partial = "$out.partial"
        if (Test-Path $partial) { Remove-Item -LiteralPath $partial -Force }
        $arguments = @('--symmetric', '--cipher-algo', 'AES256', '--s2k-mode', '3', '--s2k-digest-algo', 'SHA512',
                       '--s2k-count', '65011712', '--no-symkey-cache', '--output', $partial)
        if ($Loopback) { $arguments += @('--pinentry-mode', 'loopback') }
        Write-Host "Encrypting $n . GnuPG will ask for the passphrase twice. Type it only there."
        & $script:GpgPath @arguments $plain
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path $partial)) {
            if (Test-Path $partial) { Remove-Item -LiteralPath $partial -Force }
            throw "GnuPG did not finish encrypting $n. Nothing was kept."
        }
        Move-Item -LiteralPath $partial -Destination $out
        Assert-OpenPgpStructure $out
        Write-DigestFile "$out.sha256" $out
        Write-Host ('  wrote {0} ({1:N0} bytes), sha256 {2}' -f (Split-Path $out -Leaf), (Get-Item $out).Length, (Get-Digest $out))
    }
    Write-Host 'Next: run -Mode Decrypt on one archive to prove the passphrase works, then -Mode Verify.'
}

function Invoke-Verify {
    foreach ($n in Get-ArchiveNames) {
        $enc = Join-Path $WorkRoot "$n.tar.gz.gpg"
        if (-not (Test-Path $enc)) { throw "Not encrypted yet: $n" }
        Assert-Digest $enc "$enc.sha256"
        Assert-OpenPgpStructure $enc
        $plainSum = Join-Path $PrivateRoot "$n.tar.gz.sha256"
        if (Test-Path $plainSum) { $null = Get-RecordedDigest $plainSum }
        Write-Host ('OK  {0}  {1:N0} bytes  sha256 {2}' -f (Split-Path $enc -Leaf), (Get-Item $enc).Length, (Get-Digest $enc))
    }
    Write-Host 'Checked checksums and OpenPGP structure only. Decrypt one archive to prove the passphrase.'
}

function Invoke-Decrypt {
    if (-not $DecryptTo) { throw 'Decrypt needs -DecryptTo <folder outside the cloud-ready folder and the repository>.' }
    if ($Restore -and -not $RestoreTo) { throw '-Restore needs -RestoreTo <folder>.' }
    $names = @(Get-ArchiveNames)
    if ($names.Count -ne 1) { throw 'Decrypt works on one archive at a time. Pass -Name <archive name>.' }
    $n = $names[0]
    $source = Join-Path $WorkRoot "$n.tar.gz.gpg"
    if (-not (Test-Path $source)) {  # a copy synced back from the cloud folder
        $source = Join-Path (Join-Path $CloudRoot $CloudFolders[(Get-TierKey $n)]) "$n.tar.gz.gpg"
    }
    Assert-Digest $source "$source.sha256"
    New-Item -ItemType Directory -Force -Path $DecryptTo | Out-Null
    $plain = Join-Path $DecryptTo "$n.tar.gz"
    if (Test-Path $plain) { throw "$plain already exists. Choose an empty folder." }
    $arguments = @('--output', $plain)
    if ($Loopback) { $arguments += @('--pinentry-mode', 'loopback') }
    Write-Host "Decrypting $n . GnuPG will ask for the passphrase. Type it only there."
    & $script:GpgPath @arguments --decrypt $source
    if ($LASTEXITCODE -ne 0) { if (Test-Path $plain) { Remove-Item -LiteralPath $plain -Force }; throw 'GnuPG could not decrypt the file.' }
    $recorded = Join-Path (Split-Path $source -Parent) "$n.tar.gz.sha256"
    if (-not (Test-Path $recorded)) { $recorded = Join-Path $PrivateRoot "$n.tar.gz.sha256" }
    Assert-Digest $plain $recorded
    Copy-Item -LiteralPath $recorded -Destination "$plain.sha256"
    Write-Host "Decrypted archive matches its recorded SHA-256."
    & $Python -I $Tool check $plain
    if ($LASTEXITCODE -ne 0) { throw 'build_inputs.py check failed.' }
    if ($Restore) {
        & $Python -I $Tool restore $plain --dest $RestoreTo
        if ($LASTEXITCODE -ne 0) { throw 'build_inputs.py restore failed.' }
    }
}

function Invoke-Stage {
    foreach ($n in Get-ArchiveNames) {
        $enc = Join-Path $WorkRoot "$n.tar.gz.gpg"
        if (-not (Test-Path $enc)) { throw "Not encrypted yet: $n" }
        Assert-Digest $enc "$enc.sha256"
        Assert-OpenPgpStructure $enc
        $folder = Join-Path $CloudRoot $CloudFolders[(Get-TierKey $n)]
        $items = @(
            @{ From = $enc;                                              To = "$n.tar.gz.gpg" },
            @{ From = "$enc.sha256";                                     To = "$n.tar.gz.gpg.sha256" },
            @{ From = (Join-Path $PrivateRoot "$n.tar.gz.sha256");       To = "$n.tar.gz.sha256" },
            @{ From = (Join-Path $PrivateRoot "$n.files.sha256");        To = "$n.files.sha256" },
            @{ From = (Join-Path $PrivateRoot "$n.info.json");           To = "$n.info.json" }
        )
        foreach ($item in $items) {
            if (-not (Test-Path $item.From)) { throw "Missing $($item.To) in the private folder." }
            if (Test-Path (Join-Path $folder $item.To)) { throw "$($item.To) is already in the cloud-ready folder. Versions are never overwritten; use a new version number." }
        }
        if (Test-Path (Join-Path $folder "$n.tar.gz")) { throw 'A plaintext archive is in the cloud-ready folder. Remove it before staging.' }
        if (-not $PSCmdlet.ShouldProcess("$n -> $($CloudFolders[(Get-TierKey $n)])", 'Copy encrypted archive and checksums into the cloud-ready folder')) { continue }
        New-Item -ItemType Directory -Force -Path $folder | Out-Null
        foreach ($item in $items) {
            $target = Join-Path $folder $item.To
            Copy-Item -LiteralPath $item.From -Destination $target
            Set-ItemProperty -LiteralPath $target -Name IsReadOnly -Value $true
        }
        Assert-Digest (Join-Path $folder "$n.tar.gz.gpg") (Join-Path $folder "$n.tar.gz.gpg.sha256")
        Write-Host "Staged $n in $($CloudFolders[(Get-TierKey $n)]). Wait for Drive to finish syncing, then compare digests of the cloud copy."
    }
}

$script:GpgPath = if ($Mode -eq 'Plan') { $Gpg } else { Find-Gpg }
Assert-Folders
switch ($Mode) {
    'Plan'    { Invoke-Plan }
    'Encrypt' { Invoke-Encrypt }
    'Verify'  { Invoke-Verify }
    'Decrypt' { Invoke-Decrypt }
    'Stage'   { Invoke-Stage }
}
