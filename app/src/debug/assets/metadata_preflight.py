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
from yt_dlp.utils.networking import HTTPHeaderDict
from yt_dlp.version import __version__ as YTDLP_VERSION

from downwind_ejs import CompactQuickJSJCP


LIVE_ENABLED = False
DIAGNOSTICS = None
HOST = "www.youtube.com"
ORIGIN = f"https://{HOST}"
REFERENCE_URL = f"{ORIGIN}/watch?v=FaX-uawBMJw"
PLAYER_PATH = re.compile(
    r"/s/player/[0-9a-f]{8}/(?:player_ias\.vflset/en_US/base\.js|tv-player-ias\.vflset/tv-player-ias\.js)")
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


def request_class(request):
    try:
        endpoint = urlsplit(request.url).path
    except ValueError:
        endpoint = ""
    kind = {"/watch": "watch", "/youtubei/v1/player": "player_api",
            "/youtubei/v1/next": "next_api", "/iframe_api": "iframe_api"}.get(endpoint)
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
            check("?" not in request.url and (parts.path == "/iframe_api" or PLAYER_PATH.fullmatch(parts.path)),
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


def check_status(status):
    check(not 300 <= status < 400, "redirect_denied")
    check(status == 200, "upstream_http_error")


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
        deadline = monotonic() + 5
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


class FormatDiagnostics:
    # Line probes from the verified 2026.11.23 wheel. Count branch hits without changing extraction.
    STAGES = {
        "process_https_formats": {
            3508: "https_candidates", 3514: "live_adaptive_skipped", 3520: "otf_skipped",
            3525: "duplicate_skipped", 3562: "missing_url_or_cipher_skipped",
            3568: "format_processing_skipped", 3573: "signature_js_disabled",
            3578: "signature_unsolved", 3587: "n_js_disabled", 3592: "n_unsolved", 3614: "https_retained",
        },
        "process_format_stream": {3455: "missing_gvs_po_token"},
    }

    def __init__(self):
        check(YTDLP_VERSION == "2026.11.23", "diagnostic_version_mismatch")
        self.selection = None
        self.attempted_clients = []
        self.requests = []
        self.elapsed_ms = None
        self.network_worker_remaining = None
        self.watch = None
        self.player_api = []
        self.format_inputs = []
        self.stages = dict.fromkeys((stage for points in self.STAGES.values() for stage in points.values()), 0)
        self.messages = {}
        self.challenge_requests = 0
        self.evaluation_jobs = 0
        self.extractor_formats = None
        self.projected_formats = None

    @staticmethod
    def response(value):
        if not isinstance(value, dict):
            return None
        playability = value.get("playabilityStatus")
        status = playability.get("status") if isinstance(playability, dict) else None
        if status is not None and status not in ("OK", "LOGIN_REQUIRED", "UNPLAYABLE", "ERROR",
                                                  "LIVE_STREAM_OFFLINE", "AGE_CHECK_REQUIRED",
                                                  "CONTENT_CHECK_REQUIRED"):
            status = "other"
        streaming = value.get("streamingData")
        present = isinstance(streaming, dict)
        streaming = streaming if present else {}
        arrays = [streaming.get(key) for key in ("formats", "adaptiveFormats")]
        direct = signature = legacy_cipher = drm = 0
        for array in arrays:
            if not isinstance(array, list):
                continue
            for item in array:
                if isinstance(item, dict):
                    direct += bool(item.get("url"))
                    signature += bool(item.get("signatureCipher"))
                    legacy_cipher += bool(item.get("cipher"))
                    drm += bool(item.get("drmFamilies"))
        return {
            "playability": status, "streaming_data": present,
            "formats": len(arrays[0]) if isinstance(arrays[0], list) else 0,
            "adaptive_formats": len(arrays[1]) if isinstance(arrays[1], list) else 0,
            "direct_urls": direct, "signature_ciphers": signature, "legacy_ciphers": legacy_cipher,
            "drm_marked": drm, "server_abr": bool(streaming.get("serverAbrStreamingUrl")),
            "hls_manifest": bool(streaming.get("hlsManifestUrl")),
            "dash_manifest": bool(streaming.get("dashManifestUrl")),
        }

    def message(self, text, *, warning=False):
        if not isinstance(text, str):
            return
        message = text.lower()
        for fragment, category in (
            ("sabr", "sabr"), ("missing a url", "missing_media_url"), ("po token", "po_token"),
            ("drm", "drm"), ("n challenge", "n_challenge"), ("signature solving", "signature_challenge"),
            ("no video formats", "no_formats"),
        ):
            if fragment in message:
                self.messages[category] = self.messages.get(category, 0) + 1
                break
        else:
            if warning:
                self.messages["other_warning"] = self.messages.get("other_warning", 0) + 1

    def list_formats(self, invoke):
        previous = sys.gettrace()
        filename = YoutubeIE._extract_formats_and_subtitles.__code__.co_filename

        def observe(frame, event, arg):
            delegated = previous(frame, event, arg) if previous else None
            if frame.f_code.co_filename != filename:
                return delegated
            points = self.STAGES.get(frame.f_code.co_name)
            if points is None:
                return delegated
            if event == "line" and frame.f_lineno in points:
                self.stages[points[frame.f_lineno]] += 1
            return observe

        sys.settrace(observe)
        try:
            return invoke()
        finally:
            sys.settrace(previous)

    def snapshot(self):
        return {
            "selection": self.selection, "attempted_clients": self.attempted_clients,
            "requests": self.requests, "elapsed_ms": self.elapsed_ms,
            "network_worker_remaining": self.network_worker_remaining,
            "watch": self.watch, "player_api": self.player_api, "format_inputs": self.format_inputs,
            "stages": self.stages, "messages": self.messages, "challenge_requests": self.challenge_requests,
            "evaluation_jobs": self.evaluation_jobs, "extractor_formats": self.extractor_formats,
            "projected_formats": self.projected_formats,
        }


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
        status, contents, response_headers = self.transport(request, path, headers)
        check_status(status)
        return Response(BytesIO(contents), request.url, response_headers)

    def process_info(self, *args, **kwargs):
        raise Stop("download_denied")

    def dl(self, *args, **kwargs):
        raise Stop("download_denied")


class MetadataQuickJSJCP(CompactQuickJSJCP):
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
    def __init__(self, downloader, evaluate, diagnostics=None):
        self.diagnostics = diagnostics
        super().__init__(downloader)
        self.evaluate = evaluate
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
        provider = MetadataQuickJSJCP(self, default_director.logger, {}, evaluate=self.evaluate)
        check(provider.is_available() and all(script.source is ScriptSource.PYPACKAGE and script.version == "0.8.0"
                                              for script in (provider._lib_script, provider._core_script)),
              "evaluator_unavailable")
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

    def _check_playability(self, response, *, required):
        if self._downloader.standard_players and isinstance(response, dict):
            playability = response.get("playabilityStatus")
            status = playability.get("status") if isinstance(playability, dict) else None
            details = response.get("videoDetails")
            check((status == "OK" or (status is None and not required)) and not self._is_agegated(response)
                  and not (isinstance(details, dict) and details.get("isPrivate")), "player_access_denied")

    def _search_json(self, pattern, *args, **kwargs):
        value = super()._search_json(pattern, *args, **kwargs)
        if pattern == self._YT_INITIAL_PLAYER_RESPONSE_RE:
            if self.diagnostics is not None:
                self.diagnostics.watch = self.diagnostics.response(value)
            self._check_playability(value, required=False)
        return value

    def _extract_player_response(self, client, *args, **kwargs):
        if self._downloader.standard_players:
            # Refuse extra profiles appended by upstream in response to access errors.
            check(client in self.selected_players, "unselected_player_denied")
        if self.diagnostics is not None and client in self.selected_players:
            self.diagnostics.attempted_clients.append(client)
        result = super()._extract_player_response(client, *args, **kwargs)
        if self.diagnostics is not None:
            self.diagnostics.player_api.append(self.diagnostics.response(result))
        if self._downloader.standard_players:
            check(isinstance(result, dict), "player_response_missing")
            self._check_playability(result, required=True)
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


def reference_pair(formats):
    from downwind_transfer import TransferError
    from downwind_transfer_fixture import authorize_reference

    pair = []
    for itag, ext, video, audio in (("160", "mp4", r"avc1\.[0-9A-Fa-f]{6}", "none"),
                                   ("140", "m4a", "none", r"mp4a\.40\.2")):
        matches = [row for row in formats if row.get("format_id") == itag and not row.get("has_drm")
                   and not row.get("fragments") and row.get("protocol") in (None, "https")
                   and row.get("ext") == ext and label(row.get("vcodec"), video) and label(row.get("acodec"), audio)]
        check(len(matches) == 1, "reference_format_unavailable")
        row = matches[0]
        size = positive_number(row.get("filesize"), 32 * 1024 * 1024, integer=True)
        check(size is not None, "reference_format_size_denied")
        try:
            authorize_reference(row.get("url"), itag)
        except TransferError:
            raise Stop("reference_media_destination_denied") from None
        pair.append({"itag": itag, "bytes": size, "url": row["url"]})
    return pair


def read_metadata(url, transport, evaluate, diagnostics=None, *, standard_players=False, select_pair=False):
    video_id = submitted_video(url)
    check(json.loads(result_text(evaluate(READY_SOURCE))) == {"ready": True}, "evaluator_unavailable")

    def evaluate_player(source):
        if diagnostics is not None:
            diagnostics.evaluation_jobs += 1
        return evaluate(source)

    with MetadataDownloader(video_id, transport, standard_players=standard_players, diagnostics=diagnostics) as ydl:
        # Call the one exact extractor. Skip YoutubeDL's download and result-expansion pipeline.
        info = MetadataExtractor(ydl, evaluate_player, diagnostics).extract(url)
        still_running()
        check(info.get("id") == video_id and info.get("_type", "video") == "video"
              and isinstance(info.get("title"), str), "unexpected_metadata_result")
        check(not list(ydl.cookiejar), "credentials_denied")
        title = re.sub(r"(?i)(?:(?:[a-z][a-z0-9+.-]*:)?//|www\.|[\w.-]*googlevideo\.com/)\S+",
                       "[link omitted]", info["title"])
        projected = format_summary(info.get("formats"))
        if diagnostics is not None:
            diagnostics.projected_formats = projected["format_count"]
        return {
            "video_id": video_id,
            "title": " ".join(title.split())[:256],
            "duration": positive_number(info.get("duration"), 2**31 - 1),
            **projected,
            **({"private_pair": reference_pair(info.get("formats") or [])} if select_pair else {}),
        }, ydl.request_kinds


# Authored locally. The pinned EJS recognizer identifies the alr parameter setter.
FIXTURE_VIDEO = "DwFixture01"
FIXTURE_URL = f"https://{HOST}/watch?v={FIXTURE_VIDEO}"
FIXTURE_PLAYER = "/s/player/0123abcd/player_ias.vflset/en_US/base.js"
FIXTURE_TV_PLAYER = "/s/player/0123abcd/tv-player-ias.vflset/tv-player-ias.js"
FIXTURE_VISITOR = "test-visitor%3D"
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


def fixture_response(request, path, headers, *, sabr_only=False, visitor_data=None, listing=False):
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
    if listing:
        combined = player["streamingData"]["formats"][0]
        combined["contentLength"] = "24288"
        player["streamingData"]["adaptiveFormats"] = [
            dict(itag=136, url="https://media.invalid/video-only",
                 mimeType='video/mp4; codecs="avc1.42001E"', bitrate=120000, width=1280, height=720,
                 fps=30, contentLength="15063"),
            dict(itag=140, url="https://media.invalid/audio-only",
                 mimeType='audio/mp4; codecs="mp4a.40.2"', bitrate=72000,
                 audioSampleRate="48000", contentLength="9334"),
            dict(itag=251, url="https://media.invalid/opus",
                 mimeType='audio/webm; codecs="opus"', bitrate=72000,
                 audioSampleRate="48000", contentLength="4000"),
        ]
    if sabr_only:
        streaming = player["streamingData"]
        streaming["formats"][0].pop("url")
        streaming["serverAbrStreamingUrl"] = "https://media.invalid/sabr?signature=fixture"
        streaming["hlsManifestUrl"] = "https://media.invalid/hls?signature=fixture"
        streaming["dashManifestUrl"] = "https://media.invalid/dash?signature=fixture"
    if path.startswith("/watch?"):
        ytcfg = {"PLAYER_JS_URL": FIXTURE_PLAYER}
        if visitor_data is not None:
            ytcfg["VISITOR_DATA"] = visitor_data
        page = ("<html><script>ytcfg.set(" + json.dumps(ytcfg)
                + "); var ytInitialData = {\"contents\":{\"fixture\":true}}; var ytInitialPlayerResponse = "
                + json.dumps(player) + ";</script></html>")
        return 200, page.encode(), {"Content-Type": "text/html; charset=utf-8"}
    if path in (FIXTURE_PLAYER, FIXTURE_TV_PLAYER):
        return 200, PLAYER, {"Content-Type": "application/javascript"}
    if path == "/youtubei/v1/player?prettyPrint=false":
        return 200, json.dumps(player).encode(), {"Content-Type": "application/json"}
    raise Stop("unexpected_fixture_request")


def replay_listing(case):
    check(case in ("available", "unavailable", "malformed", "restricted", "disallowed"), "entry_point")

    def fetch(request, path, headers):
        if request.method == "POST":
            if case == "malformed":
                return 200, b'{"broken":', {"Content-Type": "application/json"}
            if case == "restricted":
                return 200, b'{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}', {
                    "Content-Type": "application/json"}
        return fixture_response(request, path, headers, listing=case == "available",
                                sabr_only=case == "unavailable", visitor_data=FIXTURE_VISITOR)

    url = FIXTURE_URL if case != "disallowed" else "https://media.invalid/watch?v=DwFixture01"
    fields, request_kinds = read_metadata(url, fetch, evaluate_isolated, standard_players=True)
    return json.dumps({"status": "ok", **fields, "request_kinds": request_kinds}, allow_nan=False)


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
        {"format_id": "22", "vcodec": "avc1.42001E", "acodec": "mp4a.40.2", "has_drm": True},
        "invalid",
    ]
    data = format_summary(mixed)
    check(data["format_count"] == 4 and all(n == 1 for n in data["format_counts"].values()), "fixture_format_count")
    video, audio, combined, malformed = data["formats"]
    check(video["kind"] == "video_only" and video["height"] == 1080 and video["audio_codec"] is None
          and (video["size_bytes"], video["size_kind"]) == (4000, "exact"), "fixture_video_format")
    check(audio["kind"] == "audio_only" and audio["video_codec"] is None and audio["bitrate_kbps"] == 128.5
          and (audio["size_bytes"], audio["size_kind"]) == (3000, "estimated"), "fixture_audio_format")
    check(combined["kind"] == "combined" and combined["protocol"] == "https"
          and combined["size_kind"] is None, "fixture_combined_format")
    check(format_summary([dict(mixed[2], protocol="m3u8_native")])["formats"][0]["protocol"] is None,
          "fixture_https_classification")
    check(malformed["kind"] == "unknown" and all(x is None for k, x in malformed.items() if k != "kind")
          and format_summary(None)["format_count"] == 0, "fixture_malformed_format")
    check(all(secret not in json.dumps(data, allow_nan=False)
              for secret in ("media.invalid", "signature", "Cookie", "secret")), "fixture_redaction")
    many = format_summary([dict(mixed[0], height=n) for n in range(1, 101)])
    check(many["format_count"] == 100 and len(many["formats"]) == FORMAT_ROW_LIMIT
          and len(many["available"]["heights"]) == FORMAT_VALUE_LIMIT
          and many["entries_truncated"] and many["summary_truncated"]
          and len(json.dumps(many, allow_nan=False)) < 16_000, "fixture_format_bound")


