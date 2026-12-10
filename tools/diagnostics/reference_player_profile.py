"""Capture or fingerprint a candidate reference player without executing JavaScript."""

import argparse
import hashlib
import json
import re
import sys
from datetime import datetime, timezone
from pathlib import Path
from time import monotonic
from types import SimpleNamespace
from unittest.mock import patch
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
VIDEO = "FaX-uawBMJw"
PLAYER = re.compile(r"/s/player/([0-9a-f]{8})/tv-player-ias\.vflset/tv-player-ias\.js")
INPUT = re.compile(r"[A-Za-z0-9_.~-]{1,128}")
WHEELS = {
    "yt_dlp-2026.11.23-py3-none-any.whl": "e9188e0c559905f7ee05acc1ba0b6fb3f310e7565bf6dea5f62b5300e0775e35",
    "yt_dlp_ejs-0.8.0-py3-none-any.whl": "79300e5fca7f937a1eeede11f0456862c1b41107ce1d726871e0207424f4bdb4",
    "certifi-2026.11.20-py3-none-any.whl": "7422df25243767b9877031a2248cb14d09ddac9beee846f4cef3d5c9191d488f",
}


def digest(data):
    return hashlib.sha256(data).hexdigest()


def read_bounded(path, limit):
    with path.open("rb") as source:
        data = source.read(limit + 1)
    if not data or len(data) > limit:
        raise ValueError("capture_file_size_denied")
    return data


def wheel_paths():
    paths = [ROOT / ".native-work/python-wheels" / wheel for wheel in WHEELS]
    if any(digest(path.read_bytes()) != WHEELS[path.name] for path in paths):
        raise ValueError("wheel_digest_mismatch")
    return paths


def n_values(values):
    if (not isinstance(values, list) or not 1 <= len(values) <= 8
            or not all(isinstance(value, str) and INPUT.fullmatch(value) for value in values)
            or len(set(values)) != len(values)):
        raise ValueError("unsupported_challenge_schema")
    return values


def capture(directory, wheels):
    sys.path[:0] = [str(path) for path in wheels] + [str(ROOT / "tools/native-probe")]
    source = ROOT / "app/src/debug/assets/youtube_metadata.py"
    probe = {"__name__": "downwind_capture"}
    exec(compile(source.read_bytes(), str(source), "exec"), probe)
    stop = probe["Stop"]
    check = probe["check"]
    provider = probe["MetadataQuickJSJCP"]
    constructor = provider._construct_stdin
    original_formats = probe["MetadataExtractor"]._list_formats
    deadline = monotonic() + 30
    trace = []
    wire = probe["DirectHttps"](SimpleNamespace(requests=trace))
    retained = None
    fetched = None

    def checkpoint(source):
        check(source == b"", "unexpected_runtime_dispatch")
        return b"\x00" if monotonic() < deadline else b"\x07"

    def ready(source):
        check(source == probe["READY_SOURCE"], "javascript_execution_denied")
        return b'\x00{"ready":true}'

    def transport(request, path, headers):
        nonlocal fetched
        kind = probe["request_class"](request)
        item = {"kind": kind, "path": path.split("?", 1)[0]}
        trace.append(item)
        status, body, response_headers = wire(request, path, headers)
        if kind == "GET player_source":
            fetched = (path, body)
        return status, body, {key: value for key, value in response_headers.items() if key.lower() != "set-cookie"}

    def public_formats(self, video_id, microformats, details, responses, player_url, duration=None):
        check(any(isinstance(row, dict) and not row.get("drmFamilies") and not row.get("licenseInfos")
                  and isinstance(row.get("url"), str) and row["url"].startswith("https://")
                  for response in responses for group in ("formats", "adaptiveFormats")
                  for row in (response.get("streamingData") or {}).get(group, ())), "no_unrestricted_https_rows")
        return original_formats(self, video_id, microformats, details, responses, player_url, duration)

    def intercept(self, player, cached, requests, /):
        nonlocal retained
        check(not cached and fetched is not None and len(requests) == 1, "capture_provenance")
        path, exact = fetched
        request = requests[0]
        check(PLAYER.fullmatch(path) and exact == player.encode("utf-8") and request.video_id == VIDEO
              and request.input.player_url == probe["ORIGIN"] + path, "capture_player_bytes_mismatch")
        check(request.type.value == "n", "unsupported_challenge_type")
        values = n_values(request.input.challenges)
        check(not re.search(rb"(?i)googlevideo\.com/videoplayback[?&][^\s\"\x27]{12,}|"
                            rb"(?:Bearer\s+|SAPISIDHASH\s+)[a-z0-9_.=-]{24,}", exact), "sensitive_player_content")
        assembled = constructor(self, player, cached, requests).encode("utf-8")
        check(0 < len(assembled) <= 8 * 1024 * 1024 and b"\0" not in assembled, "capture_source_limit")
        retained = (path, {
            "player.js": exact,
            "challenges.json": json.dumps([{"type": "n", "challenges": values}], ensure_ascii=True).encode(),
            "assembled.js": assembled,
        })
        raise stop("capture_complete")

    probe["evaluate_isolated"] = checkpoint
    with (directory / "attempt.json").open("x", encoding="utf-8") as marker:
        json.dump({"video": VIDEO, "utc": datetime.now(timezone.utc).isoformat()}, marker)
    try:
        with (patch.object(provider, "_construct_stdin", intercept),
              patch.object(probe["MetadataExtractor"], "_list_formats", public_formats)):
            probe["read_metadata"](probe["REFERENCE_URL"], probe["reference_transport"](transport, None),
                                   ready, standard_players=True)
    except stop as error:
        if str(error) != "capture_complete" or retained is None:
            raise ValueError(str(error)) from None
    finally:
        (directory / "request-trace.json").write_text(json.dumps(trace, indent=2), encoding="utf-8")
    if retained is None:
        raise ValueError("no_challenge_handoff")
    path, files = retained
    for name, data in files.items():
        with (directory / name).open("xb") as output:
            output.write(data)
    manifest = {"video": VIDEO, "host": probe["HOST"], "player_path": path, "player_executed": False,
                "wheels_sha256": WHEELS, "requests": trace, "captured_utc": datetime.now(timezone.utc).isoformat(),
                "files": {name: {"size": len(data), "sha256": digest(data)} for name, data in files.items()}}
    with (directory / "manifest.json").open("x", encoding="utf-8") as output:
        json.dump(manifest, output, indent=2)


