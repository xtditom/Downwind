# Offline compatibility check for an engine. Runs in the shared extraction script's scope and makes no
# network request. `probe_executable` is the version that Android expects.

# A stand-in for YouTube's player with transforms of our own, so the right answers are known without
# running any solver. Its shape is the oldest one that EJS recognizes: a function that sets "alr" to
# "yes". An EJS release that stops recognizing it is rejected until this fixture is updated.
CHECK_PLAYER = """var _yt_player = {};
(function (g) {
  var window = this;
  var steps = {
    reverse: function (a) { a.reverse() },
    drop: function (a, count) { a.splice(0, count) },
    swap: function (a, at) { var first = a[0]; a[0] = a[at % a.length]; a[at % a.length] = first }
  };
  var Address = function () { this.fields = {} };
  Address.prototype.set = function (key, value) { this.fields[key] = value };
  Address.prototype.get = function (key) { return this.fields[key] };
  Address.prototype.decode = function () {
    var s = this.fields.s;
    if (s) {
      var a = decodeURIComponent(s).split("");
      steps.swap(a, 3);
      steps.drop(a, 2);
      steps.reverse(a);
      this.fields.s = encodeURIComponent(a.join(""));
    }
    var n = this.fields.n;
    if (n) {
      var b = n.split("");
      steps.reverse(b);
      b.push.apply(b, b.splice(0, 5));
      this.fields.n = b.join("");
    }
  };
  g.address = function (url, name, signature) {
    var result = new Address();
    result.set("alr", "yes");
    if (signature) result.set(name, signature);
    return result;
  };
})(_yt_player);
"""
CHECK_PLAYER_URL = f"{ORIGIN}/s/player/00000000/check.vflset/base.js"
# Challenge and known answer for each kind.
CHECK_N = ("Qw3rTy8UiOp1AsDf", "pOiU8yTr3wQfDsA1")
CHECK_SIG = ("0123456789abcdefghijklmnopqrstuvwxyzABCDEF", "FEDCBAzyxwvutsrqponmlkjihgfedcba98765402")


def check_engine(expected):
    from inspect import signature

    import yt_dlp
    import yt_dlp_ejs
    from yt_dlp.extractor.youtube.jsc.provider import (
        JsChallengeRequest,
        NChallengeInput,
        SigChallengeInput,
    )

    check(not engine_load_failed, "engine_load_failed")
    check(YTDLP_VERSION == expected, "engine_version_mismatch")
    # A downloaded engine must supply the extractor and the solver scripts that are checked here.
    check(not downwind_engine or (yt_dlp.__file__.startswith(downwind_engine)
                                  and yt_dlp_ejs.__file__.startswith(downwind_engine)),
          "engine_version_mismatch")
    # Private extractor hooks that enforce the app's session and client policy.
    hooks = {
        "_extract_context": 3, "_extract_player_response": 2, "_get_checkok_params": 0,
        "_get_requested_clients": 4, "_initial_extract": 1, "_initialize_consent": 1,
        "_initialize_pref": 1, "_is_agegated": 1, "_list_formats": 7, "_load_player": 2, "_search_json": 2,
    }
    for name, minimum in hooks.items():
        hook = getattr(YoutubeIE, name, None)
        check(callable(hook), "engine_hook_missing")
        if name == "_get_checkok_params":
            continue
        check(len(signature(hook).parameters) >= minimum, "engine_hook_changed")
    check(isinstance(getattr(YoutubeIE, "_YT_INITIAL_PLAYER_RESPONSE_RE", None), str), "engine_hook_missing")

    def deny(*args):
        raise Stop("download_denied")

    prefixes = []

    def register(prefix):
        result_text(evaluate_isolated(PROGRAM_HEADER + prefix))
        prefixes.append(prefix)

    with MetadataDownloader(submitted_video(REFERENCE_URL), deny, standard_players=True) as ydl:
        extractor = MetadataExtractor(ydl, evaluate_isolated, register=register)
        extractor.initialize()
        check(len(prefixes) == 1, "evaluator_unavailable")
        # Load the release's solver scripts in the isolated runtime.
        preamble, marker, _ = prefixes[0].rpartition(b"console.log(JSON.stringify(")
        check(marker, "evaluator_unavailable")
        check(json.loads(result_text(evaluate_isolated(preamble + READY_SOURCE))) == {"ready": True},
              "evaluator_unavailable")
        # Solve known challenges the way a listing does, with the stand-in in place of a download.
        extractor._load_player = lambda video_id, player_url, fatal=True: CHECK_PLAYER
        solved = extractor._jsc_director.bulk_solve([
            JsChallengeRequest(JsChallengeType.N, NChallengeInput(CHECK_PLAYER_URL, [CHECK_N[0]])),
            JsChallengeRequest(JsChallengeType.SIG, SigChallengeInput(CHECK_PLAYER_URL, [CHECK_SIG[0]])),
        ])
        answers = {request.type: response.output.results for request, response in solved}
        check(answers == {JsChallengeType.N: dict([CHECK_N]), JsChallengeType.SIG: dict([CHECK_SIG])},
              "challenge_mismatch")


try:
    check_engine(probe_executable)
    probe_report = "Engine check PASS"
except Stop as error:
    probe_report = f"Engine check FAIL | {error}"
except Exception as error:
    probe_report = f"Engine check FAIL | {type(error).__name__}"
