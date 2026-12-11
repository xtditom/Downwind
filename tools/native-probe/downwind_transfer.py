"""Staging pipeline for one direct, progressive MP4 response."""

import hashlib
import json
import math
import os
import re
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
    with open(target, "rb") as source:
        matroska = source.read(4) == b"\x1a\x45\xdf\xa3"
    # Only the two containers the downloader stages: MOV-family, or Matroska/WebM by its EBML magic.
    # External references are a MOV demuxer option, so it is passed only there.
    container = ["-format_whitelist", "matroska"] if matroska else ["-format_whitelist", "mov", "-enable_drefs", "0"]
    command = [str(executable), "-v", "error", "-max_alloc", "134217728", "-protocol_whitelist", "file",
               *container, "-count_packets", "-show_entries",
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
        supported = {"video": ("h264", "vp9", "av1"), "audio": ("aac", "opus")}
        if not math.isfinite(duration) or not 0.001 <= duration <= 86400 or not 1 <= len(streams) <= 2:
            raise ValueError
        codecs = set()
        for stream in streams:
            codec = stream["codec_name"]
            packets = int(stream["nb_read_packets"])
            if (codec not in supported.get(stream["codec_type"], ()) or codec in codecs or packets <= 0
                    or ("nb_frames" in stream and packets != int(stream["nb_frames"]))):
                raise ValueError
            codecs.add(codec)
    except (KeyError, TypeError, ValueError):
        raise TransferError("INVALID_MEDIA") from None
    return {"bytes": target.stat().st_size, "duration_ms": round(duration * 1000),
            "codecs": sorted(codecs), "m4a": m4a}


def job_checkpoint(poll_job):
    def checkpoint(downloaded=-1, total=-1):
        code = poll_job(downloaded, total)
        if code:
            raise TransferError({1: "CANCELLED", 2: "DEADLINE"}.get(code, "ENGINE"))
    return checkpoint


SYNC_BYTES = 10 * 1024 * 1024  # One range: fsync and record a durable checkpoint at each boundary.
OVERLAP_BYTES = 64 * 1024  # Retained bytes fetched again and compared before a continuation is trusted.
WRITE_CHUNK = 64 * 1024
STATE_VERSION = 1
STATE_KEYS = {"version", "key", "total", "validator", "checkpoint", "boot", "sha256"}
VALIDATOR_KINDS = ("ETag", "Last-Modified")


class ResumeMismatch(Exception):
    """The retained bytes or their validator do not identify the current representation."""


def sync_directory(path):
    try:
        descriptor = os.open(path, os.O_RDONLY | getattr(os, "O_DIRECTORY", 0))
    except OSError:
        return  # Directories cannot be opened on some hosts. Android and Linux support this.
    try:
        os.fsync(descriptor)
    finally:
        os.close(descriptor)


def write_state(path, state):
    temporary = path.with_name(path.name + ".tmp")
    with open(temporary, "w", encoding="ascii") as output:
        json.dump(state, output, separators=(",", ":"), sort_keys=True)
        output.flush()
        os.fsync(output.fileno())
    os.replace(temporary, path)
    sync_directory(path.parent)


def read_state(path, key, total):
    """Return a strictly valid state for this stream, or None."""
    try:
        if path.stat().st_size > 4096:
            return None
        state = json.loads(path.read_text("ascii"))
    except (OSError, ValueError):
        return None

    def integer(value, low, high):
        return type(value) is int and low <= value <= high

    if (not isinstance(state, dict) or set(state) != STATE_KEYS or state["version"] != STATE_VERSION
            or state["key"] != key or state["total"] != total or not integer(state["checkpoint"], 0, total)
            or not (state["boot"] is None or integer(state["boot"], 0, 2**31 - 1))
            or not (state["sha256"] is None or isinstance(state["sha256"], str)
                    and re.fullmatch(r"[0-9a-f]{64}", state["sha256"]))):
        return None
    validator = state["validator"]
    if validator is not None:
        if (not isinstance(validator, list) or len(validator) != 2 or validator[0] not in VALIDATOR_KINDS
                or not isinstance(validator[1], str) or not re.fullmatch(r"[\x20-\x7e]{1,256}", validator[1])):
            return None
        state["validator"] = (validator[0], validator[1])
    return state


def file_sha256(path, checkpoint):
    digest = hashlib.sha256()
    with open(path, "rb") as source:
        while chunk := source.read(1024 * 1024):
            checkpoint()
            digest.update(chunk)
    return digest.hexdigest()


def remove(path):
    try:
        os.remove(path)
    except FileNotFoundError:
        pass


def stage_resumable(native_dir, filename, limit, key, open_from, poll_job, *, boot=None, evidence=None):
    """Stage one stream into a caller-owned directory and keep its bytes across interruptions.

    filename.part holds received bytes and filename.state their identity: stream key, exact size and
    the HTTP validator. A continuation reuses bytes only when the key and size match, the validator
    holds through If-Range and the last retained bytes match a fresh copy. Without a reboot since the
    last write, every written byte remains; otherwise the last fsynced checkpoint is used. Anything
    else restarts the stream from zero. This function never deletes retained bytes on failure; the
    caller decides whether the job is kept or discarded.

    open_from(offset, validator, checkpoint) returns a readable body that exposes .validator.
    """
    checkpoint = job_checkpoint(poll_job)
    evidence = {} if evidence is None else evidence
    target = Path(filename)
    part = Path(filename + ".part")
    state_path = Path(filename + ".state")
    state = read_state(state_path, key, limit)
    evidence.update(resume="none", resumed_from=0)

    if state is not None and state["sha256"] is not None:
        # A completed stream is reused only if its bytes still hash to the recorded value.
        if target.is_file() and target.stat().st_size == limit and file_sha256(target, checkpoint) == state["sha256"]:
            evidence.update(resume="complete", resumed_from=limit)
            checkpoint(limit, limit)
            checkpoint(-2)
            result = inspect_media(Path(native_dir) / "libffprobe.so", target, checkpoint)
            result["sha256"] = state["sha256"]
            return result
        state = None
    remove(target)

    offset = 0
    if state is not None and state["validator"] is not None and part.is_file():
        length = part.stat().st_size
        same_boot = boot is not None and state["boot"] == boot
        offset = min(length, limit) if same_boot else state["checkpoint"]
        if offset > length:
            offset = 0
    if offset == 0:
        state = None

    try:
        digest = transfer_resumable(part, state_path, limit, key, offset, state, open_from, checkpoint, boot,
                                    evidence)
    except ResumeMismatch:
        evidence["resume"] = "restarted"
        digest = transfer_resumable(part, state_path, limit, key, 0, None, open_from, checkpoint, boot, evidence)

    os.replace(part, target)
    sync_directory(target.parent)
    write_state(state_path, {"version": STATE_VERSION, "key": key, "total": limit, "validator": None,
                             "checkpoint": limit, "boot": boot, "sha256": digest})
    evidence["phase"] = "inspection"
    result = inspect_media(Path(native_dir) / "libffprobe.so", target, checkpoint)
    result["sha256"] = digest
    return result


def transfer_resumable(part, state_path, limit, key, offset, state, open_from, checkpoint, boot, evidence):
    validator = state["validator"] if state is not None else None
    if offset:
        evidence.update(resume="continued", resumed_from=offset)
    else:
        remove(state_path)  # No earlier identity may describe the bytes written from here on.
    started = monotonic()
    received = 0
    with open(part, "r+b" if offset else "wb") as output:
        output.truncate(offset)
        output.flush()
        os.fsync(output.fileno())
        durable = offset

        def record(position):
            write_state(state_path, {"version": STATE_VERSION, "key": key, "total": limit,
                                     "validator": list(validator), "checkpoint": position, "boot": boot,
                                     "sha256": None})

        start = max(0, offset - OVERLAP_BYTES)
        body = open_from(start, validator, checkpoint)
        try:
            if offset:
                output.seek(start)
                expected = output.read(offset - start)
                fresh = bytearray()
                try:
                    while len(fresh) < len(expected):
                        data = body.read(len(expected) - len(fresh))
                        if not data:
                            raise TransferError("INTERRUPTED")
                        fresh.extend(data)
                except TransferError as error:
                    if error.args[0] == "ARTIFACT_MISMATCH":
                        raise ResumeMismatch() from None
                    raise
                if bytes(fresh) != expected:
                    raise ResumeMismatch()
                # Same-boot bytes beyond the last checkpoint are now confirmed; make them durable.
                record(offset)
            output.seek(offset)
            checkpoint(offset, limit)
            while offset < limit:
                data = body.read(min(WRITE_CHUNK, limit - offset))
                if not data:
                    raise TransferError("INTERRUPTED")
                if len(data) > limit - offset:
                    raise TransferError("UNEXPECTED_RESPONSE")
                output.write(data)
                offset += len(data)
                received += len(data)
                if validator is None:
                    validator = getattr(body, "validator", None)
                    if validator is not None:
                        record(durable)  # The identity is stored before more bytes depend on it.
                if validator is not None and (offset // SYNC_BYTES > durable // SYNC_BYTES or offset == limit):
                    output.flush()
                    os.fsync(output.fileno())
                    durable = offset
                    record(durable)
                checkpoint(offset, limit)
            output.flush()
            os.fsync(output.fileno())
        finally:
            body.close()
            elapsed = monotonic() - started
            evidence.update(transfer_ms=round(elapsed * 1000), bytes_received=received,
                            average_bytes_per_second=round(received / elapsed) if elapsed > 0 else 0)
    checkpoint(-2)  # Validation marker, as in stage().
    return file_sha256(part, checkpoint)


def stage(native_dir, filename, url, limit, open_response, poll_job, *, verify=None, evidence=None):
    checkpoint = job_checkpoint(poll_job)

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
