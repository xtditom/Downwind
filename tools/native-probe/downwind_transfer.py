"""Staging pipeline for one direct, progressive MP4 response."""

import json
import math
import os
import selectors
import subprocess
import sys
from pathlib import Path
from time import monotonic

from yt_dlp import YoutubeDL
from yt_dlp.downloader.http import HttpFD
from yt_dlp.globals import plugin_dirs
from yt_dlp.networking import Response


class TransferError(Exception):
    pass


class BoundedResponse(Response):
    def __init__(self, body, url, length, limit, checkpoint, evidence=None):
        self.remaining = limit
        self.read_bytes = 0
        self.checkpoint = checkpoint
        self.length = length
        self.evidence = evidence
        super().__init__(body, url, {} if length is None else {"Content-Length": str(length)})

    def read(self, amount):
        self.checkpoint()
        try:
            data = self.fp.read(min(amount, self.remaining + 1))
        except OSError as error:
            if self.evidence is not None:
                self.evidence.update(body_read_error=type(error).__name__, body_read_errno=error.errno)
            raise TransferError("INTERRUPTED") from None
        if len(data) > self.remaining:
            raise TransferError("SIZE_LIMIT")
        self.remaining -= len(data)
        self.read_bytes += len(data)
        if self.length is not None and (self.read_bytes > self.length or not data and self.read_bytes < self.length):
            if self.evidence is not None:
                self.evidence["body_end"] = "early_eof" if not data else "overrun"
            raise TransferError("INTERRUPTED")
        self.checkpoint()
        return data


class QuietLogger:
    def debug(self, message):
        pass

    warning = error = debug


class ProgressiveDownloader(YoutubeDL):
    def __init__(self, open_response, checkpoint, url, limit, evidence=None):
        plugin_dirs.value = []
        super().__init__({
            "quiet": True, "noprogress": True, "logger": QuietLogger(), "ignoreerrors": False,
            "cachedir": False, "js_runtimes": {}, "remote_components": set(),
            "retries": 0, "file_access_retries": 0, "continuedl": False, "updatetime": False,
            "buffersize": 4096, "noresizebuffer": True,
        }, auto_init=False)
        self.open_response = open_response
        self.checkpoint = checkpoint
        self.url = url
        self.limit = limit
        self.response = None
        self.evidence = evidence

    def urlopen(self, request):
        if (self.response is not None or request.url != self.url or request.method != "GET"
                or request.data is not None or request.extensions
                or len(request.headers) != 1 or request.headers.get("Accept-Encoding") != "identity"):
            raise TransferError("POLICY_DENIED")
        self.checkpoint()
        # The supplied opener owns endpoint, redirect and TLS policy and returns only a validated body.
        body, length = self.open_response(request.url, self.checkpoint)
        self.response = BoundedResponse(body, self.url, length, self.limit, self.checkpoint, self.evidence)
        if length is not None and not (0 < length <= self.limit):
            raise TransferError("SIZE_LIMIT" if length > self.limit else "INVALID_MEDIA")
        return self.response

    def report_error(self, message, *args, **kwargs):
        raise TransferError("STORAGE" if isinstance(sys.exception(), OSError) else "ENGINE")


def inspect_media(executable, target, checkpoint):
    command = [str(executable), "-v", "error", "-max_alloc", "33554432", "-protocol_whitelist", "file",
               "-format_whitelist", "mov", "-enable_drefs", "0", "-count_packets", "-show_entries",
               "format=duration:format_tags=major_brand:stream=codec_type,codec_name,nb_read_packets,nb_frames",
               "-of", "json", str(target)]
    checkpoint()
    with subprocess.Popen(command, shell=False, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE) as child, selectors.DefaultSelector() as poll:
        output = bytearray()
        poll.register(child.stdout, selectors.EVENT_READ)
        poll.register(child.stderr, selectors.EVENT_READ)
        try:
            while poll.get_map():
                checkpoint()
                for event, _ in poll.select(0.05):
                    data = os.read(event.fd, 4096)
                    if not data:
                        poll.unregister(event.fileobj)
                    elif event.fileobj == child.stderr or len(output) + len(data) > 4096:
                        raise TransferError("INVALID_MEDIA")
                    else:
                        output.extend(data)
            while child.poll() is None:
                checkpoint()
                try:
                    child.wait(timeout=0.05)
                except subprocess.TimeoutExpired:
                    continue
            if child.returncode:
                raise TransferError("INVALID_MEDIA")
        finally:
            if child.poll() is None:
                child.kill()
                child.wait()
    try:
        info = json.loads(output)
        format_info = info["format"]
        duration = float(format_info["duration"])
        m4a = format_info.get("tags", {}).get("major_brand", "").strip() == "M4A"
        streams = info["streams"]
        supported = {"video": "h264", "audio": "aac"}
        if not math.isfinite(duration) or not 0.001 <= duration <= 86400 or not 1 <= len(streams) <= 2:
            raise ValueError
        codecs = set()
        for stream in streams:
            codec = stream["codec_name"]
            packets = int(stream["nb_read_packets"])
            if (codec != supported.get(stream["codec_type"]) or codec in codecs or packets <= 0
                    or ("nb_frames" in stream and packets != int(stream["nb_frames"]))):
                raise ValueError
            codecs.add(codec)
    except (KeyError, TypeError, ValueError):
        raise TransferError("INVALID_MEDIA") from None
    return {"bytes": target.stat().st_size, "duration_ms": round(duration * 1000),
            "codecs": sorted(codecs), "m4a": m4a}


def stage(native_dir, filename, url, limit, open_response, poll_job, *, verify=None, evidence=None):
    def checkpoint(downloaded=-1, total=-1):
        code = poll_job(downloaded, total)
        if code:
            raise TransferError({1: "CANCELLED", 2: "DEADLINE"}.get(code, "ENGINE"))

    target = Path(filename)
    with ProgressiveDownloader(open_response, checkpoint, url, limit, evidence) as downloader:
        client = HttpFD(downloader, downloader.params)

        def progress(event):
            if event["status"] == "downloading":
                checkpoint(event["downloaded_bytes"], event.get("total_bytes") or -1)

        client.add_progress_hook(progress)
        started = monotonic()
        try:
            completed, _ = client.download(str(target), {"url": url})
        finally:
            if downloader.response is not None:
                downloader.response.close()
            if evidence is not None:
                elapsed = monotonic() - started
                seen = downloader.response.read_bytes if downloader.response is not None else 0
                evidence.update(transfer_ms=round(elapsed * 1000), bytes_received=seen,
                                average_bytes_per_second=round(seen / elapsed) if elapsed > 0 else 0)
        checkpoint()
        if not completed or not target.is_file():
            raise TransferError("INVALID_MEDIA")
        size = target.stat().st_size
        if downloader.response.length is not None and size != downloader.response.length:
            raise TransferError("INTERRUPTED")
        if not 0 < size <= limit:
            raise TransferError("SIZE_LIMIT")
        checkpoint(-2)  # The existing poll callback marks validation before hashing or FFprobe.
        if verify is not None:
            verify(target, checkpoint)
        started = monotonic()
        if evidence is not None:
            evidence["phase"] = "inspection"
        try:
            return inspect_media(Path(native_dir) / "libffprobe.so", target, checkpoint)
        finally:
            if evidence is not None:
                evidence["ffprobe_ms"] = round((monotonic() - started) * 1000)
