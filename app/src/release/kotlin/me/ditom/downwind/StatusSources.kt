package me.ditom.downwind

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import me.ditom.downwind.presentation.CheckOutcome
import me.ditom.downwind.presentation.NetworkSnapshot
import me.ditom.downwind.presentation.classifyNetwork
import me.ditom.downwind.presentation.UpdateCheckRecord

/** The last engine update check. Kept outside the backed-up preferences. */
internal class UpdateCheckStore(context: Context) {
    private val stored = context.applicationContext.getSharedPreferences("status", Context.MODE_PRIVATE)

    fun read(): UpdateCheckRecord? {
        val outcome = CheckOutcome.entries.firstOrNull { it.name == stored.getString(OUTCOME, null) } ?: return null
        return UpdateCheckRecord(stored.getLong(AT, 0), outcome, stored.getString(VERSION, null))
    }

    /** When a check was last started, whatever came of it. Null when never. */
    var attemptedAtMillis: Long?
        get() = if (stored.contains(ATTEMPT)) stored.getLong(ATTEMPT, 0) else null
        set(value) = stored.edit { if (value == null) remove(ATTEMPT) else putLong(ATTEMPT, value) }

    fun write(record: UpdateCheckRecord?) = stored.edit {
        remove(AT)
        remove(OUTCOME)
        remove(VERSION)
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
        const val ATTEMPT = "attemptedAt"
    }
}

/** What Android says about a network's capabilities, as a [NetworkSnapshot]. Reads local state only. */
internal fun classify(capabilities: NetworkCapabilities) = classifyNetwork(
    hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
    validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
    vpn = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
    wifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
    cellular = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
    ethernet = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
)

/**
 * The default network, observed through Android's own callbacks while the app is on screen, so the Home indicator and
 * the Status Center follow Wi-Fi, mobile data and VPN changes without polling. It sends nothing: it only listens.
 * [start] and [stop] follow the activity's started state; [refresh] re-reads the current state. Use from the main thread.
 */
internal class ConnectivityMonitor(context: Context) {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var tracked: Network? = null

    /** Observable. Setting an equal value changes nothing, so an unchanged network never recomposes anything. */
    var snapshot by mutableStateOf(read())
        private set

    fun refresh() = publish(read())

    fun start() {
        if (callback != null) return
        refresh()
        val next = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                tracked = network
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                tracked = network
                publish(classify(capabilities))
            }

            override fun onLost(network: Network) {
                // When the default network changes, the old one can be reported lost after the new one is available.
                if (network == tracked) {
                    tracked = null
                    publish(NetworkSnapshot.NONE)
                }
            }
        }
        // Callbacks arrive on the main thread, so no state is written from another one.
        val registered = runCatching { checkNotNull(connectivity).registerDefaultNetworkCallback(next, main) }.isSuccess
        if (registered) callback = next
    }

    fun stop() {
        val registered = callback ?: return
        callback = null
        tracked = null
        runCatching { checkNotNull(connectivity).unregisterNetworkCallback(registered) }
    }

    private fun publish(next: NetworkSnapshot) {
        if (next != snapshot) snapshot = next
    }

    private fun read(): NetworkSnapshot = runCatching {
        val manager = checkNotNull(connectivity)
        val network = manager.activeNetwork ?: return@runCatching NetworkSnapshot.NONE
        val capabilities = manager.getNetworkCapabilities(network) ?: return@runCatching NetworkSnapshot.UNKNOWN
        classify(capabilities)
    }.getOrDefault(NetworkSnapshot.UNKNOWN)
}
