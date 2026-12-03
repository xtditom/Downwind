param(
    [Parameter(Mandatory)][string]$Archive,
    [Parameter(Mandatory)][string]$Destination,
    [ValidateSet('ffmpeg', 'quickjs')][string]$Engine = 'ffmpeg'
)

$ErrorActionPreference = 'Stop'
if ($Engine -eq 'quickjs') {
    $zipHash = '1c6000f4bb5b9b70ce5ae9d2da927018a85f1115313ed3dbb8dcb90604ce2735'
    $tarHash = '0334870b83273b75de09619e878306c2d2a36c748dee0db1eb2e8619ea387465'
    $tarName = 'quickjs-ng-0.18.0-android-arm64-api29.tar.gz'
    $libraries = @('libqjs.so')
    $licenses = @('licenses/LICENSE', 'licenses/UNICODE-LICENSE.txt', 'licenses/SOURCE-NOTICES.txt')
    $evidenceFiles = @('build-quickjs.sh', 'check-elf.sh', 'configure-command.sh', 'configure.log',
        'CMakeCache.txt', 'CMakeConfigureLog.yaml', 'target-commands.txt', 'build.log',
        'strip.log', 'elf-check.log', 'native-sizes.txt', 'ndk-source.properties', 'provenance.txt', 'elf/needed.txt')
} else {
    $zipHash = 'f9cbdeae849a3288e4ea8f1967122dde2e15d89d2f5167399ac9fb9503fd9555'
    $tarHash = '4b56b57ada645a16ce78e1e75b3d48fb13ea1578d3b63223867363e7f79fed41'
    $tarName = 'ffmpeg-8.1.4-android-arm64-api29.tar.gz'
    $libraries = @('libffmpeg.so', 'libffprobe.so', 'libavcodec.so', 'libavfilter.so',
        'libavformat.so', 'libavutil.so', 'libswresample.so', 'libswscale.so')
    $licenses = @('licenses/COPYING.LGPLv2.1', 'licenses/LICENSE.md')
    $evidenceFiles = @('android-link.sh', 'build-ffmpeg.sh', 'check-elf.sh', 'configure-command.sh',
        'configure.log', 'config.log', 'config.h', 'config.mak', 'config_components.h', 'build.log',
        'install.log', 'elf-check.log', 'enabled-components.txt', 'ffmpeg-8.1.4.tar.xz.asc',
        'ffmpeg-devel.asc', 'ffmpeg-key.txt', 'ffmpeg-signature.txt', 'native-sizes.txt',
        'ndk-source.properties', 'provenance.txt', 'elf/needed.txt')
}
$nativeFiles = @($libraries | ForEach-Object { "lib/arm64-v8a/$_" })
$evidenceFiles += @($libraries | ForEach-Object { "elf/$_.txt" })
$files = @('SHA256SUMS') + $licenses + $nativeFiles +
    @($evidenceFiles | ForEach-Object { "evidence/$_" })
$directories = @('./', './evidence/', './evidence/elf/', './licenses/', './lib/', './lib/arm64-v8a/')

if ((Get-FileHash -LiteralPath $Archive).Hash -ne $zipHash) { throw 'Media artifact ZIP digest mismatch.' }
if (Test-Path -LiteralPath $Destination) { throw 'Media verification requires a fresh destination.' }
$root = (New-Item -ItemType Directory -Path $Destination).FullName
$tarFile = Join-Path $root $tarName
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Archive).Path)
try {
    if ($zip.Entries.Count -ne 1 -or $zip.Entries[0].FullName -cne $tarName -or
        ($zip.Entries[0].ExternalAttributes -shr 16 -band 0xf000) -ne 0x8000) {
        throw 'The ZIP must contain only the regular pinned tar.gz file.'
    }
    [IO.Compression.ZipFileExtensions]::ExtractToFile($zip.Entries[0], $tarFile)
} finally { $zip.Dispose() }
if ((Get-FileHash -LiteralPath $tarFile).Hash -ne $tarHash) { throw 'Media artifact tar.gz digest mismatch.' }

$seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
$tarStream = [IO.File]::OpenRead($tarFile)
$gzip = [IO.Compression.GZipStream]::new($tarStream, [IO.Compression.CompressionMode]::Decompress)
$reader = [System.Formats.Tar.TarReader]::new($gzip)
try {
    while ($entry = $reader.GetNextEntry()) {
        if (!$seen.Add($entry.Name)) { throw "Duplicate tar entry: $($entry.Name)" }
        if ($entry.EntryType -eq [System.Formats.Tar.TarEntryType]::Directory -and $entry.Name -cin $directories) {
            continue
        }
        if ($entry.EntryType -ne [System.Formats.Tar.TarEntryType]::RegularFile -or
            !$entry.Name.StartsWith('./', [StringComparison]::Ordinal) -or $entry.Name.Substring(2) -cnotin $files) {
            throw "Unexpected tar entry: $($entry.Name)"
        }
        $name = $entry.Name.Substring(2)
        if ((([int]$entry.Mode -band 73) -ne 0) -ne ($name -cin $nativeFiles)) {
            throw "Unexpected executable mode: $name"
        }
        $destinationFile = Join-Path $root $name
        [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($destinationFile)) | Out-Null
        $entry.ExtractToFile($destinationFile, $false)
    }
} finally { $reader.Dispose() }

$pending = [Collections.Generic.HashSet[string]]::new([string[]]($files | Where-Object { $_ -cne 'SHA256SUMS' }), [StringComparer]::Ordinal)
foreach ($line in Get-Content -LiteralPath (Join-Path $root 'SHA256SUMS')) {
    if ($line -cnotmatch '^([0-9a-f]{64})  \./(.+)$' -or !$pending.Remove($Matches[2])) {
        throw "Invalid manifest line: $line"
    }
    $expectedHash = $Matches[1]
    $name = $Matches[2]
    if ((Get-FileHash -LiteralPath (Join-Path $root $name)).Hash -ne $expectedHash) {
        throw "Media manifest checksum mismatch: $name"
    }
}
if ($pending.Count -ne 0) { throw 'Media checksum manifest is incomplete.' }
Write-Output "Verified $Engine ZIP, tar.gz, and all $($files.Count - 1) manifest entries."