def verify_standard_players(evaluate):
    profiles = ("tv_samsung", "visionos")
    payload_clients = []
    player_sources = []

    def fetch(request, path, headers):
        headers = HTTPHeaderDict(headers)
        check(all(headers.get(name) for name in ("Accept", "Accept-Language", "Sec-Fetch-Mode", "User-Agent"))
              and headers["Accept-Encoding"] == "identity", "fixture_default_headers")
        if request.method == "POST":
            body = json.loads(request.data)
            client = body["context"]["client"]
            check(headers.get("user-agent") == client["userAgent"]
                  and headers.get("x-youtube-client-version") == client["clientVersion"]
                  and headers.get("Origin") == ORIGIN and headers.get("X-Goog-Visitor-Id") == FIXTURE_VISITOR
                  and not {"contentCheckOk", "racyCheckOk", "serviceIntegrityDimensions"}.intersection(body),
                  "fixture_client_headers")
            payload_clients.append((client["clientName"], headers.get("x-youtube-client-name")))
        else:
            check("Origin" not in headers and "X-Goog-Visitor-Id" not in headers, "fixture_session_scope")
        if path.startswith("/s/player/"):
            player_sources.append(path)
        return fixture_response(request, path, headers, visitor_data=FIXTURE_VISITOR)

    diagnostics = FormatDiagnostics()
    fields, request_kinds = read_metadata(FIXTURE_URL, fetch, evaluate, diagnostics, standard_players=True)
    check(diagnostics.selection == {"mode": "anonymous_defaults", "webpage_client": "web",
                                    "player_js_variant": "tv", "player_clients": list(profiles),
                                    "isolated_provider_available": True}
          and diagnostics.attempted_clients == list(profiles) and payload_clients == [("TVHTML5", "7"), ("VISIONOS", "101")],
          "fixture_default_players")
    check(request_kinds == ["GET watch", "GET player_source", "POST player_api", "POST player_api"]
          and player_sources == [FIXTURE_TV_PLAYER] and fields["formats"][0]["protocol"] == "https"
          and fields["format_count"] == diagnostics.projected_formats == 1
          and len(diagnostics.player_api) == 2 and diagnostics.challenge_requests == diagnostics.evaluation_jobs == 1
          and diagnostics.stages["https_retained"] == 1, "fixture_standard_projection")
    check(all(evidence.get("origin_forwarded") and evidence.get("anonymous_visitor_forwarded")
              for evidence in diagnostics.requests[-2:]) and FIXTURE_VISITOR not in json.dumps(diagnostics.snapshot()),
          "fixture_session_redaction")

    def deny_first_player(request, path, headers):
        if request.method == "POST":
            body = b'{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}'
            return 200, body, {"Content-Type": "application/json"}
        return fixture_response(request, path, headers)

    diagnostics = FormatDiagnostics()
    expect("player_access_denied", lambda: read_metadata(FIXTURE_URL, deny_first_player, evaluate, diagnostics,
                                                          standard_players=True))
    check(diagnostics.attempted_clients == [profiles[0]] and diagnostics.player_api[0]["playability"] == "LOGIN_REQUIRED",
          "fixture_player_denial_continued")

    diagnostics = FormatDiagnostics()
    with MetadataDownloader(FIXTURE_VIDEO, fetch, standard_players=True, diagnostics=diagnostics) as ydl:
        extractor = MetadataExtractor(ydl, evaluate, diagnostics)
        extractor.initialize()
        check(not extractor._configuration_arg("player_client") and not extractor._configuration_arg("player_js_variant")
              and extractor._configuration_arg("skip") == ["hls", "dash"], "fixture_standard_options")
        expect("unselected_player_denied", lambda: extractor._extract_player_response("web_embedded"))
        extractor._jsc_director.providers.clear()
        expect("evaluator_selection", lambda: extractor._get_requested_clients(FIXTURE_URL, {}, False))
        expect("download_denied", lambda: ydl.process_info({}))
        expect("download_denied", lambda: ydl.dl())
        expect("endpoint_denied", lambda: ydl.urlopen(f"https://{HOST}/s/player/0123abcd/unsupported/base.js"))
        check(ydl.requests == 0 and diagnostics.requests == [{"kind": "GET player_source", "denied": "endpoint_denied"}],
              "fixture_standard_policy")


