# Offline compatibility check for a candidate engine. Runs in the shared extraction script's scope
# and makes no network request. `probe_executable` is the version that Android expects.
def check_engine(expected):
    from inspect import signature

    import yt_dlp

    check(not engine_load_failed, "engine_load_failed")
    check(YTDLP_VERSION == expected and downwind_engine and yt_dlp.__file__.startswith(downwind_engine),
          "engine_version_mismatch")
    # Private extractor hooks that enforce the app's session and client policy.
    hooks = {
        "_extract_context": 3, "_extract_player_response": 2, "_get_checkok_params": 0,
        "_get_requested_clients": 4, "_initial_extract": 1, "_initialize_consent": 1,
        "_initialize_pref": 1, "_is_agegated": 1, "_list_formats": 7, "_search_json": 2,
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
        MetadataExtractor(ydl, evaluate_isolated, register=register).initialize()
    check(len(prefixes) == 1, "evaluator_unavailable")
    # Load the release's solver scripts in the isolated runtime.
    preamble, marker, _ = prefixes[0].rpartition(b"console.log(JSON.stringify(")
    check(marker, "evaluator_unavailable")
    check(json.loads(result_text(evaluate_isolated(preamble + READY_SOURCE))) == {"ready": True},
          "evaluator_unavailable")


try:
    check_engine(probe_executable)
    probe_report = "Engine check PASS"
except Stop as error:
    probe_report = f"Engine check FAIL | {error}"
except Exception as error:
    probe_report = f"Engine check FAIL | {type(error).__name__}"
