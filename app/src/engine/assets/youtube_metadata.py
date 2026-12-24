"""Bounded YouTube extraction, verified transport and format projection."""
from hashlib import sha256
from http.client import HTTPSConnection
from io import BytesIO
from ipaddress import ip_address, ip_network
import json
from math import isfinite
import re
import socket
import ssl
import sys
from threading import Event, Lock, Thread, enumerate as threads
from time import monotonic
from types import SimpleNamespace
from urllib.parse import parse_qsl, urlsplit

import certifi
from yt_dlp import YoutubeDL
from yt_dlp.extractor.youtube import YoutubeIE
from yt_dlp.extractor.youtube.jsc._builtin.ejs import ScriptSource
from yt_dlp.extractor.youtube.jsc._director import JsChallengeRequestDirector
from yt_dlp.extractor.youtube.jsc.provider import JsChallengeType
from yt_dlp.globals import plugin_dirs
from yt_dlp.networking.common import Request, Response
from yt_dlp.utils._jsruntime import JsRuntimeInfo
from yt_dlp.utils.networking import HTTPHeaderDict
from yt_dlp.version import __version__ as YTDLP_VERSION

from downwind_ejs import CompactQuickJSJCP


HOST = "www.youtube.com"
ORIGIN = f"https://{HOST}"
REFERENCE_URL = f"{ORIGIN}/watch?v=FaX-uawBMJw"
# Upstream adds player variants over time. Keep the origin, revision and file shape fixed.
PLAYER_PATH = re.compile(
    r"/s/player/[0-9a-f]{8}/[A-Za-z0-9_-]{1,80}\.vflset/(?:[a-z]{2,3}_[A-Z]{2}/)?[A-Za-z0-9_-]{1,80}\.js")
RESPONSE_LIMIT = 7 * 1024 * 1024
READY_SOURCE = b'console.log(JSON.stringify({ready:true}));'
REQUEST_LIMIT = 8
# Android retries a lost DNS query after about five seconds. Leave room for that retry and the
# response; the host's job deadline still bounds the listing as a whole.
REQUEST_SECONDS = 10
# Anonymous client configuration pages that an engine may read. Upstream chooses when.
CONFIG_PATHS = ("/tv",)
REFERENCE_PLAYER_LIMIT = 2
# Registers the engine's solver program with the host. Sent before any network request.
PROGRAM_HEADER = b"//downwind-program\n"
FORMAT_ROW_LIMIT = 40
FORMAT_VALUE_LIMIT = 32
VIDEO_CODEC = (r"(?:none|avc[13](?:\.[0-9A-Fa-f]{6})?|h26[456]|hevc"
               r"|(?:av01|vp0?[89]|hev1|hvc1|dvhe|dvh1)(?:\.[0-9A-Za-z]{1,6}){0,8})")
AUDIO_CODEC = r"(?:none|mp4a(?:\.[0-9A-Fa-f]{1,3}){0,3}|opus|vorbis|aac|ac-3|ec-3|ac3|eac3|flac|alac|mp3)"
NETWORK_THREAD = "downwind-metadata-network"
GLOBAL_V6 = ip_network("2000::/3")
HEADERS = {
    "accept", "accept-language", "content-type", "user-agent", "x-youtube-client-name",
    "x-youtube-client-version", "sec-fetch-mode",
}
CREDENTIAL_HEADERS = {
    "cookie", "authorization", "proxy-authorization", "x-goog-authuser", "x-goog-pageid",
    "x-origin", "x-youtube-bootstrap-logged-in",
}
OPTIONS = {
    "quiet": True, "noprogress": True, "skip_download": True, "simulate": True,
    "noplaylist": True, "ignore_no_formats_error": True, "check_formats": False,
    "cachedir": False, "remote_components": [], "js_runtimes": {}, "proxy": "",
    "retries": 0, "extractor_retries": 0, "fragment_retries": 0, "geo_bypass": False,
    "extractor_args": {"youtube": {"player_client": ["web"], "webpage_client": ["web"], "skip": ["hls", "dash"],
                                   "player_js_variant": ["main"]}},
}


