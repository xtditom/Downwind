param([string]$FFmpeg = 'ffmpeg.exe')

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../..')).Path
$destination = Join-Path $root '.native-work/media-fixtures'
New-Item -ItemType Directory -Path $destination -Force | Out-Null

function New-Fixture([string]$Name, [string[]]$Options) {
    $output = Join-Path $destination $Name
    & $FFmpeg -hide_banner -loglevel error -nostdin -y @Options $output
    if ($LASTEXITCODE -ne 0) { throw "Fixture generation failed: $Name" }
}

$video = @('-f', 'lavfi', '-i', 'testsrc2=size=96x64:rate=12:duration=1', '-an', '-threads', '1')
$audio = @('-f', 'lavfi', '-i', 'sine=frequency=440:sample_rate=48000:duration=1', '-vn', '-threads', '1')
New-Fixture 'h264.mp4' ($video + @('-c:v', 'libx264', '-preset', 'ultrafast', '-pix_fmt', 'yuv420p'))
New-Fixture 'aac.m4a' ($audio + @('-c:a', 'aac', '-b:a', '64k'))
$videoPath = Join-Path $destination 'h264.mp4'
$audioPath = Join-Path $destination 'aac.m4a'
New-Fixture 'combined.mp4' @('-i', $videoPath, '-i', $audioPath, '-map', '0:v:0', '-map', '1:a:0', '-c', 'copy', '-f', 'mp4')
New-Fixture 'aac.mp4' @('-i', $audioPath, '-map', '0:a:0', '-c', 'copy', '-f', 'mp4')
New-Fixture 'vp9.webm' ($video + @('-c:v', 'libvpx-vp9', '-crf', '38', '-b:v', '0'))
New-Fixture 'opus.webm' ($audio + @('-c:a', 'libopus', '-b:a', '32k'))
New-Fixture 'av1.mp4' ($video + @('-c:v', 'libaom-av1', '-cpu-used', '8', '-crf', '45', '-b:v', '0', '-pix_fmt', 'yuv420p'))
