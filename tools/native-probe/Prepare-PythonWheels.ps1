param(
    [Parameter(Mandatory)][string]$WheelDirectory,
    [Parameter(Mandatory)][string]$PythonLibrary
)

$ErrorActionPreference = 'Stop'
$pins = @(
    @('yt_dlp', '2026.11.23', 'e9188e0c559905f7ee05acc1ba0b6fb3f310e7565bf6dea5f62b5300e0775e35'),
    @('yt_dlp_ejs', '0.8.0', '79300e5fca7f937a1eeede11f0456862c1b41107ce1d726871e0207424f4bdb4'),
    @('certifi', '2026.11.20', '7422df25243767b9877031a2248cb14d09ddac9beee846f4cef3d5c9191d488f')
)

foreach ($pin in $pins) {
    $name, $version, $digest = $pin
    $wheel = Join-Path $WheelDirectory "$name-$version-py3-none-any.whl"
    if ((Get-FileHash -LiteralPath $wheel).Hash -ine $digest) { throw "Wheel SHA-256 mismatch: $name" }
    $metadata = "$name-$version.dist-info"
    $recordPath = "$metadata/RECORD"
    $zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $wheel).Path)
    try {
        $recordReader = [IO.StreamReader]::new($zip.GetEntry($recordPath).Open())
        try { $record = $recordReader.ReadToEnd() | ConvertFrom-Csv -Header Path, Hash, Size } finally { $recordReader.Dispose() }
        $pending = [Collections.Generic.Dictionary[string,object]]::new([StringComparer]::OrdinalIgnoreCase)
        foreach ($row in $record) { $pending.Add($row.Path, $row) }
        $payload = @()
        foreach ($entry in $zip.Entries) {
            $path = $entry.FullName
            $segments = $path.Split('/')
            $mode = ($entry.ExternalAttributes -shr 16) -band 0xf000
            if ($mode -notin @(0, 0x8000) -or $segments.Count -lt 2 -or
                ($segments -cmatch '^(?:\.|\.\.|)$') -or $path -cnotmatch '^[A-Za-z0-9_./+-]+$' -or
                $segments[0] -cnotin @($name, $metadata, "$name-$version.data") -or
                $path -match '\.(?:so|dll|exe|pyd|pth|pyc)(?:\.|$)') { throw "Unexpected wheel path or mode: $path" }
            $row = $null
            if (!$pending.Remove($path, [ref]$row) -or $row.Path -cne $path) { throw "Unrecorded or duplicate ZIP member: $path" }
            if ($path -ceq $recordPath) {
                if ($row.Hash -or $row.Size) { throw "Invalid RECORD self-entry: $name" }
            } else {
                $stream = $entry.Open()
                try { $hash = [Security.Cryptography.SHA256]::HashData($stream) } finally { $stream.Dispose() }
                $encoded = [Convert]::ToBase64String($hash).TrimEnd('=').Replace('+', '-').Replace('/', '_')
                if ($row.Size -cne $entry.Length.ToString() -or $row.Hash -cne "sha256=$encoded") {
                    throw "Wheel RECORD mismatch: $path"
                }
            }
            if ($segments[0] -cin @($name, $metadata)) { $payload += $entry }
        }
        if ($pending.Count -ne 0) { throw "Wheel RECORD has missing entries: $name" }
        foreach ($entry in $payload) {
            $file = Join-Path $PythonLibrary $entry.FullName
            [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($file)) | Out-Null
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $file, $false)
        }
        $bytes = ($payload | Measure-Object Length -Sum).Sum
        Write-Output "Verified $name $version wheel and all $($zip.Entries.Count) RECORD entries. Staged $bytes bytes."
    } finally { $zip.Dispose() }
}