def fingerprint(directory, wheels):
    manifest = json.loads(read_bounded(directory / "manifest.json", 16 * 1024))
    path = PLAYER.fullmatch(manifest["player_path"])
    if (not path or manifest["video"] != VIDEO or manifest["host"] != "www.youtube.com"
            or manifest["wheels_sha256"] != WHEELS or manifest["player_executed"] is not False
            or [item["kind"] for item in manifest["requests"]] !=
            ["GET watch", "POST player_api", "POST player_api", "GET player_source"]
            or [item["path"] for item in manifest["requests"]] !=
            ["/watch", "/youtubei/v1/player", "/youtubei/v1/player", manifest["player_path"]]
            or any(item["http_status"] != 200 or item["verified_tls"] != "TLSv1.3" for item in manifest["requests"])):
        raise ValueError("capture_metadata_mismatch")
    files = {}
    for name in ("player.js", "challenges.json", "assembled.js"):
        data = read_bounded(directory / name, 4096 if name == "challenges.json" else 8 * 1024 * 1024)
        if manifest["files"][name] != {"size": len(data), "sha256": digest(data)}:
            raise ValueError("capture_file_mismatch")
        files[name] = data.decode("utf-8", errors="strict")
    requests = json.loads(files["challenges.json"])
    if len(requests) != 1 or requests[0]["type"] != "n":
        raise ValueError("unsupported_challenge_type")
    values = n_values(requests[0]["challenges"])
    with ZipFile(wheels[1]) as wheel:
        root = "yt_dlp_ejs/yt/solver/"
        lib = wheel.read(root + "lib.min.js").decode()
        core = wheel.read(root + "core.min.js").decode()

    def render(challenges):
        payload = {"type": "player", "player": files["player.js"],
                   "requests": [{"type": "n", "challenges": challenges}], "output_preprocessed": False}
        return (f"        {lib}\n        Object.assign(globalThis, lib);\n        {core}\n"
                f"        console.log(JSON.stringify(jsc({json.dumps(payload)})));\n        ")

    assembled = render(values)
    if assembled != files["assembled.js"] or not 0 < len(assembled.encode()) <= 8 * 1024 * 1024:
        raise ValueError("pinned_wrapper_mismatch")
    print(f"player_sha256={manifest['files']['player.js']['sha256']}")
    print(f"candidate_record={path[1]}-tv {digest(render([]).encode())}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("capture", "fingerprint"))
    parser.add_argument("private_directory", type=Path)
    args = parser.parse_args()
    directory = args.private_directory.resolve(strict=True)
    if not directory.is_dir() or not directory.is_relative_to((ROOT / ".native-work").resolve()):
        parser.error("Use an access-restricted directory inside .native-work.")
    wheels = wheel_paths()
    if args.mode == "capture":
        capture(directory, wheels)
    fingerprint(directory, wheels)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, TypeError) as error:
        sys.exit(f"Reference profile operation failed ({type(error).__name__}).")