# Words for the refusal evidence line. Nothing from a response is copied into it.
PLAYABILITY = ("LOGIN_REQUIRED", "ERROR", "UNPLAYABLE", "LIVE_STREAM_OFFLINE", "CONTENT_CHECK_REQUIRED",
               "AGE_CHECK_REQUIRED", "AGE_VERIFICATION_REQUIRED")
STAGES = {"watch": "watch", "player_api": "player", "next_api": "next", "iframe_api": "iframe",
          "client_config": "config", "player_source": "player_js"}
CLIENTS = ("tv", "tv_downgraded", "tv_embedded", "tv_samsung", "tv_simply", "visionos", "ios", "android", "android_vr",
           "web", "web_creator", "web_embedded", "web_music", "web_safari", "mweb")


class Stop(BaseException):
    """An enforced boundary failure must propagate through yt-dlp's optional fetches."""
    # Set only when YouTube turned the request away: where, and what kind, from the fixed words above.
    stage = detail = None


def check(condition, code):
    if not condition:
        raise Stop(code)


def refusal(code, detail, stage=None):
    error = Stop(code)
    error.stage, error.detail = stage, detail
    return error


def failure_report(error):
    """The host's status line, then where and how YouTube refused."""
    evidence = f"\nRefusal evidence {error.stage or 'other'}.{error.detail}" if error.detail else ""
    return f"Metadata preflight FAIL | {error}{evidence}"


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


def request_class(request):
    try:
        endpoint = urlsplit(request.url).path
    except ValueError:
        endpoint = ""
    kind = {"/watch": "watch", "/youtubei/v1/player": "player_api",
            "/youtubei/v1/next": "next_api", "/iframe_api": "iframe_api",
            **dict.fromkeys(CONFIG_PATHS, "client_config")}.get(endpoint)
    if kind is None:
        kind = "player_source" if endpoint.startswith("/s/player/") else "other"
    method = request.method if request.method in ("GET", "POST", "HEAD") else "OTHER"
    return f"{method} {kind}"


def validate_request(request, video_id, *, default_headers=()):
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
            check("?" not in request.url and (parts.path == "/iframe_api" or parts.path in CONFIG_PATHS
                                              or PLAYER_PATH.fullmatch(parts.path)), "endpoint_denied")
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
    upstream_headers = HTTPHeaderDict(default_headers, request.headers)
    check(not any(name in upstream_headers for name in CREDENTIAL_HEADERS), "credentials_denied")
    # This is the complete set of headers forwarded to the socket.
    headers = {name: value for name, value in upstream_headers.items() if name.lower() in HEADERS}
    if method == "POST":  # The only accepted POSTs are same-video Innertube metadata requests.
        if origin := request.headers.get("Origin"):
            check(origin == ORIGIN, "origin_denied")
            headers["Origin"] = origin
        if visitor := request.headers.get("X-Goog-Visitor-Id"):
            check(re.fullmatch(r"[A-Za-z0-9_.~+/%=-]{1,1024}", visitor), "visitor_header_denied")
            headers["X-Goog-Visitor-Id"] = visitor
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


def redirect_kind(location):
    """Which sort of page a refused redirect pointed at. The address itself goes no further."""
    if not isinstance(location, str) or not location:
        return "redirect_unnamed"
    try:
        parts = urlsplit(location)
    except ValueError:
        return "redirect_other"
    host = parts.netloc or HOST
    # Google's "unusual traffic" page.
    if host in ("www.google.com", "google.com") and parts.path.startswith("/sorry/"):
        return "redirect_sorry"
    if host in ("consent.youtube.com", "consent.google.com"):
        return "redirect_consent"
    return "redirect_youtube" if host in (HOST, "youtube.com", "m.youtube.com") else "redirect_other"


def check_status(status, headers=None):
    if status == 200:
        return
    if 300 <= status < 400:
        kind = redirect_kind(HTTPHeaderDict(headers or {}).get("Location"))
        raise refusal("traffic_check_redirect" if kind == "redirect_sorry" else "redirect_denied", kind)
    if status == 429:
        raise refusal("upstream_rate_limited", "http_429")
    raise refusal("upstream_http_error", "http_403" if status == 403 else "http_4xx" if 400 <= status < 500
                  else "http_5xx" if 500 <= status < 600 else "http_other")