def verify_network_semantics():
    # Compare the probe boundary with requests built by the pinned extractor itself.
    with YoutubeDL({}, auto_init=False) as stock:
        upstream = YoutubeIE(stock)
        upstream_headers = upstream.generate_api_headers(default_client="tv_samsung", visitor_data=FIXTURE_VISITOR)
        payload = {"videoId": FIXTURE_VIDEO, "context": upstream._extract_context({}, "tv_samsung")}
        expected = HTTPHeaderDict(stock.params["http_headers"], upstream_headers)
        for endpoint in ("player", "next"):
            url = f"{ORIGIN}/youtubei/v1/{endpoint}?prettyPrint=false"
            data = json.dumps(payload).encode()
            request = Request(url, data=data, headers=upstream_headers)
            path, headers = validate_request(request, FIXTURE_VIDEO, default_headers=stock.params["http_headers"])
            check(path == f"/youtubei/v1/{endpoint}?prettyPrint=false" and request.data == data
                  and all(headers.get(name) == value for name, value in expected.items())
                  and headers["Accept-Encoding"] == "identity", "fixture_upstream_headers")
    expect("origin_denied", lambda: validate_request(
        Request(url, data=data, headers={"Origin": "https://other.invalid"}), FIXTURE_VIDEO))
    for visitor in ("bad,token", "a" * 1025):
        expect("visitor_header_denied", lambda: validate_request(
            Request(url, data=data, headers={"X-Goog-Visitor-Id": visitor}), FIXTURE_VIDEO))
    for name in CREDENTIAL_HEADERS:
        expect("credentials_denied", lambda: validate_request(
            Request(url, data=data, headers={name: "synthetic-fake"}), FIXTURE_VIDEO))
    for url in (FIXTURE_URL, ORIGIN + FIXTURE_TV_PLAYER, ORIGIN + "/iframe_api"):
        _, headers = validate_request(Request(url, headers=upstream_headers), FIXTURE_VIDEO)
        check("Origin" not in headers and "X-Goog-Visitor-Id" not in headers, "fixture_get_session_headers")

    def response(request, path, headers):
        return 200, b"fixture", {"Content-Type": "text/plain", "Set-Cookie": "sample=fixture"}

    with MetadataDownloader(FIXTURE_VIDEO, response) as ydl, ydl.urlopen(FIXTURE_URL) as result:
        check(result.status == 200 and result.url == FIXTURE_URL and result.read() == b"fixture"
              and result.headers["Content-Type"] == "text/plain" and not list(ydl.cookiejar), "fixture_http_response")
    with MetadataDownloader(FIXTURE_VIDEO, lambda *args: (403, b"", {})) as ydl:
        expect("upstream_http_error", lambda: ydl.urlopen(FIXTURE_URL))

    context = ssl.create_default_context(cafile=certifi.where())
    with (patch.object(ssl, "create_default_context", return_value=context),
          patch.object(context, "set_alpn_protocols", wraps=context.set_alpn_protocols) as alpn):
        tls = DirectHttps().tls
    check(alpn.call_args.args == (["http/1.1"],) and tls.verify_mode == ssl.CERT_REQUIRED
          and tls.check_hostname and tls.cert_store_stats()["x509_ca"] > 0, "fixture_verified_tls")


