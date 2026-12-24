"""Offline check of which sources a listing offers and how a refusal is reported, run on this PC.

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


def reply(status="OK", reason=None, **details):
    """One player response. [details] adds to videoDetails."""
    playability = {"status": status}
    if reason:
        playability["reason"] = reason
    return {"playabilityStatus": playability,
            "videoDetails": {"videoId": VIDEO_ID, "title": "t", "lengthSeconds": "42", "isLiveContent": False,
                             **details},
            "streamingData": {"adaptiveFormats": picture() + track(2)}}


def refused(script, watch=None, player_source=None, first=None, second=None):
    """The report of a listing and the requests it made. An answer is a player response or (status, headers)."""
    answers = {"watch": watch or reply(), "player_source": player_source, "first": first or reply(),
               "second": second or reply()}
    asked = []

    def fetch(request, path, headers):
        kind = ("watch" if path.startswith("/watch") else "player_source" if path.startswith("/s/player/")
                else "second" if "first" in asked else "first")
        asked.append(kind)
        answer = answers[kind]
        if isinstance(answer, tuple):
            return answer[0], b"", answer[1]
        if kind == "watch":
            page = ("<html><script>ytcfg.set(" + json.dumps({"PLAYER_JS_URL": PLAYER_PATH})
                    + '); var ytInitialData = {"contents":{"fixture":true}}; var ytInitialPlayerResponse = '
                    + json.dumps(answer) + ";</script></html>")
            return 200, page.encode(), {"Content-Type": "text/html"}
        if kind == "player_source":
            return 200, b"var x={signatureTimestamp:12345};", {}
        return 200, json.dumps(answer).encode(), {"Content-Type": "application/json"}

    try:
        script["read_metadata"](f"https://www.youtube.com/watch?v={VIDEO_ID}", fetch, script["evaluate_isolated"],
                                standard_players=True, select_pair=True, qualified_only=True)
    except script["Stop"] as error:
        report = script.get("failure_report", lambda value: f"Metadata preflight FAIL | {value}")(error)
        return report.removeprefix("Metadata preflight FAIL | ").split("\nRefusal evidence "), len(asked)
    return ["listed"], len(asked)


def refusal_cases():
    """Name, the answers, then the stop code with its evidence and the requests made before stopping."""
    sign_in = reply("LOGIN_REQUIRED", "Sign in to confirm you\u2019re not a bot")
    age = reply("LOGIN_REQUIRED", "Sign in to confirm your age")
    moved = "https://www.google.com/sorry/index?continue=private-text"
    yield "nothing refused", {}, ["listed"], 4
    yield "sign-in demanded by the watch page", {"watch": sign_in}, \
        ["player_request_refused", "watch.login_required"], 1
    yield "sign-in demanded by the first client", {"first": sign_in}, \
        ["player_request_refused", "tv_samsung.login_required"], 3
    yield "sign-in demanded by the second client", {"second": sign_in}, \
        ["player_request_refused", "visionos.login_required"], 4
    yield "age check", {"watch": age}, ["player_access_denied", "watch.age"], 1
    yield "private video", {"watch": reply("LOGIN_REQUIRED", isPrivate=True)}, \
        ["player_access_denied", "watch.private"], 1
    yield "error", {"first": reply("ERROR", "Video unavailable")}, ["player_access_denied", "tv_samsung.error"], 3
    yield "unplayable", {"first": reply("UNPLAYABLE")}, ["player_access_denied", "tv_samsung.unplayable"], 3
    yield "a status this build does not know", {"watch": reply("private-text")}, \
        ["player_access_denied", "watch.other_status"], 1
    yield "rate limit on the watch page", {"watch": (429, {})}, ["upstream_rate_limited", "watch.http_429"], 1
    yield "rate limit on the player script", {"player_source": (429, {})}, \
        ["upstream_rate_limited", "player_js.http_429"], 2
    yield "rate limit on a client", {"first": (429, {})}, ["upstream_rate_limited", "tv_samsung.http_429"], 3
    yield "refused by HTTP", {"first": (403, {})}, ["upstream_http_error", "tv_samsung.http_403"], 3
    yield "server error", {"watch": (503, {})}, ["upstream_http_error", "watch.http_5xx"], 1
    yield "redirect to the traffic check", {"watch": (302, {"Location": moved})}, \
        ["traffic_check_redirect", "watch.redirect_sorry"], 1
    yield "redirect to consent", {"watch": (302, {"Location": "https://consent.youtube.com/m?continue=x"})}, \
        ["redirect_denied", "watch.redirect_consent"], 1
    yield "redirect within YouTube", {"watch": (301, {"Location": "/private-text"})}, \
        ["redirect_denied", "watch.redirect_youtube"], 1
    yield "redirect elsewhere", {"watch": (302, {"location": "https://private-text.invalid/sorry/"})}, \
        ["redirect_denied", "watch.redirect_other"], 1
    yield "redirect without a target", {"watch": (302, {})}, ["redirect_denied", "watch.redirect_unnamed"], 1
    ended = reply(isLiveContent=True)
    yield "ended livestream", {"watch": ended, "first": ended, "second": ended}, \
        ["public_video_required", "listing.live"], 4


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
    for name, answers, report, requests in refusal_cases():
        try:
            result = refused(script, **answers)
        except BaseException as error:
            result = f"{type(error).__name__}: {error}"
        passed = result == (report, requests)
        failed += not passed
        print(f"{'PASS' if passed else 'FAIL'} | {name}"
              + ("" if passed else f"\n       expected {(report, requests)}\n       got      {result}"))
    print(f"{'PASS' if not failed else 'FAIL'} | listing rules, {failed} failed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
