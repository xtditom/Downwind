"""Assemble the existing trusted EJS comparison inputs without evaluating JavaScript."""

import hashlib
import json
from pathlib import Path
import sys


ROOT = Path(__file__).resolve().parents[2]
WHEELS = {
    "yt_dlp-2026.11.23-py3-none-any.whl": "e9188e0c559905f7ee05acc1ba0b6fb3f310e7565bf6dea5f62b5300e0775e35",
    "yt_dlp_ejs-0.8.0-py3-none-any.whl": "79300e5fca7f937a1eeede11f0456862c1b41107ce1d726871e0207424f4bdb4",
}


def definitions(path, entry):
    source, marker, _ = path.read_text(encoding="utf-8").rpartition(entry)
    if not marker:
        raise RuntimeError(f"Missing expected fixture entry in {path.name}")
    return compile(source, str(path), "exec")


def main(destination):
    for name, digest in WHEELS.items():
        path = ROOT / ".native-work/python-wheels" / name
        if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
            raise RuntimeError(f"Unexpected wheel digest: {name}")
        sys.path.insert(0, str(path))
    sys.path.insert(0, str(ROOT / "tools/native-probe"))

    fixture = {}
    exec(definitions(ROOT / "tools/native-probe/isolated_engine_probe.py", "\ntry:\n    probe_report = run()"), fixture)
    exec(definitions(ROOT / "tools/diagnostics/ejs_reassessment.py", "\ntry:\n    probe_report = run_reassessment()"), fixture)
    fixture["plugin_dirs"].value = []
    destination.mkdir(parents=True, exist_ok=True)

    def write(name, source):
        (destination / f"{name}.js").write_bytes(source)
        print(name, len(source), hashlib.sha256(source).hexdigest())

    with fixture["OfflineYoutubeDL"]({"quiet": True, "remote_components": [], "cachedir": False,
                                     "proxy": "", "js_runtimes": {}}, auto_init=False) as ydl:
        for name, player, _ in fixture["player_shapes"]():
            provider = fixture["IsolatedQuickJSJCP"](fixture["FixtureExtractor"](ydl), fixture["Logger"](), {})
            fixture["check"](provider.is_available() and all(
                script.source is fixture["ScriptSource"].PYPACKAGE and script.version == "0.8.0"
                for script in (provider._lib_script, provider._core_script)), "Unexpected EJS package")
            write(name, provider._construct_stdin(player, False, fixture["challenge_requests"]()).encode("utf-8"))

    def capture_structured(source):
        write("structured", source)
        answer = source.count(b"total += (function (seed)") * 23
        print("structured expected", answer)
        return b"\0" + json.dumps({"answer": answer}).encode("utf-8")

    fixture["evaluate_isolated"] = capture_structured
    fixture["structured_control"]()


if __name__ == "__main__":
    main(Path(sys.argv[1]))
