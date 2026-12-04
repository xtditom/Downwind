"""Debug-only metadata driver for yt-dlp 2026.11.23."""
from http.client import HTTPSConnection
from io import BytesIO
from ipaddress import ip_address, ip_network
import json
from math import isfinite
import re
import socket
import ssl
import sys
from traceback import extract_tb
from threading import Event, Lock, Thread, enumerate as threads
from time import monotonic
from unittest.mock import patch
from urllib.parse import parse_qsl, urlsplit

import certifi
from yt_dlp import YoutubeDL
from yt_dlp.extractor.youtube import YoutubeIE
from yt_dlp.extractor.youtube.jsc._builtin.ejs import ScriptSource
from yt_dlp.extractor.youtube.jsc._builtin.quickjs import QuickJSJCP
from yt_dlp.extractor.youtube.jsc._director import JsChallengeRequestDirector
from yt_dlp.extractor.youtube.jsc.provider import JsChallengeRequest, JsChallengeType, NChallengeInput
from yt_dlp.globals import plugin_dirs
from yt_dlp.networking.common import Request, Response
from yt_dlp.utils._jsruntime import JsRuntimeInfo


LIVE_ENABLED = False
HOST = "www.youtube.com"
PLAYER_PATH = re.compile(r"/s/player/[0-9a-f]{8}/player_ias\.vflset/en_US/base\.js")
RESPONSE_LIMIT = 7 * 1024 * 1024
READY_SOURCE = b'console.log(JSON.stringify({ready:true}));'
REQUEST_LIMIT = 6
FORMAT_ROW_LIMIT = 40
FORMAT_VALUE_LIMIT = 32
VIDEO_CODEC = (r"(?:none|avc[13](?:\.[0-9A-Fa-f]{6})?|h26[456]|hevc"
               r"|(?:av01|vp0?[89]|hev1|hvc1|dvhe|dvh1)(?:\.[0-9A-Za-z]{1,6}){0,8})")
AUDIO_CODEC = r"(?:none|mp4a(?:\.[0-9A-Fa-f]{1,3}){0,3}|opus|vorbis|aac|ac-3|ec-3|ac3|eac3|flac|alac|mp3)"
NETWORK_THREAD = "downwind-metadata-network"
GLOBAL_V6 = ip_network("2000::/3")
HEADERS = {
    "accept", "accept-language", "content-type", "user-agent", "x-youtube-client-name",
    "x-youtube-client-version",
}
OPTIONS = {
    "quiet": True, "noprogress": True, "skip_download": True, "simulate": True,
    "noplaylist": True, "ignore_no_formats_error": True, "check_formats": False,
    "cachedir": False, "remote_components": [], "js_runtimes": {}, "proxy": "",
    "retries": 0, "extractor_retries": 0, "fragment_retries": 0, "geo_bypass": False,
    "extractor_args": {"youtube": {"player_client": ["web"], "webpage_client": ["web"], "skip": ["hls", "dash"],
                                   "player_skip": ["configs"], "player_js_variant": ["main"]}},
}


class Stop(BaseException):
    """An enforced boundary failure must propagate through yt-dlp's optional fetches."""


def check(condition, code):
    if not condition:
        raise Stop(code)


def still_running():
    status = evaluate_isolated(b"")
    check(status == b"\x00", "cancelled" if status == b"\x08" else "deadline")


def parsed_url(url):
    check(isinstance(url, str) and 0 < len(url) <= 2048
          and all(32 < ord(char) < 127 for char in url) and "\\" not in url and "#" not in url,
          "invalid_url")
    try:
        parts = urlsplit(url)
        check(parts.scheme == "https" and parts.netloc == HOST, "destination_denied")
        return parts
    except ValueError:
        raise Stop("invalid_url") from None


def submitted_video(url):
    parts = parsed_url(url)
    match = re.fullmatch(r"v=([A-Za-z0-9_-]{11})", parts.query)
    check(parts.path == "/watch" and match is not None, "single_video_required")
    return match[1]


