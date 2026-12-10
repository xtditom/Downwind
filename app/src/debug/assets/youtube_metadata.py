"""Pinned YouTube extraction, verified transport and format projection."""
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


def reference_pair(formats, *, qualified_only=False):
    from downwind_transfer import TransferError
    from downwind_transfer_fixture import RANGE_AUDIO_CODECS, RANGE_VIDEO_HEIGHTS, authorize_reference
    from downwind_https import RANGE_STREAM_LIMIT

    pair = []
    avc = r"avc1\.[0-9A-Fa-f]{6}"
    size_limit = RANGE_STREAM_LIMIT if qualified_only else 32 * 1024 * 1024
    profiles = [(itag, "mp4", avc, "none", height) for itag, height in RANGE_VIDEO_HEIGHTS.items()]
    profiles += [(itag, "m4a", "none", re.escape(codec), None) for itag, codec in RANGE_AUDIO_CODECS.items()]
    if not qualified_only:
        profiles = [entry for entry in profiles if entry[0] in ("160", "140")]
    for itag, ext, video, audio, height in profiles:
        matches = [row for row in formats if row.get("format_id") == itag and not row.get("has_drm")
                   and not row.get("fragments") and row.get("protocol") in (None, "https")
                   and (not qualified_only or height is None or row.get("height") == height)
                   and row.get("ext") == ext and label(row.get("vcodec"), video) and label(row.get("acodec"), audio)]
        if qualified_only and len(matches) != 1:
            continue
        check(len(matches) == 1, "reference_format_unavailable")
        row = matches[0]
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
            entry.update(height=height, audio_codec=RANGE_AUDIO_CODECS.get(itag))
        pair.append(entry)
    return pair


def read_metadata(url, transport, evaluate, diagnostics=None, *,
                  standard_players=False, select_pair=False, qualified_only=False):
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
            **({"private_pair": reference_pair(info.get("formats") or [], qualified_only=qualified_only)}
               if select_pair else {}),
        }, ydl.request_kinds


def reference_transport(transport, diagnostics, observation=None):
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
            if observation is not None:
                observation["player_path"] = "tv" if player_path else "unsupported"
            check(attempts and kind not in attempts and player_path, "reference_player_denied")
            if observation is not None:
                observation["player_revision"] = player_path.group(1)
            if diagnostics is not None:
                diagnostics.requests[-1]["player_revision"] = player_path.group(1)
        else:
            raise Stop("reference_destination_denied")
        attempts.append(kind)
        response = transport(request, path, headers)
        if kind == "GET player_source" and observation is not None:
            observation["player_bytes"] = len(response[1])
            observation["player_sha256"] = sha256(response[1]).hexdigest()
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
        transport = reference_transport(direct, diagnostics, observation) if reference else direct
        fields, request_kinds = read_metadata(url, transport, evaluate_isolated, diagnostics,
                                               standard_players=True, select_pair=select_pair,
                                               qualified_only=qualified_only)
    finally:
        sys.settrace(previous)
        if diagnostics is not None:
            diagnostics.elapsed_ms = round((monotonic() - started) * 1000)
            diagnostics.network_worker_remaining = any(thread.name == NETWORK_THREAD for thread in threads())
    return json.dumps({"status": "ok", **fields, "request_kinds": request_kinds}, ensure_ascii=True, allow_nan=False)
