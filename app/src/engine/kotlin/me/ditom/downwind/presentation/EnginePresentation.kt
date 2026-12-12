package me.ditom.downwind.presentation

import me.ditom.downwind.ExperienceProfile

/*
 * What the Download Engine page shows, decided from facts the app already holds. Nothing here reads a file or touches the
 * network, so every state can be tested with plain values. The page never claims more than these facts say.
 */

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

/** The version rail (two linked versions) is extra detail, for Advanced and Full. */
internal fun showsVersionRail(profile: ExperienceProfile) = forProfile(profile, false, true, true)

/** The check details and the official source are for Advanced and Full. */
internal fun showsCheckDetails(profile: ExperienceProfile) = forProfile(profile, false, true, true)

/** The expandable account of the safeguards is for Full only. */
internal fun showsSafeguards(profile: ExperienceProfile) = forProfile(profile, false, false, true)
