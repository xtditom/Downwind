package me.ditom.downwind.presentation

import me.ditom.downwind.engine.EngineVersion

/** What Android reports about the active network. It says nothing about reaching any particular site. */
internal enum class NetworkState { VALIDATED, UNVALIDATED, NONE, UNKNOWN }

internal enum class CheckOutcome { NEWER_AVAILABLE, NO_NEWER, FAILED }

/** The last engine update check the user started. [version] is set only for [CheckOutcome.NEWER_AVAILABLE]. */
internal data class UpdateCheckRecord(val atMillis: Long, val outcome: CheckOutcome, val version: String?)

/** Whether the last check found an engine newer than the one now in use. */
internal fun newerEngine(lastCheck: UpdateCheckRecord?, installed: String?): String? {
    val found = lastCheck?.takeIf { it.outcome == CheckOutcome.NEWER_AVAILABLE }?.version ?: return null
    if (!EngineVersion.isValid(found)) return null
    return found.takeIf { installed == null || EngineVersion.isNewer(found, installed) }
}

internal enum class StatusLevel { CHECKING, PROBLEM, ATTENTION, UNKNOWN, READY }

/** [READY] means no known issue. It does not claim that downloads work or that anything is up to date. */
internal fun statusLevel(
    network: NetworkState,
    checking: Boolean,
    engineChanging: Boolean,
    installed: String?,
    lastCheck: UpdateCheckRecord?,
    appUpdate: Boolean = false,
): StatusLevel = when {
    checking -> StatusLevel.CHECKING
    network == NetworkState.NONE -> StatusLevel.PROBLEM
    network == NetworkState.UNVALIDATED || engineChanging || appUpdate || lastCheck?.outcome == CheckOutcome.FAILED ||
        newerEngine(lastCheck, installed) != null -> StatusLevel.ATTENTION
    // Until the engine files have been read, the engine's state is not known either.
    network == NetworkState.UNKNOWN || installed == null -> StatusLevel.UNKNOWN
    else -> StatusLevel.READY
}
