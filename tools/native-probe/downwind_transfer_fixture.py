"""Debug-only transfer entry point. The default scenarios use a bundled file."""

import io
import json
import re
import sys
from pathlib import Path
from urllib.parse import parse_qsl, urlsplit

from downwind_transfer import TransferError, stage


FIXTURES = {
    "https://transfer.invalid/fixture.mp4": "h264.mp4",
    "https://transfer.invalid/video.mp4": "h264.mp4",
    "https://transfer.invalid/audio.m4a": "aac.m4a",
    "https://transfer.invalid/audio.mp4": "aac.mp4",
    "https://transfer.invalid/combined.mp4": "combined.mp4",
}


def authorize_reference(url, itag):
    from downwind_https import parse_destination

    host, _ = parse_destination(url, allow_query=True)
    parts = urlsplit(url)
    if not re.fullmatch(r"[a-z0-9-]{1,63}\.googlevideo\.com", host) or parts.path != "/videoplayback":
        raise TransferError("POLICY_DENIED")
    try:
        parameters = parse_qsl(parts.query, max_num_fields=100, strict_parsing=True)
    except ValueError:
        raise TransferError("POLICY_DENIED") from None
    if ([value for key, value in parameters if key == "itag"] != [itag]
            or any(key in ("range", "s", "pot") for key, _ in parameters)):
        raise TransferError("POLICY_DENIED")


def run(native_dir, filename, url, limit, scenario, poll_job):
    def open_fixture(request_url, checkpoint):
        fixture_name = FIXTURES.get(request_url)
        if fixture_name is None:
            raise TransferError("POLICY_DENIED")
        fixture = (Path(sys.prefix) / "media-fixtures" / fixture_name).read_bytes()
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
