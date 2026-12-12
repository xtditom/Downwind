package me.ditom.downwind

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.IntentSender
import android.os.Build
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
import me.ditom.downwind.presentation.sourceLink
import me.ditom.downwind.storage.HistoryChange
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.MediaStoreSavedFiles
import me.ditom.downwind.storage.Removal
import me.ditom.downwind.storage.afterConsent
import me.ditom.downwind.storage.historyAfter
import me.ditom.downwind.storage.removeSavedFile

/** The queue and the download history. Both belong to the process; this only reflects and drives them. */
internal class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val downloads = Downloads.manager(application)
    private val main = Handler(Looper.getMainLooper())
    private val files = Executors.newSingleThreadExecutor()
    private var closed = false
    private var checkedHistory: List<HistoryEntry> = emptyList()
    private val stopObserving: () -> Unit
    private val stopReports: () -> Unit
    private val savedFiles = MediaStoreSavedFiles(application.contentResolver)
    /** The entry whose deletion Android asked the user to allow, while that question is on screen. */
    private var awaiting: HistoryEntry? = null
    /** Whether the user chose to keep [awaiting] in History for redownload. */
    private var awaitingKeep = false

    var queue by mutableStateOf(QueueState())
        private set
    /** Something to tell the user once, whichever screen is open: a job ended, or a file would not open. */
    var report by mutableStateOf<String?>(null)
        private set
    /** History entries whose file is no longer readable. */
    var missing by mutableStateOf(emptySet<String>())
        private set

    /** Android needs the user's consent to delete this entry's file: shown once, then taken by [takeConsent]. */
    var consent by mutableStateOf<IntentSender?>(null)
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
            // A file the user deleted in the app is known to be gone; only the others are checked.
            val gone = history.filterNot { it.deleted }.filterNot { entry ->
                runCatching { resolver.openFileDescriptor(entry.uri.toUri(), "r")?.use { true } }.getOrNull() == true
            }.map { it.id }.toSet()
            main.post { if (!closed) missing = gone }
        }
    }

    fun reportShown() {
        report = null
    }

    fun openFailed() {
        report = getApplication<Application>().getString(R.string.library_open_failed)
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

    /** Copies the video's own address, rebuilt from its ID. A media address is never involved. */
    fun copyLink(source: String) {
        val link = sourceLink(source) ?: return tell(R.string.history_link_unavailable)
        val app = getApplication<Application>()
        app.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(app.getString(R.string.history_copy_link), link))
        // From Android 13 the system confirms a copy itself.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) tell(R.string.history_link_copied)
    }

    /**
     * Deletes the saved file of [entry] from the device. The file is addressed by the MediaStore identity History
     * recorded and is deleted only while it still has the saved name in Downwind's folder. After a confirmed deletion the
     * entry is removed, or, with [keepForRedownload], kept and marked as deleted; any other outcome leaves it untouched.
     * If Android wants the user's consent, [consent] carries the request.
     */
    fun deleteFile(entry: HistoryEntry, keepForRedownload: Boolean) {
        files.execute {
            val result = removeSavedFile(savedFiles, entry.uri, entry.displayName, MediaPublisher.DESTINATION)
            main.post { if (!closed) deleted(entry, result, keepForRedownload) }
        }
    }

    private fun deleted(entry: HistoryEntry, result: Removal<IntentSender>, keep: Boolean) = when (result) {
        Removal.Removed -> removed(entry, keep)
        // Someone else removed it a moment before: not the app's deletion, so the entry stays and says File unavailable.
        Removal.AlreadyGone -> goneAfterDelete(entry, R.string.history_delete_gone)
        // Not seen is not gone: say only that the file is unavailable, and let the row's own check mark it.
        Removal.NotVisible -> unavailable(R.string.history_delete_unavailable)
        Removal.NotSavedFile -> tell(R.string.history_delete_foreign)
        Removal.Denied -> tell(R.string.history_delete_denied)
        Removal.AccessUnavailable -> tell(R.string.history_delete_access)
        Removal.Failed -> tell(R.string.history_delete_failed)
        is Removal.NeedsConsent -> {
            awaiting = entry
            awaitingKeep = keep
            consent = result.consent
        }
    }

    private fun removed(entry: HistoryEntry, keep: Boolean) {
        when (historyAfter(Removal.Removed, keep)) {
            HistoryChange.MARK_DELETED -> {
                downloads.markHistoryDeleted(entry.id)
                tell(R.string.history_deleted_kept)
            }
            HistoryChange.REMOVE_ENTRY -> {
                downloads.removeHistory(entry.id)
                tell(R.string.history_deleted_removed)
            }
            HistoryChange.KEEP_AS_IS -> Unit
        }
        refreshFiles()
    }

    private fun unavailable(message: Int) {
        tell(message)
        refreshFiles()
    }

    private fun goneAfterDelete(entry: HistoryEntry, message: Int) {
        missing = missing + entry.id
        tell(message)
        refreshFiles()
    }

    /** The screen launches the request once and takes it, so a recreated screen does not ask again. */
    fun takeConsent(): IntentSender? = consent.also { consent = null }

    /** The user answered Android's question. A refusal changes nothing; an approval is checked, not assumed. */
    fun consentAnswered(granted: Boolean) {
        val entry = awaiting ?: return refreshFiles()
        val keep = awaitingKeep
        awaiting = null
        if (!granted) return tell(R.string.history_delete_cancelled)
        files.execute {
            val result = afterConsent(savedFiles, entry.uri)
            main.post { if (!closed) deleted(entry, result, keep) }
        }
    }

    private fun tell(message: Int) {
        report = getApplication<Application>().getString(message)
    }

    override fun onCleared() {
        closed = true
        stopObserving()
        stopReports()
        files.shutdown()
    }
}
