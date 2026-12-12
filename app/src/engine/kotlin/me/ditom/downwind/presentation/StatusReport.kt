package me.ditom.downwind.presentation

import me.ditom.downwind.ExperienceProfile

/** The kind of the default network. [NONE] is no network at all; [UNKNOWN] is a network Android did not describe. */
internal enum class NetworkKind { WIFI, MOBILE, ETHERNET, VPN, OTHER, NONE, UNKNOWN }

/** What is known about the default network right now: whether it works and what kind it is. Local state only. */
internal data class NetworkSnapshot(val state: NetworkState, val kind: NetworkKind) {
    companion object {
        val NONE = NetworkSnapshot(NetworkState.NONE, NetworkKind.NONE)
        val UNKNOWN = NetworkSnapshot(NetworkState.UNKNOWN, NetworkKind.UNKNOWN)
    }
}

/**
 * Turns what Android reports about a network into a [NetworkSnapshot]. A VPN is named as a VPN, even over Wi-Fi or
 * mobile data, because that is what the app's traffic goes through; Android does not say which link lies beneath.
 */
internal fun classifyNetwork(
    hasInternet: Boolean, validated: Boolean, vpn: Boolean, wifi: Boolean, cellular: Boolean, ethernet: Boolean,
): NetworkSnapshot {
    if (!hasInternet) return NetworkSnapshot.NONE
    val kind = when {
        vpn -> NetworkKind.VPN
        wifi -> NetworkKind.WIFI
        cellular -> NetworkKind.MOBILE
        ethernet -> NetworkKind.ETHERNET
        else -> NetworkKind.OTHER
    }
    return NetworkSnapshot(if (validated) NetworkState.VALIDATED else NetworkState.UNVALIDATED, kind)
}

internal enum class StatusComponent { NETWORK, ENGINE, APP }

/** Where a status row, or the action of an issue, leads. */
internal enum class StatusDestination { CONNECTIVITY, ENGINE_SETTINGS, ABOUT }

internal val StatusComponent.destination
    get() = when (this) {
        StatusComponent.NETWORK -> StatusDestination.CONNECTIVITY
        StatusComponent.ENGINE -> StatusDestination.ENGINE_SETTINGS
        StatusComponent.APP -> StatusDestination.ABOUT
    }

/** The short word shown next to a component's status in the Advanced and Full profiles. */
internal enum class StatusDetail {
    WORKING, LIMITED_INTERNET, NO_CONNECTION, NOT_KNOWN, CHECKING, UPDATE_AVAILABLE, UPDATE_CHECK_FAILED,
    ENGINE_CHANGING, NOT_CHECKED,
}

/** [kind] matters to the network row only, for its icon and name. */
internal data class StatusRow(
    val component: StatusComponent,
    val level: StatusLevel,
    val detail: StatusDetail,
    val kind: NetworkKind = NetworkKind.UNKNOWN,
)

internal enum class IssueKind { NO_CONNECTION, LIMITED_INTERNET, ENGINE_UPDATE, ENGINE_CHANGING, ENGINE_CHECK_FAILED }

/** Something the user can act on. [version] is the engine version found, for [IssueKind.ENGINE_UPDATE]. */
internal data class StatusIssue(val kind: IssueKind, val destination: StatusDestination, val version: String? = null)

/** Everything the Status Center and the Home indicator show, derived from local facts only. */
internal data class StatusReport(val level: StatusLevel, val rows: List<StatusRow>, val issues: List<StatusIssue>)

/** Simple shows names and icons; Advanced and Full add the short status word. */
internal fun showsStatusDetail(profile: ExperienceProfile) = profile != ExperienceProfile.SIMPLE

/**
 * The app row is always unknown and never an issue: Downwind has no way to learn whether a newer app exists yet, and
 * it must not claim that it is up to date.
 */
internal fun statusReport(
    network: NetworkSnapshot,
    checking: Boolean,
    engineChanging: Boolean,
    installed: String?,
    lastCheck: UpdateCheckRecord?,
): StatusReport {
    val net = when (network.state) {
        NetworkState.VALIDATED -> StatusRow(StatusComponent.NETWORK, StatusLevel.READY, StatusDetail.WORKING, network.kind)
        NetworkState.UNVALIDATED ->
            StatusRow(StatusComponent.NETWORK, StatusLevel.ATTENTION, StatusDetail.LIMITED_INTERNET, network.kind)
        NetworkState.NONE ->
            StatusRow(StatusComponent.NETWORK, StatusLevel.PROBLEM, StatusDetail.NO_CONNECTION, NetworkKind.NONE)
        NetworkState.UNKNOWN ->
            StatusRow(StatusComponent.NETWORK, StatusLevel.UNKNOWN, StatusDetail.NOT_KNOWN, network.kind)
    }
    val newer = newerEngine(lastCheck, installed)
    val (engineLevel, engineDetail) = when {
        checking -> StatusLevel.CHECKING to StatusDetail.CHECKING
        engineChanging -> StatusLevel.ATTENTION to StatusDetail.ENGINE_CHANGING
        newer != null -> StatusLevel.ATTENTION to StatusDetail.UPDATE_AVAILABLE
        lastCheck?.outcome == CheckOutcome.FAILED -> StatusLevel.ATTENTION to StatusDetail.UPDATE_CHECK_FAILED
        installed == null -> StatusLevel.UNKNOWN to StatusDetail.NOT_KNOWN
        else -> StatusLevel.READY to StatusDetail.WORKING
    }
    val rows = listOf(
        net,
        StatusRow(StatusComponent.ENGINE, engineLevel, engineDetail),
        StatusRow(StatusComponent.APP, StatusLevel.UNKNOWN, StatusDetail.NOT_CHECKED),
    )
    val issues = buildList {
        when (net.detail) {
            StatusDetail.NO_CONNECTION -> add(StatusIssue(IssueKind.NO_CONNECTION, StatusDestination.CONNECTIVITY))
            StatusDetail.LIMITED_INTERNET -> add(StatusIssue(IssueKind.LIMITED_INTERNET, StatusDestination.CONNECTIVITY))
            else -> Unit
        }
        when (engineDetail) {
            StatusDetail.UPDATE_AVAILABLE ->
                add(StatusIssue(IssueKind.ENGINE_UPDATE, StatusDestination.ENGINE_SETTINGS, newer))
            StatusDetail.ENGINE_CHANGING -> add(StatusIssue(IssueKind.ENGINE_CHANGING, StatusDestination.ENGINE_SETTINGS))
            StatusDetail.UPDATE_CHECK_FAILED ->
                add(StatusIssue(IssueKind.ENGINE_CHECK_FAILED, StatusDestination.ENGINE_SETTINGS))
            else -> Unit
        }
    }
    return StatusReport(statusLevel(network.state, checking, engineChanging, installed, lastCheck), rows, issues)
}
