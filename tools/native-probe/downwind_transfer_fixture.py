"""Debug-only transfer scenarios. The default scenarios use a bundled file."""

import io
import json
import sys
from pathlib import Path
from time import monotonic, sleep

from downwind_media import authorize_reference
from downwind_transfer import TransferError, stage


FIXTURES = {
    "https://transfer.invalid/fixture.mp4": "h264.mp4",
    "https://transfer.invalid/video.mp4": "h264.mp4",
    "https://transfer.invalid/audio.m4a": "aac.m4a",
    "https://transfer.invalid/audio.mp4": "aac.mp4",
    "https://transfer.invalid/combined.mp4": "combined.mp4",
}


class PacedBody(io.RawIOBase):
    """Serve a fixture in small, delayed reads so lifecycle tests can act during a transfer."""

    def __init__(self, data, checkpoint, chunk=512, delay=0.5):
        self.data = io.BytesIO(data)
        self.checkpoint = checkpoint
        self.chunk = chunk
        self.delay = delay

    def readable(self):
        return True

    def read(self, amount=-1):
        until = monotonic() + self.delay
        while (remaining := until - monotonic()) > 0:
            self.checkpoint()
            sleep(min(remaining, 0.05))
        return self.data.read(min(self.chunk, amount) if amount >= 0 else self.chunk)


FIXTURE_VALIDATOR = ("ETag", '"downwind-fixture-1"')
CHANGED_VALIDATOR = ("ETag", '"downwind-fixture-2"')


class FixtureRanges(io.RawIOBase):
    """Serve a fixture from an offset like a validated range stream, honoring If-Range semantics."""

    def __init__(self, data, offset, validator, current, checkpoint, evidence, chunk, delay):
        self.data = data
        self.position = offset
        self.expected = validator
        self.validator = current
        self.checkpoint = checkpoint
        self.evidence = evidence
        self.chunk = chunk
        self.delay = delay
        self.opened = False

    def readable(self):
        return True

    def read(self, amount=-1):
        self.checkpoint()
        if not self.opened:
            self.opened = True
            self.evidence["requests"] = self.evidence.get("requests", 0) + 1
            self.evidence["first_offset"] = self.position
            if self.expected is not None and self.expected != self.validator:
                raise TransferError("ARTIFACT_MISMATCH")
        until = monotonic() + self.delay
        while (remaining := until - monotonic()) > 0:
            self.checkpoint()
            sleep(min(remaining, 0.05))
        size = self.chunk if amount < 0 else min(self.chunk, amount)
        data = self.data[self.position:self.position + size]
        self.position += len(data)
        self.evidence["served_bytes"] = self.evidence.get("served_bytes", 0) + len(data)
        return data


def run_resumable(native_dir, filename, url, limit, scenario, poll_job):
    from downwind_media import resumable_scenario
    from downwind_transfer import stage_resumable

    mode, _, key, boot = resumable_scenario(scenario) or ("", "", "", None)
    fixture_name = FIXTURES.get(url)
    if mode not in ("RESUMABLE", "RESUMABLE_PACED", "RESUMABLE_CHANGED") or fixture_name is None:
        return json.dumps({"failure": "POLICY_DENIED"})
    fixture = (Path(sys.prefix) / "media-fixtures" / fixture_name).read_bytes()
    if len(fixture) > limit:
        return json.dumps({"failure": "SIZE_LIMIT"})
    current = CHANGED_VALIDATOR if mode == "RESUMABLE_CHANGED" else FIXTURE_VALIDATOR
    evidence = {}

    def open_from(offset, validator, checkpoint):
        # Paced: about 0.25 s per 512 bytes, so a test can act mid-transfer. Changed: small reads, no delay.
        chunk = 64 * 1024 if mode == "RESUMABLE" else 512
        return FixtureRanges(fixture, offset, validator, current, checkpoint, evidence, chunk,
                             0.25 if mode == "RESUMABLE_PACED" else 0)

    try:
        result = stage_resumable(native_dir, filename, len(fixture), key, open_from, poll_job, boot=boot,
                                 evidence=evidence)
    except TransferError as error:
        result = {"failure": error.args[0]}
    except OSError:
        result = {"failure": "STORAGE"}
    except Exception:
        result = {"failure": "ENGINE"}
    result["evidence"] = evidence
    return json.dumps(result)


def run(native_dir, filename, url, limit, scenario, poll_job):
    if scenario.startswith("RESUMABLE"):
        return run_resumable(native_dir, filename, url, limit, scenario, poll_job)

    def open_fixture(request_url, checkpoint):
        fixture_name = FIXTURES.get(request_url)
        if fixture_name is None:
            raise TransferError("POLICY_DENIED")
        fixture = (Path(sys.prefix) / "media-fixtures" / fixture_name).read_bytes()
        if scenario == "PACED":
            return PacedBody(fixture, checkpoint), len(fixture)
        if scenario == "INTERRUPTED":
            return io.BytesIO(fixture[:6000]), len(fixture)
        if scenario == "UNKNOWN_LENGTH":
            return io.BytesIO(fixture), None
        if scenario == "STORAGE":
            Path(filename + ".part").mkdir()
        if scenario == "INVALID_MEDIA":
            fixture = b"Downwind synthetic non-media" * 200
        if scenario == "INCOMPLETE_MEDIA":
            fixture = fixture[:6000]
        return io.BytesIO(fixture), len(fixture)

    if scenario == "CONTROLLED_HTTPS":
        from downwind_transfer_controlled import run_controlled
        return run_controlled(native_dir, filename, url, limit, poll_job)

    evidence = None
    if scenario in ("REFERENCE_VIDEO", "REFERENCE_AUDIO"):
        from downwind_https import WHOLE_RANGE_LIMIT, open_https

        itag, content_type = ("160", "video/mp4") if scenario == "REFERENCE_VIDEO" else ("140", "audio/mp4")
        whole_range = 0 < limit <= WHOLE_RANGE_LIMIT
        evidence = {"itag": itag, "phase": "policy", "requests": 0, "expected_bytes": limit,
                    "body_idle_ms": 30_000, "range_requested": whole_range}

        def open_reference(request_url, checkpoint):
            body, length = open_https(request_url, limit, lambda target: authorize_reference(target, itag),
                                      checkpoint, evidence, allow_query=True, content_type=content_type,
                                      body_idle_seconds=30, whole_range=whole_range)
            if length != limit:
                body.close()
                raise TransferError("ARTIFACT_MISMATCH")
            return body, length

        open_fixture = open_reference

    try:
        result = stage(native_dir, filename, url, limit, open_fixture, poll_job, evidence=evidence)
    except TransferError as error:
        result = {"failure": error.args[0]}
    except OSError:
        result = {"failure": "STORAGE"}
    except Exception:
        result = {"failure": "ENGINE"}
    if evidence is not None:
        result["evidence"] = evidence
    return json.dumps(result)