def validate_request(request, video_id):
    parts = parsed_url(request.url)
    data, method = request.data, request.method
    query = parts.query
    if method == "GET" and data is None:
        if parts.path == "/watch":
            try:
                keys = parse_qsl(query, keep_blank_values=True, max_num_fields=4, strict_parsing=True)
            except ValueError:
                raise Stop("watch_query_denied") from None
            allowed = {"v": video_id, "bpctr": "9999999999", "has_verified": "1"}
            check(len(keys) == len(dict(keys)) and dict(keys).get("v") == video_id
                  and all(allowed.get(k) == v for k, v in keys), "watch_query_denied")
        else:
            check(not query and (parts.path == "/iframe_api" or PLAYER_PATH.fullmatch(parts.path)),
                  "endpoint_denied")
    elif method == "POST" and parts.path in ("/youtubei/v1/player", "/youtubei/v1/next"):
        check(query == "prettyPrint=false" and isinstance(data, bytes) and len(data) <= 32768,
              "api_request_denied")
        try:
            body = json.loads(data)
        except (ValueError, UnicodeError):
            raise Stop("api_request_denied") from None
        check(isinstance(body, dict) and body.get("videoId") == video_id
              and not any(key in body for key in ("playlistId", "continuation", "serviceIntegrityDimensions")),
              "api_target_denied")
    else:
        raise Stop("endpoint_denied")
    check(not any(name.lower() in ("cookie", "authorization", "proxy-authorization",
                                   "x-goog-authuser", "x-goog-pageid") for name in request.headers),
          "credentials_denied")
    # This is the complete set of headers forwarded to the socket.
    headers = {name: value for name, value in request.headers.items() if name.lower() in HEADERS}
    headers["Accept-Encoding"] = "identity"
    return parts.path + ("?" + query if query else ""), headers


def public_addresses(addresses):
    addresses = tuple(addresses)
    check(addresses, "dns_failed")
    for family, _, _, _, target in addresses:
        ip = ip_address(target[0])
        check(family in (socket.AF_INET, socket.AF_INET6) and ip.is_global and not ip.is_multicast
              and not (ip.version == 6 and (ip not in GLOBAL_V6 or ip.sixtofour or ip.teredo or ip.scope_id
                                            or target[3] != 0)),
              "nonpublic_address")
    return addresses


def check_status(status):
    check(not 300 <= status < 400, "redirect_denied")
    check(status == 200, "upstream_http_error")


class DirectHttps:
    """Origin TLS with a pinned DNS answer per job and no automatic redirects."""
    def __init__(self):
        self.tls = ssl.create_default_context(cafile=certifi.where())
        check(self.tls.verify_mode == ssl.CERT_REQUIRED and self.tls.check_hostname, "tls_configuration")
        self.addresses = None

    def __call__(self, request, path, headers):
        check(not any(thread.name == NETWORK_THREAD for thread in threads()), "network_busy")
        done, abandoned, lock = Event(), Event(), Lock()
        active, outcome = [], []
        deadline = monotonic() + 5

        def remaining():
            remaining_time = deadline - monotonic()
            check(not abandoned.is_set() and remaining_time > 0, "request_timeout")
            return remaining_time

        def dial():
            if self.addresses is None:
                self.addresses = public_addresses(socket.getaddrinfo(HOST, 443, type=socket.SOCK_STREAM))
            family, kind, protocol, _, target = self.addresses[0]
            with lock:
                time_left = remaining()
                wire = socket.socket(family, kind, protocol)
                active.append(wire)
            try:
                wire.settimeout(time_left)
                wire.connect(target)
                return wire
            except BaseException:
                wire.close()
                raise

        def fetch():
            connection = HTTPSConnection(HOST, timeout=5, context=self.tls)
            connection.auto_open = 0
            try:
                # Keep the TLS socket visible to cancellation before any blocking handshake.
                raw = dial()
                with lock:
                    remaining()
                    secured = self.tls.wrap_socket(raw, server_hostname=HOST, do_handshake_on_connect=False)
                    active.append(secured)
                    connection.sock = secured
                secured.settimeout(remaining())
                secured.do_handshake()
                connection.request(request.method, path, body=request.data, headers=headers)
                with connection.getresponse() as response:
                    check_status(response.status)
                    check(response.headers.get("Content-Encoding", "identity").lower() == "identity",
                          "response_encoding_denied")
                    contents = bytearray()
                    while True:
                        secured.settimeout(remaining())
                        chunk = response.read1(min(65536, RESPONSE_LIMIT + 1 - len(contents)))
                        if not chunk:
                            break
                        contents.extend(chunk)
                        check(len(contents) <= RESPONSE_LIMIT, "response_limit")
                    outcome.append((response.status, bytes(contents), dict(response.headers)))
            except Stop as error:
                outcome.append(error)
            except (OSError, ValueError):
                outcome.append(Stop("network_error"))
            except Exception:
                outcome.append(Stop("transport_error"))
            finally:
                connection.close()
                for wire in active:
                    wire.close()
                done.set()

        worker = Thread(target=fetch, name=NETWORK_THREAD, daemon=True)
        worker.start()
        try:
            while not done.wait(0.05):
                still_running()
                remaining()
            still_running()
            worker.join(timeout=remaining())
            remaining()
            if isinstance(outcome[0], Stop):
                raise outcome[0]
            return outcome[0]
        finally:
            with lock:
                abandoned.set()
                for wire in active:
                    try:
                        wire.shutdown(socket.SHUT_RDWR)
                    except OSError:
                        pass


