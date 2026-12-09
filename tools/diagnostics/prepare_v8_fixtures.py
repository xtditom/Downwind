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


def write_listing_workloads(fixture, provider, timed_provider, write):
    requests = fixture["challenge_requests"]()
    _, (_, table, _), (_, records, _) = fixture["player_shapes"]()
    replace = fixture["replace_once"]
    tables = table[table.index("const packed="):table.index("function FakeParameters()")]
    extra = ",\n".join(f'clip{i}:{{offset:{i}, fields:[{i % 13}, {i % 7}], group:"g{i % 23}"}}'
                        for i in range(8000, 24000))
    combined = replace(records, "\nfunction FakeParameters()", f"\n{tables}function FakeParameters()")
    combined = replace(combined, 'group:"g18"}};', 'group:"g18"},\n' + extra + "};")
    combined = replace(combined, '`${records.clip17?.group}', '`${rows[17][0]}-${packed.slice(0, 4)}-${records.clip17?.group}')
    write("listing-mixed", timed_provider._construct_stdin(combined, False, requests).encode("utf-8"))
    for name, size in (("helpers-1m", 1_048_576), ("helpers-large", 2_866_721)):
        player, count = fixture["repeated_helper_player"](size, provider, requests)
        source = provider._construct_stdin(player, False, requests).encode("utf-8")
        fixture["check"](len(source) == size, "Unexpected helper input size")
        write(name, source)
        print(name, "helper declarations", count)

    for name, count in (("heap-lower", 240_000), ("heap-upper", 1_280_000)):
        # Keep ordinary JS objects live through the engine's post-evaluation sample.
        # Expected checksum is the independent arithmetic sum of the integer inputs.
        source = f"""const count = {count};
const retained = new Array(count);
for (let i = 0; i < count; i++) retained[i] = {{id:i, next:i+1, group:i%23}};
globalThis.retained = retained;
let sum = 0;
for (let i = 0; i < count; i++) sum += retained[i].id;
console.log(JSON.stringify({{objects:count, sum}}));
"""
        write(name, source.encode("utf-8"))
        print(name, "expected", count, count * (count - 1) // 2)


def main(destination, profile=None):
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
        def verified_provider(kind):
            provider = fixture[kind](fixture["FixtureExtractor"](ydl), fixture["Logger"](), {})
            fixture["check"](provider.is_available() and all(
                script.source is fixture["ScriptSource"].PYPACKAGE and script.version == "0.8.0"
                for script in (provider._lib_script, provider._core_script)), "Unexpected EJS package")
            return provider

        provider = verified_provider("IsolatedQuickJSJCP")
        if profile == "--listing":
            write_listing_workloads(fixture, provider, verified_provider("TimedIsolatedJCP"), write)
            return
        if profile == "--preprocessing":
            provider = verified_provider("TimedIsolatedJCP")
        for name, player, _ in fixture["player_shapes"]():
            write(name, provider._construct_stdin(player, False, fixture["challenge_requests"]()).encode("utf-8"))

    if profile == "--preprocessing":
        return

    def capture_structured(source):
        write("structured", source)
        answer = source.count(b"total += (function (seed)") * 23
        print("structured expected", answer)
        return b"\0" + json.dumps({"answer": answer}).encode("utf-8")

    fixture["evaluate_isolated"] = capture_structured
    fixture["structured_control"]()


if __name__ == "__main__":
    if len(sys.argv) not in (2, 3) or (len(sys.argv) == 3 and sys.argv[2] not in ("--listing", "--preprocessing")):
        raise SystemExit("usage: prepare_v8_fixtures.py DESTINATION [--listing | --preprocessing]")
    main(Path(sys.argv[1]), sys.argv[2] if len(sys.argv) == 3 else None)
