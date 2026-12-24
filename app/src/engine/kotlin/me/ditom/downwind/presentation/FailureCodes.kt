package me.ditom.downwind.presentation

import me.ditom.downwind.download.DownloadManager
import me.ditom.downwind.download.JobEnd
import me.ditom.downwind.download.REFUSED_REASON
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.engine.ListingResult

/*
 * The codes a failed link check can carry. Each is built from the fixed words below, so that what is logged, kept and
 * reported never holds a link, a title or anything YouTube sent. The words match youtube_metadata.py.
 */
internal object FailureCodes {
    private val STAGES = setOf(
        "watch", "player", "player_js", "config", "next", "iframe", "listing", "other", "client",
        "tv", "tv_downgraded", "tv_embedded", "tv_samsung", "tv_simply", "visionos", "ios", "android", "android_vr",
        "web", "web_creator", "web_embedded", "web_music", "web_safari", "mweb",
    )
    private val DETAILS = setOf(
        "login_required", "error", "unplayable", "live_stream_offline", "content_check_required", "age_check_required",
        "age_verification_required", "age", "private", "no_status", "other_status", "live", "not_public",
        "http_403", "http_429", "http_4xx", "http_5xx", "http_other",
        "redirect_sorry", "redirect_consent", "redirect_youtube", "redirect_other", "redirect_unnamed",
    )
    private val STOPS = setOf(
        "api_request_denied", "api_target_denied", "credentials_denied", "deadline", "destination_denied", "dns_failed",
        "download_denied", "endpoint_denied", "evaluator_challenge_failed", "evaluator_failed", "evaluator_init",
        "evaluator_input_denied", "evaluator_invalid_output", "evaluator_selection", "evaluator_timeout",
        "evaluator_unavailable", "internal_error", "invalid_url", "network_busy", "network_error", "nonpublic_address",
        "origin_denied", "player_access_denied", "player_provenance_denied", "player_request_refused",
        "player_response_missing", "public_video_required", "redirect_denied", "reference_client_denied",
        "reference_destination_denied", "reference_media_destination_denied", "reference_player_denied",
        "reference_request_limit", "reference_watch_denied", "request_limit", "request_timeout", "request_type_denied",
        "response_encoding_denied", "response_limit", "reviewed_profiles_unavailable", "runtime_unavailable",
        "session_policy", "single_video_required", "tls_configuration", "tls_error", "traffic_check_redirect",
        "transport_error", "unexpected_metadata_result", "unselected_player_denied", "upstream_http_error",
        "upstream_rate_limited", "visitor_header_denied", "watch_query_denied", "webview_unsupported",
    )

    /** Where YouTube turned a request away and how, for example `watch.login_required`. */
    fun isEvidence(value: String): Boolean {
        val dot = value.indexOf('.')
        return dot > 0 && value.substring(0, dot) in STAGES && value.substring(dot + 1) in DETAILS
    }

    fun accepts(value: String) = value in STOPS || isEvidence(value)

    /** The short code to keep: the evidence when there is some, otherwise the stop code. Null when neither is known. */
    fun of(stop: String, evidence: String?) = evidence?.takeIf(::isEvidence) ?: stop.takeIf { it in STOPS }
}

internal fun listingFailure(code: String) = when (code) {
    // YouTube turned the request away; asking again at once is likely to get the same answer.
    "player_request_refused", "upstream_rate_limited", "traffic_check_redirect" -> ListingFailure.REFUSED
    "dns_failed", "network_error", "tls_error", "network_busy", "upstream_http_error" -> ListingFailure.NETWORK
    "deadline", "request_timeout", "evaluator_timeout" -> ListingFailure.TIMEOUT
    "evaluator_input_denied", "reference_player_denied" -> ListingFailure.UNREVIEWED_PLAYER
    "player_access_denied", "public_video_required" -> ListingFailure.ACCESS
    "webview_unsupported" -> ListingFailure.WEBVIEW
    "runtime_unavailable", "reviewed_profiles_unavailable", "evaluator_init", "evaluator_unavailable",
    "evaluator_failed" -> ListingFailure.RUNTIME
    else -> ListingFailure.EXTRACTION
}

/** What a link check from Home means for the queue: a refusal holds it, as a refused job does. Nothing else does. */
internal fun DownloadManager.lookedUp(result: ListingResult) {
    if (result is ListingResult.Failed && result.reason == ListingFailure.REFUSED) hold()
}

/** How a queued job ends when its lookup fails. Only two are about the video; the rest would stop the next job too. */
internal fun ListingFailure.notStarted() = JobEnd.NotStarted(
    if (this == ListingFailure.REFUSED) REFUSED_REASON else "LISTING_$name",
    jobSpecific = this == ListingFailure.ACCESS || this == ListingFailure.UNSUPPORTED_URL,
)
