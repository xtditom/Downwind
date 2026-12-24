package me.ditom.downwind.presentation

import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.UpdateCheckChoice

/*
 * What the Download Engine page shows, decided from facts the app already holds. Nothing here reads a file or touches the
 * network, so every state can be tested with plain values. The page never claims more than these facts say.
 */

private const val AUTO_CHECK_INTERVAL_MILLIS = 24 * 60 * 60 * 1000L

/** At most once a day however the last attempt ended. One recorded in the future, after the clock was set back, does not count. */
internal fun dailyCheckDue(lastAttemptMillis: Long?, nowMillis: Long) =
    lastAttemptMillis == null || nowMillis - lastAttemptMillis !in 0 until AUTO_CHECK_INTERVAL_MILLIS

/**
 * Whether opening the app may look for a newer engine by itself: only when the user chose that, on a validated network,
 * with no engine operation under way, and at most once a day however the last attempt ended. An attempt recorded in the
 * future, after the clock was set back, does not hold the next one off.
 */
internal fun automaticCheckDue(
    choice: UpdateCheckChoice, network: NetworkSnapshot, engineBusy: Boolean, lastAttemptMillis: Long?, nowMillis: Long,
) = choice == UpdateCheckChoice.ON_OPEN && network.state == NetworkState.VALIDATED && !engineBusy &&
    dailyCheckDue(lastAttemptMillis, nowMillis)

/** Where the engine in use comes from. [READING] means the engine files have not been read yet, so nothing is known. */
internal enum class EngineKind { READING, BUNDLED, UPDATED }

/**
 * The active engine and, only when it is an installed update, the bundled one it can fall back to. A bundled engine in use
 * is shown once, never as two identical versions.
 */
internal data class EngineSnapshot(val kind: EngineKind, val version: String?, val fallbackVersion: String?)

/** [installedVersion] is null until the files have been read. [installedBundled] says the bundled engine is in use. */
internal fun engineSnapshot(installedVersion: String?, installedBundled: Boolean, bundledVersion: String?): EngineSnapshot =
    when {
        installedVersion == null -> EngineSnapshot(EngineKind.READING, null, null)
        installedBundled -> EngineSnapshot(EngineKind.BUNDLED, installedVersion, null)
        else -> EngineSnapshot(EngineKind.UPDATED, installedVersion, bundledVersion?.takeIf { it != installedVersion })
    }

/**
 * What the last update check says, in terms the page can state. [AVAILABLE] needs a version that can be installed now;
 * [FOUND_EARLIER] is a newer version that a past check reported but that this session cannot install without checking again.
 * No state means "up to date": [NO_NEWER] is only the result of the check that was made.
 */
internal enum class UpdateState { NOT_CHECKED, CHECKING, NO_NEWER, AVAILABLE, FOUND_EARLIER, FAILED }

internal fun updateState(
    checking: Boolean,
    lastCheck: UpdateCheckRecord?,
    installed: String?,
    installable: String?,
): UpdateState = when {
    checking -> UpdateState.CHECKING
    installable != null -> UpdateState.AVAILABLE
    lastCheck == null -> UpdateState.NOT_CHECKED
    else -> when (lastCheck.outcome) {
        CheckOutcome.FAILED -> UpdateState.FAILED
        CheckOutcome.NO_NEWER -> UpdateState.NO_NEWER
        // A record about a version that is no longer newer than the engine in use says nothing useful now.
        CheckOutcome.NEWER_AVAILABLE ->
            if (newerEngine(lastCheck, installed) != null) UpdateState.FOUND_EARLIER else UpdateState.NOT_CHECKED
    }
}

/**
 * Which actions the page offers. They are the rules the page always had: Check waits only for another engine operation, and
 * Install and Use earlier engine also wait while a download runs. Install shows only for a version found in this session;
 * Use earlier engine only while an installed update is in use.
 */
internal data class EngineActions(
    val canCheck: Boolean,
    val showInstall: Boolean,
    val canInstall: Boolean,
    val showRecovery: Boolean,
    val canRecover: Boolean,
    val showBusyHint: Boolean,
)

internal fun engineActions(
    busy: Boolean,
    downloading: Boolean,
    installedBundled: Boolean?,
    installable: String?,
): EngineActions {
    val free = !busy && !downloading
    return EngineActions(
        canCheck = !busy,
        showInstall = installable != null,
        canInstall = free,
        showRecovery = installedBundled == false,
        canRecover = free,
        showBusyHint = downloading,
    )
}

/** What the Recovery section says about itself. */
internal enum class RecoveryState { UNKNOWN, NOT_NEEDED, AVAILABLE, WAITING }

internal fun recoveryState(installedBundled: Boolean?, downloading: Boolean, busy: Boolean): RecoveryState = when {
    installedBundled == null -> RecoveryState.UNKNOWN
    installedBundled -> RecoveryState.NOT_NEEDED
    downloading || busy -> RecoveryState.WAITING
    else -> RecoveryState.AVAILABLE
}

/** One bundled part of the engine. A null [version] is a part an installed update replaced, whose version is not read. */
internal data class EngineComponent(val name: String, val version: String?, val identifier: String)

/**
 * The versioned components, from the same record as the Licenses page. With an installed update, yt-dlp is
 * [activeVersion] and its challenge scripts are the ones that came with it.
 */
internal fun engineComponents(activeVersion: String?, updated: Boolean): List<EngineComponent> =
    Notices.bundled.filter { it.version != null }.map {
        val version = when {
            updated && it.name == "yt-dlp" -> activeVersion
            updated && it.name == "yt-dlp-ejs" -> null
            else -> it.version
        }
        EngineComponent(it.name, version, it.identifier)
    }

/** Simple keeps the component list collapsed; the others show it. */
internal fun collapsesComponents(profile: ExperienceProfile) = profile == ExperienceProfile.SIMPLE

/** Licence identifiers and the Android WebView version are Full's. */
internal fun showsComponentDetail(profile: ExperienceProfile) = profile == ExperienceProfile.FULL

/** The version rail (two linked versions) is extra detail, for Advanced and Full. */
internal fun showsVersionRail(profile: ExperienceProfile) = forProfile(profile, false, true, true)

/** The check details and the official source are for Advanced and Full. */
internal fun showsCheckDetails(profile: ExperienceProfile) = forProfile(profile, false, true, true)

/** The expandable account of the safeguards is for Full only. */
internal fun showsSafeguards(profile: ExperienceProfile) = forProfile(profile, false, false, true)