class QuietLogger:
    def debug(self, *args, **kwargs):
        pass

    warning = error = debug


class MetadataDownloader(YoutubeDL):
    def __init__(self, video_id, transport):
        plugin_dirs.value = []
        super().__init__({**OPTIONS, "logger": QuietLogger()}, auto_init=False)
        self.video_id = video_id
        self.transport = transport
        self.requests = 0
        self.request_kinds = []

    def urlopen(self, request):
        still_running()
        request = Request(request) if isinstance(request, str) else request
        check(isinstance(request, Request), "request_type_denied")
        path, headers = validate_request(request, self.video_id)
        check(self.requests < REQUEST_LIMIT, "request_limit")
        self.requests += 1
        endpoint = path.split("?", 1)[0]
        kind = {"/watch": "watch", "/youtubei/v1/player": "player_api",
                "/youtubei/v1/next": "next_api", "/iframe_api": "iframe_api"}.get(endpoint, "player_source")
        self.request_kinds.append(f"{request.method} {kind}")
        status, contents, response_headers = self.transport(request, path, headers)
        check_status(status)
        return Response(BytesIO(contents), request.url, response_headers)

    def process_info(self, *args, **kwargs):
        raise Stop("download_denied")

    def dl(self, *args, **kwargs):
        raise Stop("download_denied")


class MetadataQuickJSJCP(QuickJSJCP):
    def __init__(self, *args, evaluate, **kwargs):
        super().__init__(*args, **kwargs)
        self.evaluate = evaluate

    @property
    def runtime_info(self):
        return JsRuntimeInfo("quickjs-ng", "downwind-isolated:ba8db47", "0.18.0", (0, 18, 0))

    def _run_js_runtime(self, stdin, /):
        still_running()
        return result_text(self.evaluate(stdin.encode("utf-8")))


def result_text(frame):
    status = frame[0] if frame else -1
    check(status == 0, {6: "evaluator_invalid_output", 7: "evaluator_timeout", 8: "cancelled",
                        12: "evaluator_init"}.get(status, "evaluator_failed"))
    try:
        output = frame[1:].decode("utf-8")
        check(isinstance(json.loads(output), dict), "evaluator_invalid_output")
        return output
    except (UnicodeError, ValueError):
        raise Stop("evaluator_invalid_output") from None


class MetadataDirector(JsChallengeRequestDirector):
    def bulk_solve(self, requests):
        check(len(self.providers) == 1 and isinstance(next(iter(self.providers.values())), MetadataQuickJSJCP),
              "evaluator_selection")
        results = super().bulk_solve(requests)
        check(len(results) == len(requests), "evaluator_challenge_failed")
        return results


