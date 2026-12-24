package me.ditom.downwind.engine

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import me.ditom.downwind.presentation.FailureCodes

/** The last failed link check: its category, a short code, when, and whether a later check worked. Nothing else. */
internal data class LastFailure(
    val failure: ListingFailure,
    val code: String?,
    val atMillis: Long,
    val laterSuccess: Boolean = false,
)

/**
 * The most recent failed link check, kept across restarts so that it can still be read later. It sits in the app's
 * private "status" preferences, which Android does not back up. A newer failure replaces it; there is no history.
 */
internal class LastFailureStore(private val stored: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("status", Context.MODE_PRIVATE))

    fun read(): LastFailure? {
        val failure = ListingFailure.entries.firstOrNull { it.name == stored.getString(FAILURE, null) } ?: return null
        return LastFailure(
            failure,
            stored.getString(CODE, null)?.takeIf(FailureCodes::accepts),
            stored.getLong(AT, 0),
            stored.getBoolean(LATER_SUCCESS, false),
        )
    }

    fun failed(failure: ListingFailure, code: String?, atMillis: Long) = stored.edit {
        putString(FAILURE, failure.name)
        putLong(AT, atMillis)
        remove(LATER_SUCCESS)
        val kept = code?.takeIf(FailureCodes::accepts)
        if (kept == null) remove(CODE) else putString(CODE, kept)
    }

    fun succeeded() {
        if (stored.contains(FAILURE)) stored.edit { putBoolean(LATER_SUCCESS, true) }
    }

    private companion object {
        const val FAILURE = "lookupFailure"
        const val CODE = "lookupCode"
        const val AT = "lookupAt"
        const val LATER_SUCCESS = "lookupLaterSuccess"
    }
}
