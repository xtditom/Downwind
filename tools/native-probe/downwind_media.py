"""Transfer entry point for listed YouTube media: bounded, validated range downloads.

The JNI bridge calls run(). Debug builds also package downwind_transfer_fixture, which serves the
offline, reference and controlled scenarios. Application builds contain only this module.
"""

import json
import re
from urllib.parse import parse_qsl, urlsplit

from downwind_transfer import TransferError, stage_resumable


RANGE_VIDEO_HEIGHTS = {"160": 144, "133": 240, "134": 360, "135": 480, "136": 720, "137": 1080}
RANGE_AUDIO_CODECS = {"140": "mp4a.40.2", "139": "mp4a.40.5"}


def resumable_scenario(scenario):
    """Split MODE:itag[:key=K][:boot=N]; None if malformed.

    The key names the upstream representation (itag and lmt) and defaults to the itag. Retained bytes
    are reused only under the same key. The boot count comes from Android.
    """
    parts = scenario.split(":")
    if not 2 <= len(parts) <= 4 or not re.fullmatch(r"[A-Za-z0-9_-]{1,64}", parts[1]):
        return None
    options = {}
    for part in parts[2:]:
        name, _, value = part.partition("=")
        if name in options or not (name == "key" and re.fullmatch(r"[A-Za-z0-9_-]{1,64}", value)
                                   or name == "boot" and re.fullmatch(r"[0-9]{1,9}", value)):
            return None
        options[name] = value
    boot = int(options["boot"]) if "boot" in options else None
    return parts[0], parts[1], options.get("key", parts[1]), boot


def authorize_reference(url, itag):
    """Admit only a googlevideo.com /videoplayback URL for the listed itag. Applied to every redirect hop."""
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
    if not scenario.startswith("INTERNAL_RANGE_"):
        try:
            from downwind_transfer_fixture import run as run_fixture
        except ImportError:
            return json.dumps({"failure": "POLICY_DENIED"})
        return run_fixture(native_dir, filename, url, limit, scenario, poll_job)

    from downwind_https import RangeBody

    mode, itag, key, boot = resumable_scenario(scenario) or ("", "", "", None)
    if mode == "INTERNAL_RANGE_VIDEO" and itag in RANGE_VIDEO_HEIGHTS:
        content_type = "video/mp4"
    elif mode == "INTERNAL_RANGE_AUDIO" and itag in RANGE_AUDIO_CODECS:
        content_type = "audio/mp4"
    else:
        return json.dumps({"failure": "POLICY_DENIED"})
    evidence = {"itag": itag, "requests": 0, "redirects": 0, "expected_bytes": limit, "range_requested": True}

    def open_from(offset, validator, checkpoint):
        authorize = lambda target: authorize_reference(target, itag)
        return RangeBody(url, limit, authorize, checkpoint, evidence, content_type, offset=offset, validator=validator)

    try:
        result = stage_resumable(native_dir, filename, limit, key, open_from, poll_job, boot=boot, evidence=evidence)
    except TransferError as error:
        result = {"failure": error.args[0]}
    except OSError:
        result = {"failure": "STORAGE"}
    except Exception:
        result = {"failure": "ENGINE"}
    result["evidence"] = evidence
    return json.dumps(result)