class MetadataExtractor(YoutubeIE):
    def __init__(self, downloader, evaluate):
        super().__init__(downloader)
        self.evaluate = evaluate

    @classmethod
    def ie_key(cls):
        return YoutubeIE.ie_key()

    # The upstream YouTube initializer normally synthesizes PREF and consent cookies.
    def _initialize_pref(self):
        pass

    _initialize_consent = _initialize_pref

    def _extract_context(self, ytcfg=None, default_client="web"):
        return super()._extract_context(None, default_client)

    @staticmethod
    def _get_checkok_params():
        return {}

    def _real_initialize(self):
        super()._real_initialize()
        check(not self._downloader._js_runtimes and not self._downloader.params["remote_components"]
              and not plugin_dirs.value and not list(self._downloader.cookiejar), "session_policy")
        default_director = self._jsc_director
        provider = MetadataQuickJSJCP(self, default_director.logger, {}, evaluate=self.evaluate)
        check(provider.is_available() and all(script.source is ScriptSource.PYPACKAGE and script.version == "0.8.0"
                                              for script in (provider._lib_script, provider._core_script)),
              "evaluator_unavailable")
        director = MetadataDirector(default_director.logger)
        director.register_provider(provider)
        self._jsc_director = director
        self._downloader.add_close_hook(director.close)

    def _initial_extract(self, *args, **kwargs):
        result = super()._initial_extract(*args, **kwargs)
        check(any(response.get("playabilityStatus", {}).get("status") == "OK"
                  and not any(response.get("videoDetails", {}).get(key)
                              for key in ("isPrivate", "isLive", "isLiveContent", "isUpcoming"))
                  for response in result[4]), "public_video_required")
        return result


def positive_number(value, ceiling, *, integer=False):
    # Reject booleans and nonnumeric extractor values without coercion.
    if type(value) is int and 0 < value <= ceiling:
        return value
    if not integer and type(value) is float and isfinite(value) and 0 < value <= ceiling:
        return value
    return None


def label(value, pattern):
    return value if isinstance(value, str) and re.fullmatch(pattern, value, flags=re.ASCII) else None


def format_summary(formats):
    entries = []
    counts = dict.fromkeys(("video_only", "audio_only", "combined", "unknown"), 0)
    available = {key: set() for key in ("heights", "containers", "video_codecs", "audio_codecs")}
    summary_truncated = False
    for index, raw in enumerate(formats if isinstance(formats, list) else []):
        if index % 64 == 0:
            still_running()
        if not isinstance(raw, dict):
            continue
        video = label(raw.get("vcodec"), VIDEO_CODEC)
        audio = label(raw.get("acodec"), AUDIO_CODEC)
        if video == audio == "none":
            continue  # Image-only storyboard formats are outside this output.
        kind = "unknown"
        if video and audio:
            kind = "audio_only" if video == "none" else "video_only" if audio == "none" else "combined"
        counts[kind] += 1
        height = positive_number(raw.get("height"), 32768, integer=True)
        container = label(raw.get("ext"), r"(?:mp4|webm|m4a|mov|mkv|3gp|flv|ogg|opus|aac|mp3|ts)")
        for key, value in (("heights", height), ("containers", container),
                           ("video_codecs", video), ("audio_codecs", audio)):
            if value is not None and value != "none" and value not in available[key]:
                if len(available[key]) == FORMAT_VALUE_LIMIT:
                    summary_truncated = True
                else:
                    available[key].add(value)
        if len(entries) == FORMAT_ROW_LIMIT:
            continue
        exact = positive_number(raw.get("filesize"), 2**53 - 1, integer=True)
        estimate = positive_number(raw.get("filesize_approx"), 2**53 - 1, integer=True)
        entries.append({
            "format_id": label(raw.get("format_id"), r"[0-9]{1,6}(?:-(?:drc|sr|dashy|[0-9]{1,3})){0,4}"),
            "kind": kind,
            "width": positive_number(raw.get("width"), 32768, integer=True),
            "height": height,
            "fps": positive_number(raw.get("fps"), 1000),
            "container": container,
            "video_codec": None if video == "none" else video,
            "audio_codec": None if audio == "none" else audio,
            "bitrate_kbps": positive_number(raw.get("tbr"), 10_000_000),
            "size_bytes": exact or estimate,
            "size_kind": "exact" if exact is not None else "estimated" if estimate is not None else None,
        })
    total = sum(counts.values())
    return {
        "format_count": total,
        "format_counts": counts,
        "available": {key: sorted(values) for key, values in available.items()},
        "entries_truncated": len(entries) < total,
        "summary_truncated": summary_truncated,
        "formats": entries,
    }


