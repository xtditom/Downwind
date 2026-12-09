import json
from itertools import count
from pathlib import Path
import sys
import tempfile

from yt_dlp import YoutubeDL
from yt_dlp.extractor.common import InfoExtractor
from yt_dlp.extractor.youtube.jsc._builtin.ejs import ScriptSource, ScriptType
from yt_dlp.extractor.youtube.jsc._builtin.quickjs import QuickJSJCP
from yt_dlp.extractor.youtube.jsc.provider import (
    JsChallengeProviderError,
    JsChallengeRequest,
    JsChallengeType,
    NChallengeInput,
    SigChallengeInput,
)
from yt_dlp.globals import plugin_dirs
from yt_dlp.utils._jsruntime import JsRuntimeInfo

from downwind_ejs import CompactQuickJSJCP


RUNTIME = JsRuntimeInfo("quickjs-ng", "downwind-isolated:ba8db47", "0.18.0", (0, 18, 0))
TRANSPORT_ERRORS = {
    1: "evaluation error", 2: "result too large", 3: "cooperative deadline", 4: "missing result",
    5: "invalid input", 6: "invalid JSON", 7: "deadline", 8: "cancelled", 9: "worker died",
    10: "busy", 11: "protocol error", 12: "runtime load error", 13: "unconfirmed cleanup",
}


class IsolatedQuickJSJCP(CompactQuickJSJCP):
    last_source_size = 0
    last_result_size = 0

    @property
    def runtime_info(self):
        return RUNTIME

    def _run_js_runtime(self, stdin, /):
        try:
            source = stdin.encode("utf-8", errors="strict")
            self.last_source_size = len(source)
            result = evaluate_isolated(source)
            self.last_result_size = len(result) - 1
            if result[0]:
                raise JsChallengeProviderError(
                    f"Isolated QuickJS: {TRANSPORT_ERRORS.get(result[0], 'unknown status')}")
            return result[1:].decode("utf-8", errors="strict")
        except (IndexError, UnicodeError, RuntimeError, ValueError) as error:
            raise JsChallengeProviderError("Isolated QuickJS transport error") from error


class OriginalOutputJCP(IsolatedQuickJSJCP):
    def _construct_stdin(self, player, preprocessed, requests, /):
        return QuickJSJCP._construct_stdin(self, player, preprocessed, requests)


# Written locally for the pinned solver's AST recognizer. It performs no I/O.
PLAYER = """
(function () {
    function FakeParameters() { this.values = {}; }
    FakeParameters.prototype.set = function (key, value) { this.values[key] = value; };
    FakeParameters.prototype.get = function (key) { return this.values[key]; };
    FakeParameters.prototype.finish = function () {
        if (this.values.s) this.values.s = this.values.s.split("").reverse().join("");
        if (this.values.n) this.values.n = "fixture-" + this.values.n;
    };
    function makeParameters(url, key, value) {
        const params = new FakeParameters();
        params.set("alr", "yes");
        params.set(key, value);
        return params;
    }
}).call(null);
"""
PLAYER_ID = "downwind-offline-player"


class FixtureExtractor(InfoExtractor):
    player = PLAYER

    def _load_player(self, video_id, player_url, *args, **kwargs):
        check(player_url == PLAYER_ID, "Unexpected fixture player identity")
        return self.player


class OfflineYoutubeDL(YoutubeDL):
    def urlopen(self, request):
        raise RuntimeError("Network requests are disabled")


class Logger:
    def debug(self, message):
        pass

    info = debug

    def warning(self, message):
        raise RuntimeError(f"Unexpected EJS warning: {message}")


def check(condition, message):
    if not condition:
        raise RuntimeError(message)


def challenge_requests():
    return [
        JsChallengeRequest(JsChallengeType.N, NChallengeInput(PLAYER_ID, ["xyz"])),
        JsChallengeRequest(JsChallengeType.SIG, SigChallengeInput(PLAYER_ID, ["abcd"])),
    ]


def solve(provider):
    responses = list(provider.bulk_solve(challenge_requests()))
    check(len(responses) == 2 and all(item.error is None and item.response for item in responses),
          f"Provider failed synthetic challenges: {[item.error for item in responses]}")
    return [item.response.output.results for item in responses]


def repeated_helper_player(size, provider, requests):
    # Repeated sibling functions model parser and AST traversal pressure in a locally written player.
    block = ('function helper%d(entry){const item={parts:[entry,entry+1],tag:"fixture"};'
             'return item.parts.map((value,index)=>value+index).join(item.tag);}\n')
    marker = "    function FakeParameters()"
    budget = size - len(provider._construct_stdin(PLAYER, False, requests).encode("utf-8"))
    helpers = []
    for index in count():
        helper = block % index
        # The provider embeds player source as a JSON string. This fixture is ASCII.
        size_in_json = len(json.dumps(helper)) - 2
        if size_in_json > budget:
            break
        helpers.append(helper)
        budget -= size_in_json
    return PLAYER.replace(marker, "".join(helpers) + " " * budget + marker, 1), len(helpers)


