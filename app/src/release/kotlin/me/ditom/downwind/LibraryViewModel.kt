package me.ditom.downwind

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import java.util.concurrent.Executors
import me.ditom.downwind.background.Downloads
import me.ditom.downwind.download.HistoryEntry
import me.ditom.downwind.download.QueueState

/** The queue and the download history. Both belong to the process; this only reflects and drives them. */
internal class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val downloads = Downloads.manager(application)
    private val main = Handler(Looper.getMainLooper())
    private val files = Executors.newSingleThreadExecutor()
    private var closed = false
    private var checkedHistory: List<HistoryEntry> = emptyList()
    private val stopObserving: () -> Unit
    private val stopReports: () -> Unit

    var queue by mutableStateOf(QueueState())
        private set
    /** Something to tell the user once, whichever screen is open: a job ended, or a file would not open. */
    var report by mutableStateOf<String?>(null)
        private set
    /** History entries whose file is no longer readable. */
    var missing by mutableStateOf(emptySet<String>())
        private set

    init {
        stopReports = downloads.observeReports { report = "${it.title}: ${it.message}" }
        stopObserving = downloads.observe(::show)
    }

    private fun show(state: QueueState) {
        queue = state
        if (state.history != checkedHistory) refreshFiles()
    }

    /** Files can be moved or deleted by other apps at any time. */
    fun refreshFiles() {
        val history = queue.history
        checkedHistory = history
        val resolver = getApplication<Application>().contentResolver
        files.execute {
            val gone = history.filterNot { entry ->
                runCatching { resolver.openFileDescriptor(entry.uri.toUri(), "r")?.use { true } }.getOrNull() == true
            }.map { it.id }.toSet()
            main.post { if (!closed) missing = gone }
        }
    }

    fun reportShown() {
        report = null
    }

    fun openFailed() {
        report = "Android could not open this file. It may have been moved or deleted."
        refreshFiles()
    }

    fun startQueue() = downloads.startQueue()

    fun pause(id: String) = downloads.pause(id)

    fun resume(id: String) = downloads.resume(id)

    fun cancel(id: String) = downloads.cancel(id)

    fun remove(id: String) = downloads.remove(id)

    fun move(id: String, up: Boolean) = downloads.move(id, up)

    /** Removes the record only. The saved file stays. */
    fun removeHistory(id: String) = downloads.removeHistory(id)

    override fun onCleared() {
        closed = true
        stopObserving()
        stopReports()
        files.shutdown()
    }
}