def read_metadata(url, transport, evaluate):
    video_id = submitted_video(url)
    check(json.loads(result_text(evaluate(READY_SOURCE))) == {"ready": True}, "evaluator_unavailable")
    with MetadataDownloader(video_id, transport) as ydl:
        # Call the one exact extractor. Skip YoutubeDL's download and result-expansion pipeline.
        info = MetadataExtractor(ydl, evaluate).extract(url)
        still_running()
        check(info.get("id") == video_id and info.get("_type", "video") == "video"
              and isinstance(info.get("title"), str), "unexpected_metadata_result")
        check(not list(ydl.cookiejar), "credentials_denied")
        title = re.sub(r"(?i)(?:(?:[a-z][a-z0-9+.-]*:)?//|www\.|[\w.-]*googlevideo\.com/)\S+",
                       "[link omitted]", info["title"])
        return {
            "video_id": video_id,
            "title": " ".join(title.split())[:256],
            "duration": positive_number(info.get("duration"), 2**31 - 1),
            **format_summary(info.get("formats")),
        }, ydl.request_kinds


# Authored locally. The pinned EJS recognizer identifies the alr parameter setter.
FIXTURE_VIDEO = "DwFixture01"
FIXTURE_URL = f"https://{HOST}/watch?v={FIXTURE_VIDEO}"
FIXTURE_PLAYER = "/s/player/0123abcd/player_ias.vflset/en_US/base.js"
PLAYER = b"""
(function () {
    var fixtureConfig = {signatureTimestamp:12345};
    function Parameters() { this.values = {}; }
    Parameters.prototype.set = function (key, value) { this.values[key] = value; };
    Parameters.prototype.get = function (key) { return this.values[key]; };
    Parameters.prototype.finish = function () { this.values.n = this.values.n + "-fixture"; };
    function parse(url, key, value) {
        const params = new Parameters();
        params.set("alr", "yes");
        params.set(key, value);
        return params;
    }
}).call(null);
"""


def fixture_response(request, path, headers):
    player = {
        "playabilityStatus": {"status": "OK"},
        "videoDetails": {"videoId": FIXTURE_VIDEO, "title": "Local metadata fixture https://media.invalid/?token=fixture",
                         "lengthSeconds": "42", "isLiveContent": False},
        "streamingData": {"formats": [{
            "itag": 18, "url": "https://media.invalid/video?n=xyz",
            "mimeType": 'video/mp4; codecs="avc1.42001E, mp4a.40.2"', "bitrate": 90000,
            "width": 640, "height": 360, "fps": 30, "contentLength": "1234567",
        }]},
    }
    if path.startswith("/watch?"):
        page = ("<html><script>ytcfg.set(" + json.dumps({"PLAYER_JS_URL": FIXTURE_PLAYER})
                + "); var ytInitialData = {\"contents\":{\"fixture\":true}}; var ytInitialPlayerResponse = "
                + json.dumps(player) + ";</script></html>")
        return 200, page.encode(), {"Content-Type": "text/html; charset=utf-8"}
    if path == FIXTURE_PLAYER:
        return 200, PLAYER, {"Content-Type": "application/javascript"}
    if path == "/youtubei/v1/player?prettyPrint=false":
        return 200, json.dumps(player).encode(), {"Content-Type": "application/json"}
    raise Stop("unexpected_fixture_request")