def measure_ejs_workloads(ydl, logger, solutions, report, *, provider_type=IsolatedQuickJSJCP):
    for size in (1024 * 1024, 2_866_721):
        ie = FixtureExtractor(ydl)
        provider = provider_type(ie, logger, {})
        requests = challenge_requests()
        ie.player, helpers = repeated_helper_player(size, provider, requests)
        try:
            matched = solve(provider) == solutions
        except (JsChallengeProviderError, RuntimeError):
            matched = False
        check(provider.last_source_size == size, "Unexpected assembled workload size")
        profile = "compact" if provider_type is IsolatedQuickJSJCP else "original"
        report.append(f"Evaluator workload | ejs-{profile} source={size}B functions={helpers} "
                      f"result={provider.last_result_size}B correct={str(matched).lower()}")


def run():
    plugin_dirs.value = []
    options = {"quiet": True, "remote_components": [], "cachedir": False, "proxy": "", "js_runtimes": {}}
    logger = Logger()
    report = []
    with OfflineYoutubeDL(options, auto_init=False) as ydl:
        provider = IsolatedQuickJSJCP(FixtureExtractor(ydl), logger, {})
        check(not ydl._js_runtimes and not ydl.params["remote_components"] and not plugin_dirs.value,
              "Unexpected runtime discovery, plugin or remote component")
        check(provider.is_available() and provider.runtime_info == RUNTIME, "Missing isolated runtime identity")
        scripts = [provider._get_script(kind) for kind in (ScriptType.LIB, ScriptType.CORE)]
        check(all(script.source is ScriptSource.PYPACKAGE and script.version == "0.8.0" for script in scripts),
              "Pinned provider did not verify the local EJS scripts")
        fixture = (scripts[0].code + "\nObject.assign(globalThis, lib);\n" + scripts[1].code
                   + '\nconsole.log(JSON.stringify({solver:typeof jsc,answer:6*7}));\n')
        expected = {"solver": "function", "answer": 42}
        check(json.loads(provider._run_js_runtime(fixture)) == expected, "Isolated EJS fixture mismatch")
        solutions = solve(provider)
        check(solutions == [{"xyz": "fixture-xyz"}, {"abcd": "dcba"}], "Unexpected synthetic challenge solutions")
        requests = challenge_requests()
        original = OriginalOutputJCP(FixtureExtractor(ydl), logger, {})
        original_result = json.loads(original._run_js_runtime(original._construct_stdin(PLAYER, False, requests)))
        compact_result = json.loads(provider._run_js_runtime(provider._construct_stdin(PLAYER, False, requests)))
        check(isinstance(original_result.pop("preprocessed_player", None), str)
              and original_result == compact_result and provider.last_result_size < original.last_result_size,
              "Compact solver output differed beyond the optional field")
        report.append(f"EJS result bytes PASS | original={original.last_result_size} compact={provider.last_result_size}")
        report.append("EJS provider PASS | pinned 0.8.0 lib/core, upstream assembly and parsing, local N and SIG challenges")
        try:
            provider._run_js_runtime("throw new Error('local fixture');")
        except JsChallengeProviderError as error:
            check("evaluation error" in str(error), "Unexpected EJS provider error")
        else:
            raise RuntimeError("Provider accepted a failed evaluation")
        check(solve(provider) == solutions, "Isolated EJS recovery failed")
        report.append("EJS provider error and recovery PASS")
        measure_ejs_workloads(ydl, logger, solutions, report)
        check(solve(provider) == solutions, "Isolated EJS workload recovery failed")

    # Independently compare the trusted fixture after isolated execution has already passed.
    cli_path = str(Path(probe_executable) / "libqjs.so")
    with tempfile.TemporaryDirectory(prefix="isolated-cli-compare-", dir=sys.prefix) as scratch:
        previous = tempfile.tempdir
        tempfile.tempdir = scratch
        try:
            with OfflineYoutubeDL({**options, "js_runtimes": {"quickjs": {"path": cli_path}}}, auto_init=False) as ydl:
                cli = QuickJSJCP(FixtureExtractor(ydl), logger, {})
                check(json.loads(cli._run_js_runtime(fixture)) == expected and solve(cli) == solutions,
                      "Trusted CLI and isolated fixture results differ")
        finally:
            tempfile.tempdir = previous
    report.append("Trusted CLI comparison PASS | identical expected fixture and challenge results")
    report.append("Offline EJS PASS")
    return "\n".join(report)


try:
    probe_report = run()
except Exception as error:
    probe_report = f"Offline EJS FAIL | {type(error).__name__}: {error}".encode("ascii", "backslashreplace").decode()