def verify_player_paths():
    origin = f"https://{HOST}"
    tv_url = origin + FIXTURE_TV_PLAYER
    for path in (FIXTURE_PLAYER, FIXTURE_TV_PLAYER):
        request = Request(origin + path, headers={"X-Goog-Visitor-Id": "fixture", "Origin": origin})
        check(validate_request(request, FIXTURE_VIDEO) == (path, {"Accept-Encoding": "identity"}),
              "fixture_player_path")
    for request in (Request(tv_url + "?sample=1"), Request(tv_url + ".map"), Request(tv_url, method="HEAD"),
                    Request(tv_url, data=b"{}"), Request(tv_url.replace("0123abcd", "0123abcde")),
                    Request(tv_url.replace("tv-player-ias.vflset", "tv-player-es6.vflset")),
                    Request(tv_url.replace("tv-player-ias.js", "%74v-player-ias.js"))):
        expect("endpoint_denied", lambda: validate_request(request, FIXTURE_VIDEO))
    for url in (tv_url.replace(HOST, "m.youtube.com"), tv_url.replace(HOST, f"{HOST}:443"),
                tv_url.replace("https:", "http:")):
        expect("destination_denied", lambda: validate_request(Request(url), FIXTURE_VIDEO))
    expect("credentials_denied", lambda: validate_request(Request(tv_url, headers={"Cookie": "fixture"}), FIXTURE_VIDEO))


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
        diagnostics = FormatDiagnostics()
        fields, request_kinds = read_metadata(FIXTURE_URL, fetch, evaluate, diagnostics)
        check((fields["video_id"], fields["title"], fields["duration"]) ==
              (FIXTURE_VIDEO, "Local metadata fixture [link omitted]", 42), "fixture_metadata")
        check(fields["format_count"] == 1 and fields["format_counts"]["combined"] == 1, "fixture_metadata_formats")
        item = fields["formats"][0]
        check((item["format_id"], item["width"], item["height"], item["fps"], item["container"],
               item["size_bytes"], item["size_kind"]) == ("18", 640, 360, 30, "mp4", 1234567, "exact"),
              "fixture_metadata_entry")
        check(sorted(request_kinds) == ["GET player_source", "GET watch", "POST player_api"]
              and set(requests) == fixture_paths and len(calls) == 2, "fixture_dispatch")
        check(diagnostics.watch["formats"] == 1 and diagnostics.player_api[0]["direct_urls"] == 1
              and diagnostics.stages["https_candidates"] == 1 and diagnostics.stages["https_retained"] == 1
              and diagnostics.challenge_requests == diagnostics.evaluation_jobs == 1
              and diagnostics.extractor_formats == diagnostics.projected_formats == 1,
              f"fixture_format_diagnostics {json.dumps(diagnostics.snapshot())}")
    report.append("Metadata extractor PASS | two synthetic watch, API and player runs, isolated challenge each time")
    diagnostics = FormatDiagnostics()
    fields, _ = read_metadata(
        FIXTURE_URL, lambda request, path, headers: fixture_response(request, path, headers, sabr_only=True),
        evaluate, diagnostics)
    api = diagnostics.player_api[0]
    check(api["server_abr"] and api["hls_manifest"] and api["dash_manifest"] and api["direct_urls"] == 0
          and diagnostics.stages["missing_url_or_cipher_skipped"] == 1
          and diagnostics.stages["https_retained"] == diagnostics.challenge_requests == diagnostics.evaluation_jobs == 0
          and diagnostics.extractor_formats == diagnostics.projected_formats == fields["format_count"] == 0
          and diagnostics.messages.get("sabr") == 1
          and "media.invalid" not in json.dumps(diagnostics.snapshot()),
          f"fixture_sabr_diagnostics {json.dumps(diagnostics.snapshot())}")
    report.append("Format diagnostics PASS | raw responses, missing URL, SABR and manifest flags, stage counts and redaction")
    verify_format_projection()
    report.append("Format projection PASS | classification, unavailable fields, size provenance, bounds and URL redaction")
    verify_standard_players(evaluate)
    report.append("Standard players PASS | anonymous defaults, isolated challenge, denial stop, verified TLS and download lock")
    verify_player_paths()
    report.append("Player script policy PASS | pinned main and TV paths, exact HTTPS host, method and path, no session headers")
    verify_network_semantics()
    report.append("Networking compatibility PASS | upstream headers, scoped anonymous session, response and verified ALPN settings")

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
    resolving_dns = Event()
    try:
        def stalled_dns(*args, **kwargs):
            resolving_dns.set()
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
        release_dns.clear()
        resolving_dns.clear()
        with (patch.object(socket, "getaddrinfo", side_effect=stalled_dns), patch.object(socket, "socket") as dial,
              patch.dict(globals(), {"evaluate_isolated": lambda _: b"\x08" if resolving_dns.is_set() else b"\x00"})):
            with MetadataDownloader(FIXTURE_VIDEO, DirectHttps()) as ydl:
                expect("cancelled", lambda: ydl.urlopen(FIXTURE_URL))
            release_dns.set()
            for thread in threads():
                if thread.name == NETWORK_THREAD:
                    thread.join(1)
            check(not dial.called and not any(thread.name == NETWORK_THREAD for thread in threads()),
                  "cancelled_dns_dialled")
    finally:
        release_dns.set()
        for thread in threads():
            if thread.name == NETWORK_THREAD:
                thread.join(1)
    report.append("Request policy PASS | endpoint, redirect, credentials, private DNS, DNS timeout and cancellation, six-request cap")
    report.append("Metadata preflight PASS")
    return "\n".join(report)