def expect(code, invoke):
    try:
        invoke()
    except Stop as error:
        if str(error) in ("cancelled", "deadline") and str(error) != code:
            raise
        check(str(error) == code, f"fixture_expected_{code}_got_{error}")
    else:
        raise Stop(f"fixture_expected_{code}")


def verify_format_projection():
    mixed = [
        {"format_id": "137", "vcodec": "avc1.640028", "acodec": "none", "ext": "mp4",
         "height": 1080, "filesize": 4000, "filesize_approx": 5000},
        {"format_id": "251", "vcodec": "none", "acodec": "opus", "ext": "webm",
         "tbr": 128.5, "filesize_approx": 3000},
        {"format_id": "18", "vcodec": "avc1.42001E", "acodec": "mp4a.40.2",
         "url": "https://media.invalid/v?signature=fixture", "http_headers": {"Cookie": "secret"}},
        {"format_id": "https://media.invalid", "vcodec": "unknown", "acodec": "%",
         "ext": "https://media.invalid", "width": -1, "height": "720", "fps": True,
         "tbr": float("inf"), "filesize": 0, "filesize_approx": float("nan")},
        {"format_id": "sb0", "vcodec": "none", "acodec": "none", "ext": "mhtml"},
        "invalid",
    ]
    data = format_summary(mixed)
    check(data["format_count"] == 4 and all(n == 1 for n in data["format_counts"].values()), "fixture_format_count")
    video, audio, combined, malformed = data["formats"]
    check(video["kind"] == "video_only" and video["height"] == 1080 and video["audio_codec"] is None
          and (video["size_bytes"], video["size_kind"]) == (4000, "exact"), "fixture_video_format")
    check(audio["kind"] == "audio_only" and audio["video_codec"] is None and audio["bitrate_kbps"] == 128.5
          and (audio["size_bytes"], audio["size_kind"]) == (3000, "estimated"), "fixture_audio_format")
    check(combined["kind"] == "combined" and combined["size_kind"] is None, "fixture_combined_format")
    check(malformed["kind"] == "unknown" and all(x is None for k, x in malformed.items() if k != "kind")
          and format_summary(None)["format_count"] == 0, "fixture_malformed_format")
    check(all(secret not in json.dumps(data, allow_nan=False)
              for secret in ("media.invalid", "signature", "Cookie", "secret")), "fixture_redaction")
    many = format_summary([dict(mixed[0], height=n) for n in range(1, 101)])
    check(many["format_count"] == 100 and len(many["formats"]) == FORMAT_ROW_LIMIT
          and len(many["available"]["heights"]) == FORMAT_VALUE_LIMIT
          and many["entries_truncated"] and many["summary_truncated"]
          and len(json.dumps(many, allow_nan=False)) < 16_000, "fixture_format_bound")


