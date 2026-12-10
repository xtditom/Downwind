# Runs ahead of the shared extraction script. `downwind_engine` is None for the bundled engine,
# or the path of a downloaded yt-dlp release that Android has already authenticated.
import importlib
import sys


def _select_engine(path):
    previous = getattr(sys, "_downwind_engine", None)
    if previous == path:
        return
    modules = ("yt_dlp", "yt_dlp_ejs", "downwind_ejs", "downwind_https", "downwind_transfer",
               "downwind_transfer_controlled", "downwind_transfer_fixture", "downwind_media")
    for name in list(sys.modules):
        if name.split(".")[0] in modules:
            del sys.modules[name]
    if previous:
        sys.path.remove(previous)
        sys.path_importer_cache.pop(previous, None)
    if path:
        sys.path.insert(0, path)
    importlib.invalidate_caches()
    sys._downwind_engine = path


engine_load_failed = False
_select_engine(downwind_engine)
if downwind_engine:
    try:
        import downwind_ejs
        import downwind_media
        import yt_dlp.extractor.youtube
    except Exception:
        # Continue on the bundled engine. The host removes the failed download from use.
        engine_load_failed = True
        _select_engine(None)
