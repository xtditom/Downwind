# Runs in the shared extraction script's scope. Only packaged in the opt-in build.
try:
    check(probe_executable == REFERENCE_URL, "owner_approval_required")
    probe_report = read_live_metadata(REFERENCE_URL, reference=True, select_pair=True, qualified_only=True)
except Stop as error:
    probe_report = f"Metadata preflight FAIL | {error}"
except Exception as error:
    probe_report = f"Metadata preflight FAIL | {type(error).__name__}"