class DirectHttps:
    """Origin TLS with a pinned DNS answer per job and no automatic redirects."""
    def __init__(self, diagnostics=None):
        self.tls = ssl.create_default_context(cafile=certifi.where())
        check(self.tls.verify_mode == ssl.CERT_REQUIRED and self.tls.check_hostname, "tls_configuration")
        self.tls.set_alpn_protocols(["http/1.1"])
        self.addresses = None
        self.diagnostics = diagnostics

    def __call__(self, request, path, headers):
        check(not any(thread.name == NETWORK_THREAD for thread in threads()), "network_busy")
        done, abandoned, lock = Event(), Event(), Lock()
        active, outcome = [], []
        deadline = monotonic() + REQUEST_SECONDS
        evidence = self.diagnostics.requests[-1] if self.diagnostics is not None else None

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
                if evidence is not None:
                    evidence["verified_tls"] = secured.version()
                    evidence["alpn"] = secured.selected_alpn_protocol()
                connection.request(request.method, path, body=request.data, headers=headers)
                with connection.getresponse() as response:
                    if evidence is not None:
                        evidence["http_status"] = response.status
                    check_status(response.status, dict(response.headers))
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
    def __init__(self, video_id, transport, *, standard_players=False, diagnostics=None):
        plugin_dirs.value = []
        options = {**OPTIONS, "logger": QuietLogger()}
        if standard_players:
            youtube = dict(OPTIONS["extractor_args"]["youtube"])
            youtube.pop("player_client")
            youtube.pop("player_js_variant")
            options["extractor_args"] = {"youtube": youtube}
        super().__init__(options, auto_init=False)
        self.video_id = video_id
        self.transport = transport
        self.standard_players = standard_players
        self.diagnostics = diagnostics
        self.requests = 0
        self.request_kinds = []

    def urlopen(self, request):
        still_running()
        request = Request(request) if isinstance(request, str) else request
        check(isinstance(request, Request), "request_type_denied")
        kind = request_class(request)
        try:
            path, headers = validate_request(request, self.video_id, default_headers=self.params["http_headers"])
            check(self.requests < REQUEST_LIMIT, "request_limit")
        except Stop as error:
            if self.diagnostics is not None:
                self.diagnostics.requests.append({"kind": kind, "denied": str(error)})
            raise
        if self.diagnostics is not None:
            evidence = {"kind": kind, "allowed": True}
            if request.method == "POST":
                evidence.update(origin_forwarded="Origin" in headers,
                                anonymous_visitor_forwarded="X-Goog-Visitor-Id" in headers)
            self.diagnostics.requests.append(evidence)
        self.requests += 1
        self.request_kinds.append(kind)
        try:
            status, contents, response_headers = self.transport(request, path, headers)
            check_status(status, response_headers)
        except Stop as error:
            if error.detail is not None:
                error.stage = STAGES.get(kind.split()[-1], "other")
            raise
        return Response(BytesIO(contents), request.url, response_headers)

    def process_info(self, *args, **kwargs):
        raise Stop("download_denied")

    def dl(self, *args, **kwargs):
        raise Stop("download_denied")


class MetadataQuickJSJCP(CompactQuickJSJCP):
    def __init__(self, *args, evaluate, served_players=None, **kwargs):
        super().__init__(*args, **kwargs)
        self.evaluate = evaluate
        self.served_players = served_players

    def _construct_stdin(self, player, preprocessed, requests, /):
        if self.served_players is not None:
            # Only a player that this job received from YouTube may reach the evaluator.
            check(not preprocessed and sha256(player.encode("utf-8")).hexdigest() in self.served_players,
                  "player_provenance_denied")
        return super()._construct_stdin(player, preprocessed, requests)

    def program_prefix(self):
        """Everything the engine emits ahead of the data argument."""
        request = SimpleNamespace(type=JsChallengeType.N, input=SimpleNamespace(challenges=["a"]))
        source = CompactQuickJSJCP._construct_stdin(self, "", False, [request])
        end = source.rfind('{"type": "player"')
        check(end > 0, "evaluator_unavailable")
        return source[:end].encode("utf-8")

    @property
    def runtime_info(self):
        return JsRuntimeInfo("quickjs-ng", "downwind-isolated:ba8db47", "0.18.0", (0, 18, 0))

    def _run_js_runtime(self, stdin, /):
        still_running()
        return result_text(self.evaluate(stdin.encode("utf-8")))