def reference_transport(transport, diagnostics):
    from yt_dlp.extractor.youtube._base import INNERTUBE_CLIENTS

    clients = {INNERTUBE_CLIENTS[key]["INNERTUBE_CONTEXT"]["client"]["clientName"]
               for key in ("tv_samsung", "visionos")}
    used_clients = set()
    attempts = []

    def fetch(request, path, headers):
        kind = request_class(request)
        check(len(attempts) < 4, "reference_request_limit")
        if kind == "GET watch":
            check(not attempts, "reference_watch_denied")
            path = "/watch?v=" + submitted_video(REFERENCE_URL)
        elif kind == "POST player_api":
            body = json.loads(request.data)
            client = body.get("context", {}).get("client", {}).get("clientName")
            check(attempts and client in clients and client not in used_clients
                  and not any(key in body for key in ("contentCheckOk", "racyCheckOk")), "reference_client_denied")
            used_clients.add(client)
        elif kind == "GET player_source":
            player_path = re.fullmatch(r"/s/player/([0-9a-f]{8})/tv-player-ias\.vflset/tv-player-ias\.js", path)
            check(attempts and kind not in attempts and player_path, "reference_player_denied")
            diagnostics.requests[-1]["player_revision"] = player_path.group(1)
        else:
            raise Stop("reference_destination_denied")
        attempts.append(kind)
        return transport(request, path, headers)

    return fetch