def offline():
    report, requests, calls = [], [], []
    fixture_paths = {"/watch", "/youtubei/v1/player", FIXTURE_PLAYER}

    def fetch(request, path, headers):
        requests.append(path.split("?", 1)[0])
        return fixture_response(request, path, headers)

    def evaluate(source):
        calls.append(len(source))
        return evaluate_isolated(source)

    for _ in range(2):
        requests.clear()
        calls.clear()
        fields, request_kinds = read_metadata(FIXTURE_URL, fetch, evaluate)
        check((fields["video_id"], fields["title"], fields["duration"]) ==
              (FIXTURE_VIDEO, "Local metadata fixture [link omitted]", 42), "fixture_metadata")
        check(fields["format_count"] == 1 and fields["format_counts"]["combined"] == 1, "fixture_metadata_formats")
        item = fields["formats"][0]
        check((item["format_id"], item["width"], item["height"], item["fps"], item["container"],
               item["size_bytes"], item["size_kind"]) == ("18", 640, 360, 30, "mp4", 1234567, "exact"),
              "fixture_metadata_entry")
        check(sorted(request_kinds) == ["GET player_source", "GET watch", "POST player_api"]
              and set(requests) == fixture_paths and len(calls) == 2, "fixture_dispatch")
    report.append("Metadata extractor PASS | two synthetic watch, API and player runs, isolated challenge each time")
    verify_format_projection()
    report.append("Format projection PASS | classification, unavailable fields, size provenance, bounds and URL redaction")

    for frame, code in ((b"\x0c", "evaluator_init"), (b"\x07", "evaluator_timeout"),
                        (b"\x08", "cancelled"), (b"\x06", "evaluator_invalid_output"),
                        (b"\x00malformed", "evaluator_invalid_output"),
                        (b'\x00{"type":"result","responses":[{"type":"error","error":"fixture"}]}',
                         "evaluator_challenge_failed")):
        requests.clear()
        calls.clear()

        def fail(source):
            if source == READY_SOURCE:
                return b'\x00{"ready":true}'
            calls.append(len(source))
            return frame

        expect(code, lambda: read_metadata(FIXTURE_URL, fetch, fail))
        check(len(requests) == 3 and set(requests) == fixture_paths and len(calls) == 1, "fixture_fallback")
    requests.clear()
    expect("evaluator_init", lambda: read_metadata(FIXTURE_URL, fetch, lambda _: b"\x0c"))
    check(not requests, "fixture_init_opened_network")
    with MetadataDownloader(FIXTURE_VIDEO, fetch) as ydl:
        extractor = MetadataExtractor(ydl, evaluate)
        extractor.initialize()
        director = extractor._jsc_director
        request = JsChallengeRequest(JsChallengeType.N, NChallengeInput(f"https://{HOST}{FIXTURE_PLAYER}", ["xyz"]))
        director.providers.clear()
        expect("evaluator_selection", lambda: director.bulk_solve([request]))
        director.register_provider(QuickJSJCP(extractor, director.logger, {}))
        expect("evaluator_selection", lambda: director.bulk_solve([request]))
        expect("download_denied", lambda: ydl.process_info({}))
        expect("download_denied", lambda: ydl.dl())
        for url in ("http://www.youtube.com/watch?v=DwFixture01", "https://localhost/",
                    "https://192.168.0.1/", "https://www.youtube.com.evil.invalid/watch?v=DwFixture01",
                    "https://user@www.youtube.com/watch?v=DwFixture01", "https://www.youtube.com:443/",
                    "https://media.invalid/video?n=xyz"):
            expect("destination_denied", lambda: ydl.urlopen(Request(url)))
        expect("watch_query_denied", lambda: ydl.urlopen(Request(FIXTURE_URL + "&list=PLfixture")))
        expect("watch_query_denied", lambda: ydl.urlopen(Request(FIXTURE_URL + "&v=OtherValue0")))
        expect("endpoint_denied", lambda: ydl.urlopen(Request(f"https://{HOST}/s/player/0123abcd/../base.js")))
        expect("endpoint_denied", lambda: ydl.urlopen(Request(f"https://{HOST}/videoplayback")))
        expect("credentials_denied", lambda: ydl.urlopen(Request(FIXTURE_URL, headers={"Cookie": "fixture"})))
        check(ydl.requests == 0 and not list(ydl.cookiejar), "fixture_request_escaped")
    report.append("Metadata fail-closed PASS | provider absent, old CLI, init, deadline, cancellation and invalid results")

    def redirection(request, path, headers):
        return 302, b"", {"Location": "https://localhost/denied"}

    with MetadataDownloader(FIXTURE_VIDEO, redirection) as ydl:
        expect("redirect_denied", lambda: ydl.urlopen(FIXTURE_URL))
        check(ydl.requests == 1, "redirect_followed")
    with MetadataDownloader(FIXTURE_VIDEO, fetch) as ydl:
        for _ in range(REQUEST_LIMIT):
            ydl.urlopen(FIXTURE_URL).close()
        expect("request_limit", lambda: ydl.urlopen(FIXTURE_URL))
    for address in ("127.0.0.1", "10.0.0.2", "100.64.0.1", "169.254.0.1", "224.0.0.1",
                    "::1", "fc00::1", "fe80::1", "::ffff:127.0.0.1", "64:ff9b::a00:1"):
        family = socket.AF_INET6 if ":" in address else socket.AF_INET
        expect("nonpublic_address", lambda: public_addresses([(family, socket.SOCK_STREAM, 0, "", (address, 443))]))
    for endpoint in ("player", "next"):
        url = f"https://{HOST}/youtubei/v1/{endpoint}?prettyPrint=false"
        data = json.dumps({"videoId": FIXTURE_VIDEO}).encode()
        validate_request(Request(url, data=data), FIXTURE_VIDEO)
        expect("api_target_denied", lambda: validate_request(
            Request(url, data=b'{"videoId":"SomeOther01"}'), FIXTURE_VIDEO))
    private = [(socket.AF_INET, socket.SOCK_STREAM, 0, "", ("127.0.0.1", 443))]
    with patch.object(socket, "getaddrinfo", return_value=private), patch.object(socket, "socket") as dial:
        with MetadataDownloader(FIXTURE_VIDEO, DirectHttps()) as ydl:
            expect("nonpublic_address", lambda: ydl.urlopen(FIXTURE_URL))
        check(not dial.called, "private_dns_dialled")
    release_dns = Event()
    try:
        def stalled_dns(*args, **kwargs):
            release_dns.wait(10)
            return [(socket.AF_INET, socket.SOCK_STREAM, 0, "", ("8.8.8.8", 443))]

        with patch.object(socket, "getaddrinfo", side_effect=stalled_dns), patch.object(socket, "socket") as dial:
            with MetadataDownloader(FIXTURE_VIDEO, DirectHttps()) as ydl:
                expect("request_timeout", lambda: ydl.urlopen(FIXTURE_URL))
            release_dns.set()
            for thread in threads():
                if thread.name == NETWORK_THREAD:
                    thread.join(1)
            check(not dial.called and not any(thread.name == NETWORK_THREAD for thread in threads()),
                  "abandoned_dns_dialled")
    finally:
        release_dns.set()
        for thread in threads():
            if thread.name == NETWORK_THREAD:
                thread.join(1)
    report.append("Request policy PASS | endpoint, redirect, credentials, private DNS, stalled DNS and six-request cap")
    report.append("Metadata preflight PASS")
    return "\n".join(report)


