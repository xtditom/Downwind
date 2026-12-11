package me.ditom.downwind

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.edit
import me.ditom.downwind.presentation.CheckOutcome
import me.ditom.downwind.presentation.NetworkState
import me.ditom.downwind.presentation.UpdateCheckRecord

/** The last engine update check. Kept outside the backed-up preferences. */
internal class UpdateCheckStore(context: Context) {
    private val stored = context.applicationContext.getSharedPreferences("status", Context.MODE_PRIVATE)

    fun read(): UpdateCheckRecord? {
        val outcome = CheckOutcome.entries.firstOrNull { it.name == stored.getString(OUTCOME, null) } ?: return null
        return UpdateCheckRecord(stored.getLong(AT, 0), outcome, stored.getString(VERSION, null))
    }

    fun write(record: UpdateCheckRecord?) = stored.edit {
        clear()
        if (record != null) {
            putLong(AT, record.atMillis)
            putString(OUTCOME, record.outcome.name)
            record.version?.let { putString(VERSION, it) }
        }
    }

    private companion object {
        const val AT = "at"
        const val OUTCOME = "outcome"
        const val VERSION = "version"
    }
}

/** What Android says about the active network right now. Reads local state only; nothing is sent. */
internal fun networkState(context: Context): NetworkState = runCatching {
    val connectivity = checkNotNull(context.getSystemService(ConnectivityManager::class.java))
    val network = connectivity.activeNetwork ?: return NetworkState.NONE
    val capabilities = connectivity.getNetworkCapabilities(network) ?: return NetworkState.UNKNOWN
    when {
        !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> NetworkState.NONE
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> NetworkState.VALIDATED
        else -> NetworkState.UNVALIDATED
    }
}.getOrDefault(NetworkState.UNKNOWN)