def result_text(frame):
    status = frame[0] if frame else -1
    check(status == 0, {5: "evaluator_input_denied", 6: "evaluator_invalid_output", 7: "evaluator_timeout", 8: "cancelled",
                        12: "evaluator_init"}.get(status, "evaluator_failed"))
    try:
        output = frame[1:].decode("utf-8")
        check(isinstance(json.loads(output), dict), "evaluator_invalid_output")
        return output
    except (UnicodeError, ValueError):
        raise Stop("evaluator_invalid_output") from None


class MetadataDirector(JsChallengeRequestDirector):
    diagnostics = None

    def require_isolated_provider(self):
        provider = next(iter(self.providers.values()), None)
        check(len(self.providers) == 1 and isinstance(provider, MetadataQuickJSJCP)
              and provider.is_available(), "evaluator_selection")

    def bulk_solve(self, requests):
        if self.diagnostics is not None:
            self.diagnostics.challenge_requests += len(requests)
        self.require_isolated_provider()
        results = super().bulk_solve(requests)
        check(len(results) == len(requests), "evaluator_challenge_failed")
        return results


class MetadataExtractor(YoutubeIE):
    def __init__(self, downloader, evaluate, diagnostics=None, *, register=None, served_players=None):
        self.diagnostics = diagnostics
        super().__init__(downloader)
        self.evaluate = evaluate
        self.register = register
        self.served_players = served_players
        self.selected_players = ()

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
        provider = MetadataQuickJSJCP(self, default_director.logger, {}, evaluate=self.evaluate,
                                      served_players=self.served_players)
        # The provider checks each script against the version and hash that its yt-dlp release declares.
        check(provider.is_available() and all(script.source is ScriptSource.PYPACKAGE
                                              for script in (provider._lib_script, provider._core_script)),
              "evaluator_unavailable")
        if self.register is not None:
            self.register(provider.program_prefix())
        director = MetadataDirector(default_director.logger)
        director.diagnostics = self.diagnostics
        director.register_provider(provider)
        self._jsc_director = director
        self._downloader.add_close_hook(director.close)

    def _get_requested_clients(self, url, smuggled_data, is_premium_subscriber):
        if self._downloader.standard_players:
            check(not self.is_authenticated and not is_premium_subscriber, "session_policy")
            self._jsc_director.require_isolated_provider()
        clients = super()._get_requested_clients(url, smuggled_data, is_premium_subscriber)
        self.selected_players = tuple(clients)
        if self.diagnostics is not None:
            self.diagnostics.selection = {
                "mode": "anonymous_defaults" if self._downloader.standard_players else "web_override",
                "webpage_client": self._configuration_arg("webpage_client", [self._DEFAULT_WEBPAGE_CLIENT])[0],
                "player_js_variant": self._configuration_arg("player_js_variant", [self._DEFAULT_PLAYER_JS_VARIANT])[0],
                "player_clients": clients, "isolated_provider_available": True,
            }
        return clients

    def _check_playability(self, response, *, required, stage="player"):
        if not (self._downloader.standard_players and isinstance(response, dict)):
            return
        playability = response.get("playabilityStatus")
        status = playability.get("status") if isinstance(playability, dict) else None
        details = response.get("videoDetails")
        age = self._is_agegated(response)
        private = isinstance(details, dict) and bool(details.get("isPrivate"))
        if (status == "OK" or (status is None and not required)) and not age and not private:
            return
        # A sign-in demand that marks neither age nor privacy is how YouTube turns a request away.
        refused = status == "LOGIN_REQUIRED" and not age and not private
        detail = ("age" if age else "private" if private else status.lower() if status in PLAYABILITY
                  else "no_status" if status is None else "other_status")
        raise refusal("player_request_refused" if refused else "player_access_denied", detail, stage)

    def _search_json(self, pattern, *args, **kwargs):
        value = super()._search_json(pattern, *args, **kwargs)
        if pattern == self._YT_INITIAL_PLAYER_RESPONSE_RE:
            if self.diagnostics is not None:
                self.diagnostics.watch = self.diagnostics.response(value)
            self._check_playability(value, required=False, stage="watch")
        return value

    def _extract_player_response(self, client, *args, **kwargs):
        if self._downloader.standard_players:
            # Refuse extra profiles appended by upstream in response to access errors.
            check(client in self.selected_players, "unselected_player_denied")
        if self.diagnostics is not None and client in self.selected_players:
            self.diagnostics.attempted_clients.append(client)
        try:
            result = super()._extract_player_response(client, *args, **kwargs)
            if self.diagnostics is not None:
                self.diagnostics.player_api.append(self.diagnostics.response(result))
            if self._downloader.standard_players:
                check(isinstance(result, dict), "player_response_missing")
                self._check_playability(result, required=True)
        except Stop as error:
            if error.stage == "player":  # Name the client; a player script's failure keeps its own stage.
                error.stage = client if client in CLIENTS else "client"
            raise
        return result

    def _list_formats(self, video_id, microformats, video_details, player_responses, player_url, duration=None):
        invoke = super()._list_formats
        args = (video_id, microformats, video_details, player_responses, player_url, duration)
        if self.diagnostics is None:
            return invoke(*args)
        self.diagnostics.format_inputs = [self.diagnostics.response(value) for value in player_responses]
        result = self.diagnostics.list_formats(lambda: invoke(*args))
        self.diagnostics.extractor_formats = len(result[2])
        return result

    def write_debug(self, message, *args, **kwargs):
        if self.diagnostics is not None:
            self.diagnostics.message(message)
        return super().write_debug(message, *args, **kwargs)

    def report_warning(self, message, *args, **kwargs):
        if self.diagnostics is not None:
            self.diagnostics.message(message, warning=True)
        return super().report_warning(message, *args, **kwargs)

    def _initial_extract(self, *args, **kwargs):
        result = super()._initial_extract(*args, **kwargs)

        def marked(response, *keys):
            return any(response.get("videoDetails", {}).get(key) for key in keys)

        live = ("isLive", "isLiveContent", "isUpcoming")
        if not any(response.get("playabilityStatus", {}).get("status") == "OK"
                   and not marked(response, "isPrivate", *live) for response in result[4]):
            detail = "live" if any(marked(response, *live) for response in result[4]) else "not_public"
            raise refusal("public_video_required", detail, "listing")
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
        if not isinstance(raw, dict) or raw.get("has_drm"):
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
        url = raw.get("url")
        entries.append({
            "format_id": label(raw.get("format_id"), r"[0-9]{1,6}(?:-(?:drc|sr|dashy|[0-9]{1,3})){0,4}"),
            "kind": kind,
            "protocol": "https" if raw.get("protocol") in (None, "https")
            and isinstance(url, str) and url.startswith("https://") else None,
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


def audio_track(formats):
    """The audio-only rows of one language, the number of languages listed and the mark that chose it.

    YouTube lists the original and each dub under the same itags. With several languages, take the one that
    yt-dlp ranks original (10), else default (5). With neither, take none rather than guess.
    """
    def rank(row):
        value = row.get("language_preference")
        return value if type(value) is int else -1

    rows = [row for row in formats if isinstance(row, dict) and row.get("vcodec") == "none"]
    languages = {row.get("language") for row in rows} - {None}
    top = max(rows, key=rank, default=None)
    marked = {10: "original", 5: "default"}.get(rank(top) if top else -1, "none")
    if len(languages) > 1:
        rows = [] if marked == "none" else [row for row in rows if row.get("language") == top.get("language")]
    return rows, len(languages), marked


def reference_pair(formats, *, qualified_only=False):
    from downwind_transfer import TransferError
    from downwind_media import RANGE_AUDIO_CODECS, RANGE_VIDEO, authorize_reference
    from downwind_https import RANGE_STREAM_LIMIT

    pair = []
    # SDR 8-bit profiles only. HDR and 10-bit variants are never offered.
    video_codecs = {"h264": r"avc1\.[0-9A-Fa-f]{6}", "vp9": r"vp9|vp09\.00(?:\.[0-9]{2}){1,7}",
                    "av1": r"av01\.0\.[0-9]{2}[MH]\.08(?:\.[0-9]{1,3}){0,6}"}
    size_limit = RANGE_STREAM_LIMIT if qualified_only else 32 * 1024 * 1024
    profiles = [(itag, "webm" if codec == "vp9" else "mp4", video_codecs[codec], "none", codec, height)
                for itag, (codec, height) in RANGE_VIDEO.items()]
    profiles += [(itag, "webm" if codec == "opus" else "m4a", "none", re.escape(codec), codec, None)
                 for itag, codec in RANGE_AUDIO_CODECS.items()]
    if not qualified_only:
        profiles = [entry for entry in profiles if entry[0] in ("160", "140")]
    spoken = audio_track(formats)[0] if qualified_only else formats
    for itag, ext, video, audio, codec, height in profiles:
        matches = [row for row in (formats if height else spoken)
                   if row.get("format_id") == itag and not row.get("has_drm")
                   and not row.get("fragments") and row.get("protocol") in (None, "https")
                   and row.get("ext") == ext and label(row.get("vcodec"), video) and label(row.get("acodec"), audio)]
        # Two sources for one picture are ambiguous. The two clients can each list the chosen audio track.
        if qualified_only and height and len(matches) != 1:
            continue
        check(qualified_only or len(matches) == 1, "reference_format_unavailable")
        for row in matches:
            size = positive_number(row.get("filesize"), size_limit, integer=True)
            if qualified_only and size is None:
                continue
            check(size is not None, "reference_format_size_denied")
            try:
                authorize_reference(row.get("url"), itag)
            except TransferError:
                if qualified_only:
                    continue
                raise Stop("reference_media_destination_denied") from None
            entry = {"itag": itag, "bytes": size, "url": row["url"]}
            if qualified_only:
                # The itag fixes the quality tier. Widescreen and vertical pictures have other pixel sizes,
                # which only the device's decoder check uses.
                entry.update(height=height, video_codec=codec if height else None,
                             audio_codec=None if height else codec,
                             fps=positive_number(row.get("fps"), 1000),
                             picture_width=positive_number(row.get("width"), 32768, integer=True),
                             picture_height=positive_number(row.get("height"), 32768, integer=True))
            pair.append(entry)
            break
    return pair


def read_metadata(url, transport, evaluate, diagnostics=None, *,
                  standard_players=False, select_pair=False, qualified_only=False,
                  register=None, served_players=None):
    video_id = submitted_video(url)
    check(json.loads(result_text(evaluate(READY_SOURCE))) == {"ready": True}, "evaluator_unavailable")

    def evaluate_player(source):
        if diagnostics is not None:
            diagnostics.evaluation_jobs += 1
        return evaluate(source)

    with MetadataDownloader(video_id, transport, standard_players=standard_players, diagnostics=diagnostics) as ydl:
        # Call the one exact extractor. Skip YoutubeDL's download and result-expansion pipeline.
        extractor = MetadataExtractor(ydl, evaluate_player, diagnostics,
                                      register=register, served_players=served_players)
        info = extractor.extract(url)
        still_running()
        check(info.get("id") == video_id and info.get("_type", "video") == "video"
              and isinstance(info.get("title"), str), "unexpected_metadata_result")
        check(not list(ydl.cookiejar), "credentials_denied")
        title = re.sub(r"(?i)(?:(?:[a-z][a-z0-9+.-]*:)?//|www\.|[\w.-]*googlevideo\.com/)\S+",
                       "[link omitted]", info["title"])
        projected = format_summary(info.get("formats"))
        if diagnostics is not None:
            diagnostics.projected_formats = projected["format_count"]
        # The uploader's display name, read from the same extracted record. It is text for people only.
        channel = info.get("channel") or info.get("uploader")
        channel = re.sub(r"(?i)(?:(?:[a-z][a-z0-9+.-]*:)?//|www\.)\S+", "", channel) if isinstance(channel, str) else ""
        return {
            "video_id": video_id,
            "title": " ".join(title.split())[:256],
            "channel": " ".join(channel.split())[:100],
            "duration": positive_number(info.get("duration"), 2**31 - 1),
            **projected,
            **(selected_sources(info.get("formats") or [], qualified_only) if select_pair else {}),
        }, ydl.request_kinds


def selected_sources(formats, qualified_only):
    _, languages, marked = audio_track(formats)
    return {"private_pair": reference_pair(formats, qualified_only=qualified_only),
            # For the log only: a count and one of three words, never a language or a title.
            "audio_tracks": languages, "audio_track_marked": marked}


def reference_transport(transport, diagnostics, observation=None, served_players=None, url=REFERENCE_URL):
    """One video per job. The engine chooses the anonymous clients and the player variant."""
    used_clients, used_players, used_configs = set(), set(), set()
    attempts = []

    def fetch(request, path, headers):
        kind = request_class(request)
        check(len(attempts) < REQUEST_LIMIT, "reference_request_limit")
        if kind == "GET watch":
            check(not attempts, "reference_watch_denied")
            path = "/watch?v=" + submitted_video(url)
        elif kind == "POST player_api":
            body = json.loads(request.data)
            client = body.get("context", {}).get("client", {}).get("clientName")
            check(attempts and isinstance(client, str) and re.fullmatch(r"[A-Z0-9_]{1,64}", client)
                  and client not in used_clients
                  and not any(key in body for key in ("contentCheckOk", "racyCheckOk")), "reference_client_denied")
            used_clients.add(client)
        elif kind == "GET client_config":
            check(attempts and path in CONFIG_PATHS and path not in used_configs, "reference_destination_denied")
            used_configs.add(path)
        elif kind == "GET player_source":
            supported = PLAYER_PATH.fullmatch(path)
            if observation is not None:
                observation["player_path"] = path.split("/")[4] if supported else "unsupported"
            check(attempts and supported and path not in used_players
                  and len(used_players) < REFERENCE_PLAYER_LIMIT, "reference_player_denied")
            used_players.add(path)
            if observation is not None:
                observation["player_revision"] = path.split("/")[3]
            if diagnostics is not None:
                diagnostics.requests[-1]["player_revision"] = path.split("/")[3]
        else:
            raise Stop("reference_destination_denied")
        attempts.append(kind)
        response = transport(request, path, headers)
        if kind == "GET player_source":
            digest = sha256(response[1]).hexdigest()
            if served_players is not None:
                served_players.add(digest)
            if observation is not None:
                observation["player_bytes"] = len(response[1])
                observation["player_sha256"] = digest
        return response

    return fetch


def read_live_metadata(url, *, reference, select_pair=False, qualified_only=False, diagnostics=None, observation=None):
    started = clock = monotonic()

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
        direct = DirectHttps(diagnostics)
        served_players = set() if reference else None
        transport = reference_transport(direct, diagnostics, observation, served_players, url) if reference else direct

        def register(prefix):
            result_text(evaluate_isolated(PROGRAM_HEADER + prefix))

        fields, request_kinds = read_metadata(url, transport, evaluate_isolated, diagnostics,
                                               standard_players=True, select_pair=select_pair,
                                               qualified_only=qualified_only, register=register,
                                               served_players=served_players)
    finally:
        sys.settrace(previous)
        if diagnostics is not None:
            diagnostics.elapsed_ms = round((monotonic() - started) * 1000)
            diagnostics.network_worker_remaining = any(thread.name == NETWORK_THREAD for thread in threads())
    return json.dumps({"status": "ok", **fields, "request_kinds": request_kinds}, ensure_ascii=True, allow_nan=False)
