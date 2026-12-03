from importlib.metadata import version
import json
from pathlib import Path
import shutil
import ssl
import sys
import tempfile

import certifi
import yt_dlp_ejs
from yt_dlp import YoutubeDL
from yt_dlp.extractor.common import InfoExtractor
from yt_dlp.extractor.youtube.jsc._builtin.ejs import ScriptSource, ScriptType
from yt_dlp.extractor.youtube.jsc._builtin.quickjs import QuickJSJCP
from yt_dlp.globals import plugin_dirs
from yt_dlp.postprocessor.ffmpeg import FFmpegExtractAudioPP, FFmpegMergerPP, FFmpegPostProcessor
from yt_dlp.utils import PostProcessingError
from yt_dlp.version import __version__ as ytdlp_version


def check(condition, message):
    if not condition:
        raise RuntimeError(message)


class ProbeLogger:
    def __init__(self, report):
        self.report = report

    def debug(self, message, **kwargs):
        pass

    def warning(self, message, **kwargs):
        self.report.append(f"Engine warning | {message}")

    def error(self, message, **kwargs):
        raise RuntimeError(message)


class OfflineYoutubeDL(YoutubeDL):
    def urlopen(self, request):
        raise RuntimeError("Network requests are disabled in the offline engine probe")


def verify_media(ydl, native, work, report):
    pp = FFmpegPostProcessor(ydl)
    check(pp.executable == str(native / "libffmpeg.so"), f"Unexpected yt-dlp FFmpeg path: {pp.executable}")
    check(pp.probe_executable == str(native / "libffprobe.so"), f"Unexpected yt-dlp FFprobe path: {pp.probe_executable}")
    for tool, detected in pp._versions.items():
        check(detected == "8.1.4", f"yt-dlp {tool} detection returned {detected!r}")
    check(pp.available and pp.probe_available, "yt-dlp could not run a packaged media executable")
    report.append("yt-dlp native discovery PASS | installer-managed libffmpeg.so and libffprobe.so 8.1.4")

    fixtures = Path(sys.prefix) / "media-fixtures"
    for name in ("h264.mp4", "aac.m4a", "opus.webm"):
        shutil.copyfile(fixtures / name, work / name)
    video, audio, merged = (str(work / name) for name in ("h264.mp4", "aac.m4a", "merged.mp4"))
    info = {"filepath": merged, "ext": "mp4", "__files_to_merge": [video, audio], "requested_formats": [
        {"vcodec": "h264", "acodec": "none", "protocol": "https", "filepath": video},
        {"vcodec": "none", "acodec": "aac", "protocol": "https", "filepath": audio},
    ]}
    FFmpegMergerPP(ydl).run(info)
    metadata = pp.get_metadata_object(merged)
    check([(entry["codec_type"], entry["codec_name"]) for entry in metadata["streams"]]
          == [("video", "h264"), ("audio", "aac")], "yt-dlp merger output has unexpected streams")
    report.append("yt-dlp FFmpegMergerPP PASS | FFprobe confirmed H.264 + AAC")

    extractor = FFmpegExtractAudioPP(ydl, preferredcodec="m4a")
    _, result = extractor.run({"filepath": str(work / "opus.webm"), "ext": "webm"})
    metadata = pp.get_metadata_object(result["filepath"])
    check(result["ext"] == "m4a" and [(entry["codec_type"], entry["codec_name"]) for entry in metadata["streams"]]
          == [("audio", "aac")], "yt-dlp audio output has unexpected streams")
    report.append("yt-dlp FFmpegExtractAudioPP PASS | FFprobe confirmed AAC in M4A")
    try:
        extractor.run({"filepath": str(work / "missing.webm"), "ext": "webm"})
    except PostProcessingError:
        check(not (work / "missing.m4a").exists(), "Unexpected output for missing input")
        report.append("yt-dlp media error PASS | missing input rejected without output")
    else:
        raise RuntimeError("yt-dlp accepted missing input")


def verify_js(ydl, native, logger, report):
    provider = QuickJSJCP(InfoExtractor(ydl), logger, {})
    runtime = provider.runtime_info
    check(provider.is_available() and runtime.name == "quickjs-ng" and runtime.version_tuple == (0, 18, 0)
          and runtime.path == str(native / "libqjs.so"), "Unexpected yt-dlp QuickJS runtime")
    scripts = [provider._get_script(kind) for kind in (ScriptType.LIB, ScriptType.CORE)]
    check(all(script.source is ScriptSource.PYPACKAGE and script.version == "0.8.0" for script in scripts),
          "yt-dlp did not select both scripts from the pinned EJS package")
    report.append("yt-dlp EJS discovery PASS | local 0.8.0 lib and core passed provider version and hash checks")

    source = (scripts[0].code + "\nObject.assign(globalThis, lib);\n" + scripts[1].code
              + '\nconsole.log(JSON.stringify({ solver: typeof jsc, answer: 6 * 7 }));\n')
    check(json.loads(provider._run_js_runtime(source)) == {"solver": "function", "answer": 42},
          "Unexpected EJS/QuickJS fixture output")
    report.append("yt-dlp QuickJS provider PASS | installer-managed 0.18.0 executed bundled EJS and the local fixture")


def run(native):
    report = []
    try:
        check(sys.version_info[:3] == (3, 14, 10) and ssl.OPENSSL_VERSION.split()[:2] == ["OpenSSL", "3.5.10"],
              "Unexpected CPython or OpenSSL version")
        expected = {"yt-dlp": "2026.11.23", "yt-dlp-ejs": "0.8.0", "certifi": "2026.11.20"}
        check(all(version(package) == pin for package, pin in expected.items()), "Unexpected Python package metadata")
        check(ytdlp_version == expected["yt-dlp"] and yt_dlp_ejs.version == expected["yt-dlp-ejs"]
              and Path(certifi.where()).is_file(), "Unexpected imported package or CA bundle")
        report.append("Package imports PASS | CPython 3.14.10, OpenSSL 3.5.10, yt-dlp 2026.11.23, EJS 0.8.0, certifi 2026.11.20")

        plugin_dirs.value = []
        logger = ProbeLogger(report)
        with tempfile.TemporaryDirectory(prefix="engine-probe-", dir=sys.prefix) as scratch:
            previous_tempdir = tempfile.tempdir
            tempfile.tempdir = scratch
            try:
                with OfflineYoutubeDL({"quiet": True, "logger": logger, "ffmpeg_location": str(native / "libffmpeg.so"),
                                       "js_runtimes": {"quickjs": {"path": str(native / "libqjs.so")}},
                                       "remote_components": [], "proxy": "", "cachedir": False}, auto_init=False) as ydl:
                    check(not ydl.params["remote_components"] and not plugin_dirs.value
                          and set(ydl._js_runtimes) == {"quickjs"}, "Unexpected component or runtime discovery policy")
                    verify_media(ydl, native, Path(scratch), report)
                    verify_js(ydl, native, logger, report)
            finally:
                tempfile.tempdir = previous_tempdir
        check(not Path(scratch).exists(), "Temporary engine directory survived cleanup")
        report.append("Engine cleanup PASS | private fixtures and QuickJS script directory removed")
        report.append("Engine probe PASS")
    except Exception as error:
        report.append(f"Engine probe FAIL | {type(error).__name__}: {error}")
    return "\n".join(report)


probe_report = run(Path(probe_executable))