def run():
    still_running()
    if probe_executable == "offline":
        return offline()
    check(probe_executable.startswith("url:"), "entry_point")
    url = probe_executable[4:]
    submitted_video(url)
    check(LIVE_ENABLED, "owner_approval_required")
    clock = monotonic()

    def poll(frame, event, arg):
        nonlocal clock
        if not frame.f_globals.get("__name__", "").startswith("yt_dlp"):
            return None
        now = monotonic()
        if now >= clock:
            still_running()
            clock = now + 0.05
        return poll

    previous = sys.gettrace()
    sys.settrace(poll)
    try:
        fields, request_kinds = read_metadata(url, DirectHttps(), evaluate_isolated)
    finally:
        sys.settrace(previous)
    return json.dumps({"status": "ok", **fields, "request_kinds": request_kinds}, ensure_ascii=True, allow_nan=False)


try:
    probe_report = run()
except Stop as error:
    code = str(error)
    if code == "cancelled":
        probe_report = "Metadata preflight CANCELLED"
    elif code == "owner_approval_required":
        probe_report = "Metadata preflight LOCKED | owner approval required"
    else:
        probe_report = f"Metadata preflight FAIL | {code}"
except Exception as error:
    # Avoid upstream exception text. It may include request URLs, response data or headers.
    probe_report = f"Metadata preflight FAIL | {type(error).__name__}"
    if probe_executable == "offline":
        probe_report += " | " + " > ".join(
            f"{frame.name}:{frame.lineno}" for frame in extract_tb(error.__traceback__)[-5:])
