"""Offline check of which sources a listing offers, run on this PC.

Runs the production listing script and the pinned yt-dlp on made-up YouTube responses, with networking blocked.
Needs Python 3.11 or later (yt-dlp's minimum) and the pinned wheels in .native-work/python-wheels.
"""

import json
from pathlib import Path
import socket
import sys
from urllib.parse import parse_qs, urlsplit

ROOT = Path(__file__).resolve().parents[2]
WHEELS = ROOT / ".native-work" / "python-wheels"
VIDEO_ID = "DwFixture01"
PLAYER_PATH = "/s/player/0123abcd/player_ias.vflset/en_US/base.js"
AUDIO_TYPES = {140: 'audio/mp4; codecs="mp4a.40.2"', 139: 'audio/mp4; codecs="mp4a.40.5"',
               251: 'audio/webm; codecs="opus"', 249: 'audio/webm; codecs="opus"'}


def refuse_network(*_args, **_kwargs):
    raise RuntimeError("this check is offline")


def load_listing_script():
    if sys.version_info < (3, 11):
        sys.exit("Python 3.11 or later is needed (yt-dlp's minimum).")
    socket.socket.connect = refuse_network
    socket.getaddrinfo = refuse_network
    sys.dont_write_bytecode = True
    wheels = []
    for name in ("yt_dlp", "yt_dlp_ejs", "certifi"):
        found = sorted(WHEELS.glob(f"{name}-*.whl"))
        if len(found) != 1:
            sys.exit(f"Expected one {name} wheel in {WHEELS}, found {len(found)}.")
        wheels.append(str(found[0]))
    sys.path[:0] = [str(ROOT / "tools" / "native-probe"), *wheels]
    # The script expects the host to provide the isolated evaluator. These fixtures carry no challenge.
    script = {"__name__": "listing_check",
              "evaluate_isolated": lambda source: b"\x00" + (b'{"ready":true}' if source else b"")}
    path = ROOT / "app" / "src" / "engine" / "assets" / "youtube_metadata.py"
    exec(compile(path.read_text(encoding="utf-8"), str(path), "exec"), script)
    return script


def stream(itag, mime, version, *, size="1000000", **extra):
    """One raw format. [version] is the URL's lmt, so that the chosen row can be told apart."""
    row = dict(itag=itag, url=f"https://r1.googlevideo.com/videoplayback?itag={itag}&lmt={version}",
               mimeType=mime, bitrate=100000, **extra)
    if size:
        row["contentLength"] = size
    return row


def picture():
    return [stream(136, 'video/mp4; codecs="avc1.4d401f"', 1, width=1280, height=720, fps=30)]


def track(version, track_id=None, name=None, default=False, itags=(140, 139, 251), **extra):
    """The audio rows of one language. Without [track_id] YouTube names no track."""
    if track_id:
        extra["audioTrack"] = {"id": track_id, "displayName": name, "audioIsDefault": default}
    return [stream(itag, AUDIO_TYPES[itag], version, **extra) for itag in itags]


def listed(script, first, second):
    """The sources offered when the two YouTube clients answer with [first] and [second], as itag:version."""
    def response(formats):
        return {"playabilityStatus": {"status": "OK"},
                "videoDetails": {"videoId": VIDEO_ID, "title": "t", "lengthSeconds": "42", "isLiveContent": False},
                "streamingData": {"adaptiveFormats": formats}}

    answers = iter((first, second))

    def fetch(request, path, headers):
        if path.startswith("/watch"):
            page = ("<html><script>ytcfg.set(" + json.dumps({"PLAYER_JS_URL": PLAYER_PATH})
                    + '); var ytInitialData = {"contents":{"fixture":true}}; var ytInitialPlayerResponse = '
                    + json.dumps(response([])) + ";</script></html>")
            return 200, page.encode(), {"Content-Type": "text/html"}
        if path.startswith("/s/player/"):
            return 200, b"var x={signatureTimestamp:12345};", {}
        return 200, json.dumps(response(next(answers))).encode(), {"Content-Type": "application/json"}

    fields, _ = script["read_metadata"](f"https://www.youtube.com/watch?v={VIDEO_ID}", fetch,
                                        script["evaluate_isolated"], standard_players=True, select_pair=True,
                                        qualified_only=True)
    offered = [f"{source['itag']}:{parse_qs(urlsplit(source['url']).query)['lmt'][0]}"
               for source in fields["private_pair"]]
    return offered, (fields.get("audio_tracks"), fields.get("audio_track_marked"))


