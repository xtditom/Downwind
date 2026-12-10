# Runs in the shared extraction script's scope. Only packaged in the opt-in build.
observation = {}
try:
    # The host passes the canonical watch URL. This rejects any other form again.
    submitted_video(probe_executable)
    probe_report = read_live_metadata(probe_executable, reference=True, select_pair=True, qualified_only=True,
                                      observation=observation)
except Stop as error:
    probe_report = f"Metadata preflight FAIL | {error}"
except Exception as error:
    probe_report = f"Metadata preflight FAIL | {type(error).__name__}"
if observation:
    probe_report += "\nPlayer evidence " + json.dumps(observation)
if engine_load_failed:
    probe_report += "\nEngine load failed"