def run():
    global DIAGNOSTICS
    still_running()
    if probe_executable == "offline":
        return offline()
    if probe_executable.startswith("listing:"):
        return replay_listing(probe_executable.removeprefix("listing:"))
    select_pair = probe_executable == "reference-download:" + REFERENCE_URL
    reference = select_pair or probe_executable == "reference-v8:" + REFERENCE_URL
    check(reference or probe_executable.startswith("url:"), "entry_point")
    url = REFERENCE_URL if reference else probe_executable[4:]
    submitted_video(url)
    check(reference or LIVE_ENABLED, "owner_approval_required")
    DIAGNOSTICS = FormatDiagnostics()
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
        direct = DirectHttps(DIAGNOSTICS)
        transport = reference_transport(direct, DIAGNOSTICS) if reference else direct
        fields, request_kinds = read_metadata(url, transport, evaluate_isolated, DIAGNOSTICS,
                                               standard_players=True, select_pair=select_pair)
    finally:
        sys.settrace(previous)
        DIAGNOSTICS.elapsed_ms = round((monotonic() - started) * 1000)
        DIAGNOSTICS.network_worker_remaining = any(thread.name == NETWORK_THREAD for thread in threads())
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

if DIAGNOSTICS is not None:
    probe_report += "\nFormat diagnostics " + json.dumps(DIAGNOSTICS.snapshot(), ensure_ascii=True)
