package me.ditom.downwind.appupdate

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/*
 * The one install session the app may have open, and what a restart does with it. No download starts while a session
 * may still install, and only evidence that it is over releases that hold: a result for this session, or Android no
 * longer listing it. This lives beside the engine because the download manager reads it when it is created.
 */

/** [committed] is recorded just before the session is handed to Android. */
internal data class InstallSession(val id: Int, val versionCode: Long, val committed: Boolean)

internal enum class SessionRecovery {
    NONE,
    /** It may still install: the queue stays held. */
    HOLD,
    /** Left over from before it was handed to Android. */
    ABANDON,
    /** Android no longer lists it. */
    OVER,
    INSTALLED,
}

internal fun recoverSession(session: InstallSession?, listed: Boolean, installedCode: Long): SessionRecovery = when {
    session == null -> SessionRecovery.NONE
    installedCode >= session.versionCode -> SessionRecovery.INSTALLED
    !listed -> SessionRecovery.OVER
    session.committed -> SessionRecovery.HOLD
    else -> SessionRecovery.ABANDON
}

/** Kept apart from the backed-up preferences. Writes are synchronous: the process may end right after one. */
internal class InstallSessionStore(private val stored: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("appupdate_session", Context.MODE_PRIVATE),
    )

    fun read(): InstallSession? =
        if (!stored.contains(ID)) null
        else InstallSession(stored.getInt(ID, -1), stored.getLong(CODE, 0), stored.getBoolean(COMMITTED, false))

    fun write(session: InstallSession) = stored.edit(commit = true) {
        putInt(ID, session.id)
        putLong(CODE, session.versionCode)
        putBoolean(COMMITTED, session.committed)
    }

    fun clear() = stored.edit(commit = true) { clear() }

    private companion object {
        const val ID = "id"
        const val CODE = "versionCode"
        const val COMMITTED = "committed"
    }
}

/** Whether Android still has this session. When it cannot be asked, it is taken to be there. */
internal fun sessionListed(context: Context, id: Int): Boolean = try {
    context.packageManager.packageInstaller.getSessionInfo(id) != null
} catch (_: RuntimeException) {
    true
}

internal fun abandonSession(context: Context, id: Int) {
    try {
        context.packageManager.packageInstaller.abandonSession(id)
    } catch (_: SecurityException) {
        // Already gone, or not ours. Whether it is gone is asked separately.
    } catch (_: IllegalStateException) {
    }
}

/**
 * Settles the recorded session before the first download can start. True when the queue has to stay held.
 * Call once per process, before anything creates a session.
 */
internal fun installHoldAtStart(context: Context): Boolean {
    val store = InstallSessionStore(context)
    val session = store.read() ?: return false
    val installed = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
    var recovery = recoverSession(session, sessionListed(context, session.id), installed)
    if (recovery == SessionRecovery.ABANDON) {
        abandonSession(context, session.id)
        recovery = if (sessionListed(context, session.id)) SessionRecovery.HOLD else SessionRecovery.OVER
    }
    if (recovery != SessionRecovery.HOLD) store.clear()
    return recovery == SessionRecovery.HOLD
}