ORIGINAL = ("bn.4", "Bangla original")
DUB = ("en-US.10", "English (US)")


def cases():
    """Name, both clients' answers, the sources offered and (languages listed, mark that chose one)."""
    single = picture() + track(2)
    yield "one unnamed track", single, single, ["136:1", "140:2", "139:2", "251:2"], (0, "none")
    named = picture() + track(2, *ORIGINAL, True)
    yield "one named track", named, named, ["136:1", "140:2", "139:2", "251:2"], (1, "original")
    dubbed = picture() + track(3, *DUB, True) + track(2, *ORIGINAL)
    yield "original and dub", dubbed, dubbed, ["136:1", "140:2", "139:2", "251:2"], (2, "original")
    yield ("clients disagree on the default", dubbed,
           picture() + track(3, *DUB) + track(2, *ORIGINAL, True),
           ["136:1", "140:2", "139:2", "251:2"], (2, "original"))
    yield ("the same track listed twice", picture() + track(2, *ORIGINAL, True),
           picture() + track(2, *ORIGINAL, True, isDrc=False),
           ["136:1", "140:2", "139:2", "251:2"], (1, "original"))
    yield ("the first listing of a track has no size", picture() + track(4, *ORIGINAL, True, size=None),
           picture() + track(2, *ORIGINAL, True, isDrc=False),
           ["136:1", "140:2", "139:2", "251:2"], (1, "original"))
    default = picture() + track(3, "es.3", "Spanish") + track(2, "en.4", "English", True)
    yield "a default and no original", default, default, ["136:1", "140:2", "139:2", "251:2"], (2, "default")
    unmarked = picture() + track(3, "es.3", "Spanish") + track(2, "en.4", "English")
    yield "neither original nor default", unmarked, unmarked, ["136:1"], (2, "none")
    described = (picture() + track(3, "en.2", "English descriptive")
                 + track(2, "en.4", "English original", True))
    yield "a descriptive track", described, described, ["136:1", "140:2", "139:2", "251:2"], (2, "original")
    yield ("a name from one client only", picture() + track(2, "en.4", "English original", True, (140,)),
           picture() + track(2), ["136:1", "140:2", "139:2", "251:2"], (1, "original"))
    partial = picture() + track(2, *ORIGINAL, True, (140,)) + track(3, *DUB)
    yield "an itag that only the dub has", partial, partial, ["136:1", "140:2"], (2, "original")
    unlisted = picture() + track(2, *ORIGINAL, True, (249,)) + track(3, *DUB, itags=(140,))
    yield "the original only in an itag not offered", unlisted, unlisted, ["136:1"], (2, "original")
    twice = picture() + [stream(136, 'video/mp4; codecs="avc1.4d401f"', 5, width=1280, height=720, fps=30,
                                isDrc=False)] + track(2)
    yield "two sources for one picture", twice, twice, ["140:2", "139:2", "251:2"], (0, "none")


def main():
    script = load_listing_script()
    failed = 0
    for name, first, second, offered, tracks in cases():
        try:
            result = listed(script, first, second)
        except BaseException as error:  # The script's Stop is not an Exception.
            result = f"{type(error).__name__}: {error}"
        passed = result == (offered, tracks)
        failed += not passed
        print(f"{'PASS' if passed else 'FAIL'} | {name}"
              + ("" if passed else f"\n       expected {(offered, tracks)}\n       got      {result}"))
    print(f"{'PASS' if not failed else 'FAIL'} | listing rules, {failed} failed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
