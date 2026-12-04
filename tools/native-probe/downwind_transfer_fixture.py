"""Debug-only transfer entry point. The default scenarios use a bundled file."""

import io
import json
import sys
from pathlib import Path

from downwind_transfer import TransferError, stage


FIXTURE_URL = "https://transfer.invalid/fixture.mp4"


def run(native_dir, filename, url, limit, scenario, poll_job):
    def open_fixture(request_url, checkpoint):
        if request_url != FIXTURE_URL:
            raise TransferError("POLICY_DENIED")
        fixture = (Path(sys.prefix) / "media-fixtures" / "h264.mp4").read_bytes()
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

    try:
        return json.dumps(stage(native_dir, filename, url, limit, open_fixture, poll_job))
    except TransferError as error:
        return json.dumps({"failure": error.args[0]})
    except OSError:
        return '{"failure":"STORAGE"}'
    except Exception:
        return '{"failure":"ENGINE"}'
