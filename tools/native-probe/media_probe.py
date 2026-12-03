import json
from pathlib import Path
import re
import signal
import subprocess
import sys
import tempfile


def run_media_probe(native_directory):
    lines = []
    passed = True
    tools = {tool: str(Path(native_directory) / f"lib{tool}.so") for tool in ("ffmpeg", "ffprobe")}
    home = Path(sys.prefix)
    fixtures = home / "media-fixtures"
    quiet = ("-hide_banner", "-v", "error", "-nostdin")

    def record(label, ok, detail):
        nonlocal passed
        passed = passed and ok
        lines.append(f"{label} {'PASS' if ok else 'FAIL'} | {detail}")

    def run(tool, *args):
        return subprocess.run(
            [tools[tool], *map(str, args)], shell=False, stdin=subprocess.DEVNULL,
            capture_output=True, text=True, timeout=15,
        )

    def summary(result):
        return f"exit={result.returncode}, stdout={len(result.stdout)} chars, stderr={len(result.stderr)} chars"

    def inspect(label, path, codecs, container, expected_frames=None):
        args = ("-count_frames",) if expected_frames is not None else ()
        result = run("ffprobe", "-v", "error", *args, "-show_streams", "-show_format", "-of", "json", path)
        if result.returncode != 0 or result.stderr:
            record(label, False, summary(result))
            return
        metadata = json.loads(result.stdout)
        streams = metadata["streams"]
        actual = [(stream["codec_type"], stream["codec_name"]) for stream in streams]
        formats = metadata["format"]["format_name"]
        duration = float(metadata["format"]["duration"])
        frames = streams[0].get("nb_read_frames") if streams and expected_frames is not None else None
        ok = (sorted(actual) == sorted(codecs) and container in formats.split(",")
              and 0.8 <= duration <= 1.2 and (expected_frames is None or frames == str(expected_frames)))
        stream_info = ", ".join(f"{kind}/{codec}" for kind, codec in actual)
        detail = f"{stream_info}, duration={duration:.3f} s, format={formats}"
        if expected_frames is not None:
            detail += f", decoded frames={frames}"
        record(label, ok, detail)

    def process(label, args, output, codecs, container):
        result = run("ffmpeg", *quiet, *args, output)
        ok = result.returncode == 0 and not result.stderr and output.is_file() and output.stat().st_size > 0
        record(label, ok, summary(result))
        if ok:
            inspect(f"{label} output JSON", output, codecs, container)

    try:
        with tempfile.TemporaryDirectory(prefix="downwind-media-", dir=home.parent) as temporary:
            work = Path(temporary)
            missing = work / "missing.mp4"
            for tool in tools:
                result = run(tool, "-version")
                lines_out = result.stdout.splitlines()
                version = lines_out[0] if lines_out else "missing"
                record(f"Python {tool} version", result.returncode == 0 and not result.stderr
                       and bool(re.match(rf"^{tool} version 8\.1\.4(?:\s|$)", version)),
                       f"{summary(result)}, {version[:120]}")

                args = ("-i", missing) if tool == "ffmpeg" else (missing,)
                result = run(tool, "-v", "error", *args)
                expected = "No such file or directory" in result.stderr
                record(f"Python {tool} missing input", result.returncode != 0 and not result.stdout and expected,
                       f"{summary(result)}, missing file reported={expected}")

            build = run("ffmpeg", "-hide_banner", "-buildconf")
            config = build.stdout + build.stderr
            options = ("--target-os=android", "--disable-network", "--disable-gpl",
                       "--disable-version3", "--disable-nonfree", "--enable-shared")
            record("FFmpeg runtime build configuration", build.returncode == 0 and all(flag in config for flag in options),
                   ", ".join(flag for flag in options if flag in config))
            license_result = run("ffmpeg", "-hide_banner", "-L")
            license_text = license_result.stdout + license_result.stderr
            record("FFmpeg runtime license", license_result.returncode == 0 and "Lesser General Public License" in license_text
                   and "version 2.1" in license_text, "LGPL 2.1 or later" if "version 2.1" in license_text else "unexpected license")

            # Keep the input pipe open so FFprobe blocks while waiting for bytes.
            with subprocess.Popen(
                [tools["ffprobe"], "-v", "error", "-i", "pipe:0"], shell=False,
                stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            ) as child:
                try:
                    child.wait(timeout=1)
                except subprocess.TimeoutExpired:
                    child.kill()
                    stdout, stderr = child.communicate(timeout=5)
                    record("FFprobe timeout and reap", child.returncode == -signal.SIGKILL,
                           f"1 s timeout, reaped exit={child.returncode}, stdout={len(stdout)} bytes, stderr={len(stderr)} bytes")
                else:
                    record("FFprobe timeout and reap", False, f"exited early with {child.returncode}")

            h264, aac, vp9, opus = (fixtures / name for name in ("h264.mp4", "aac.m4a", "vp9.webm", "opus.webm"))
            inspect("H.264 fixture JSON after timeout", h264, [("video", "h264")], "mp4", expected_frames=12)
            inspect("AAC fixture JSON", aac, [("audio", "aac")], "m4a")
            inspect("VP9 fixture JSON", vp9, [("video", "vp9")], "webm", expected_frames=12)
            inspect("Opus fixture JSON", opus, [("audio", "opus")], "webm")

            mp4 = work / "merged.mp4"
            process("MP4 stream-copy merge", ("-i", h264, "-i", aac, "-map", "0:v:0", "-map", "1:a:0", "-c", "copy"),
                    mp4, [("video", "h264"), ("audio", "aac")], "mp4")
            process("M4A audio extraction by copy", ("-i", mp4, "-map", "0:a:0", "-c:a", "copy"),
                    work / "extracted.m4a", [("audio", "aac")], "m4a")
            process("M4A AAC encode from Opus", ("-i", opus, "-map", "0:a:0", "-c:a", "aac", "-b:a", "64k"),
                    work / "encoded.m4a", [("audio", "aac")], "m4a")
            webm = work / "merged.webm"
            process("WebM stream-copy merge", ("-i", vp9, "-i", opus, "-map", "0:v:0", "-map", "1:a:0", "-c", "copy"),
                    webm, [("video", "vp9"), ("audio", "opus")], "webm")
            process("Matroska stream-copy remux", ("-i", webm, "-map", "0", "-c", "copy"),
                    work / "remuxed.mkv", [("video", "vp9"), ("audio", "opus")], "matroska")

            invalid = work / "invalid.mp4"
            invalid.write_bytes(b"Downwind intentionally invalid media fixture\n")
            rejected = work / "rejected.mp4"
            result = run("ffmpeg", *quiet, "-i", invalid, "-c", "copy", rejected)
            record("Invalid media rejected", result.returncode != 0 and not result.stdout and bool(result.stderr)
                   and not rejected.exists(), f"{summary(result)}, output exists={rejected.exists()}")
        record("Temporary media cleanup", not work.exists(), f"scratch directory removed={not work.exists()}")
    except (OSError, ValueError, KeyError, subprocess.SubprocessError) as error:
        record("Media processing", False, type(error).__name__)

    return "\n".join([*lines, f"Python media {'PASS' if passed else 'FAIL'}"])


probe_report = run_media_probe(probe_executable)
