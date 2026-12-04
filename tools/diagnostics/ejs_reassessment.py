"""Offline-only suffix for isolated_engine_probe.py, replacing its final entry block."""


def replace_once(source, old, new):
    check(source.count(old) == 1, "Unexpected pinned diagnostic anchor")
    return source.replace(old, new, 1)


class TimedIsolatedJCP(IsolatedQuickJSJCP):
    phases = ()
    reply_bytes = 0

    def _construct_stdin(self, player, preprocessed, requests, /):
        check(not preprocessed, "Unexpected diagnostic cache")
        source = super()._construct_stdin(player, preprocessed, requests)
        core = self._core_script.code
        marked = replace_once(core, "function u(t){const o=e.parse(t),s=function(e)",
                              "function u(t){mark();const o=e.parse(t);mark();const s=function(e)")
        marked = replace_once(marked, "return o.body.splice(0,0,...l),n.generate(o)",
                              "o.body.splice(0,0,...l);mark();const output=n.generate(o);mark();return output")
        marked = replace_once(marked, 'return Function("_result",e)(n),n',
                              'mark();const prepare=Function("_result",e);mark();prepare(n);mark();return n')
        marked = replace_once(marked, 'return"player"===e.type&&e.output_preprocessed',
                              'mark();return"player"===e.type&&e.output_preprocessed')
        source = replace_once(source, core, marked)
        body, marker, args = source.partition("console.log(JSON.stringify(jsc(")
        argument, trailer, after = args.rpartition(")));" )
        check(marker and trailer and not after.strip(), "Unexpected pinned result envelope")
        clock = "const stamps=[];const wallNow=Date.now;const mark=()=>stamps.push(wallNow());\n"
        return (clock + body + f"const result=jsc({argument});\n"
                "console.log(JSON.stringify({result, stamps}));")

    def _run_js_runtime(self, stdin, /):
        raw = super()._run_js_runtime(stdin)
        envelope = json.loads(raw)
        stamps = envelope["stamps"]
        check(len(stamps) == 8 and all(type(value) is int for value in stamps), "Unexpected phase markers")
        self.phases = (stamps[1] - stamps[0], stamps[2] - stamps[1], stamps[3] - stamps[2],
                       stamps[5] - stamps[4], stamps[6] - stamps[5], stamps[7] - stamps[6])
        check(min(self.phases) >= 0, "Non-monotonic stage sample")
        result = json.dumps(envelope["result"], separators=(",", ":"))
        self.reply_bytes = len(result.encode("utf-8"))
        return result


def player_shapes():
    # Packed metadata string and a numeric lookup tree, with a variable-declared factory.
    packed = ":".join(f"clip{index:06x}" for index in range(89000))
    rows = ",".join(f"[{index * 7},{index % 29}]" for index in range(4096))
    table = replace_once(PLAYER, "function FakeParameters()", f'const packed="{packed}";\n'
                         f"const rows=[{rows}];\nfunction FakeParameters()")
    table = replace_once(table, "function makeParameters(url, key, value)",
                         "const makeParameters = function (url, key, value)")
    table = replace_once(table, '"fixture-" + this.values.n',
                         'rows[17][0] + "-" + packed.slice(0, 4) + "-" + this.values.n')

    # A two-statement envelope, assignment factory, object records and nested lookup.
    records = ",\n".join(f'clip{i}:{{offset:{i}, fields:[{i % 13}, {i % 7}], group:"g{i % 23}"}}'
                         for i in range(8000))
    objects = replace_once(PLAYER, "(function () {", "var localEnvelope=0;\n(function () {\n'use strict';")
    objects = replace_once(objects, "}).call(null);", "})();")
    objects = replace_once(objects, "function FakeParameters()", f"const records={{{records}}};\nfunction FakeParameters()")
    objects = replace_once(objects, "function makeParameters(url, key, value)",
                           "let makeParameters; makeParameters = function (url, key, value)")
    objects = replace_once(objects, '"fixture-" + this.values.n',
                           '`${records.clip17?.group}-${records.clip17.offset}-${this.values.n}`')
    return (("small", PLAYER, "fixture-xyz"), ("packed-table", table, "119-clip-xyz"),
            ("object-records", objects, "g17-17-xyz"))


def structured_control():
    # Keep the size and structure of the existing Kotlin control.
    size = 2_866_721
    start = "let total = 0;\n"
    end = "\nconsole.log(JSON.stringify({answer:total}));"
    block = '''total += (function (seed) {
            const record = { category: "local", values: [seed, seed + 2, seed * 2] };
            function score(item) { return item.values.reduce((sum, value) => sum + value, 0); }
            return score(record) + record.category.length;
        })(4);
        '''
    repetitions, padding = divmod(size - len(start) - len(end), len(block))
    raw = start + block * repetitions + " " * padding + end
    result = evaluate_isolated(raw.encode("utf-8"))
    check(result[0] == 0 and json.loads(result[1:]) == {"answer": repetitions * 23}, "Structured control failed")
    return f"Reassessment | structured source={size}B result={len(result)-1}B correct=true"


def run_reassessment():
    plugin_dirs.value = []
    options = {"quiet": True, "remote_components": [], "cachedir": False, "proxy": "", "js_runtimes": {}}
    logger = Logger()
    report = [structured_control()]
    with OfflineYoutubeDL(options, auto_init=False) as ydl:
        for name, player, answer in player_shapes():
            ie = FixtureExtractor(ydl)
            ie.player = player
            provider = TimedIsolatedJCP(ie, logger, {})
            check(provider.is_available() and all(
                script.source is ScriptSource.PYPACKAGE and script.version == "0.8.0"
                for script in (provider._lib_script, provider._core_script)), "Unexpected EJS package")
            try:
                correct = solve(provider) == [{"xyz": answer}, {"abcd": "dcba"}]
            except (JsChallengeProviderError, RuntimeError):
                correct = False
            report.append(f"Reassessment | {name} player={len(player.encode())}B source={provider.last_source_size}B "
                          f"result={provider.reply_bytes}B wire={provider.last_result_size}B correct={str(correct).lower()} "
                          f"phase_ms={','.join(map(str, provider.phases)) or 'unavailable'}")
            check(correct or not provider.phases, "Incorrect known-answer result")

    # Use the existing trusted CLI only for a third, independent small known-answer comparison.
    if REFERENCE_CLI:
        cli_path = str(Path(probe_executable) / "libqjs.so")
        with tempfile.TemporaryDirectory(prefix="reassessment-cli-", dir=sys.prefix) as scratch:
            previous = tempfile.tempdir
            tempfile.tempdir = scratch
            try:
                with OfflineYoutubeDL({**options, "js_runtimes": {"quickjs": {"path": cli_path}}}, auto_init=False) as ydl:
                    cli = QuickJSJCP(FixtureExtractor(ydl), logger, {})
                    check(solve(cli) == [{"xyz": "fixture-xyz"}, {"abcd": "dcba"}], "Trusted comparison differed")
            finally:
                tempfile.tempdir = previous
        report.append("Trusted CLI small fixture PASS")
    report.append("Offline EJS PASS")
    return "\n".join(report)


try:
    probe_report = run_reassessment()
except Exception as error:
    probe_report = f"Offline EJS FAIL | {type(error).__name__}"
