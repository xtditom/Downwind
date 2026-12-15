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
import androidx.lifecycle.AndroidViewModel
import java.util.concurrent.Executors
import me.ditom.downwind.background.Downloads
import me.ditom.downwind.download.HistoryEntry
import me.ditom.downwind.download.HistoryEvent
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.presentation.QueueDrain
import me.ditom.downwind.presentation.pauseHoldsWaitingJobs
import me.ditom.downwind.presentation.sourceLink
import me.ditom.downwind.storage.FileState
import me.ditom.downwind.storage.HistoryChange
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.MediaStoreSavedFiles
import me.ditom.downwind.storage.Removal
import me.ditom.downwind.storage.SavedFile
import me.ditom.downwind.storage.afterConsent
import me.ditom.downwind.storage.historyAfter
import me.ditom.downwind.storage.removeSavedFile
import me.ditom.downwind.storage.savedFileState

/** The queue and the download history. Both belong to the process; this only reflects and drives them. */
internal class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val downloads = Downloads.manager(application)
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var closed = false
    private var checkedHistory: List<HistoryEntry> = emptyList()
    private val stopObserving: () -> Unit
    private val stopReports: () -> Unit
    private val savedFiles = MediaStoreSavedFiles(application.contentResolver)
    private val drain = QueueDrain()

    /** A download has just finished and left the queue empty. The screen reads it once. */
    var drained by mutableStateOf(false)
        private set

    fun drainedShown() {
        drained = false
    }
    /** The entry whose deletion Android asked the user to allow, while that question is on screen. */
    private var awaiting: HistoryEntry? = null
    /** Whether the user chose to keep [awaiting] in History for redownload. */
    private var awaitingKeep = false

    var queue by mutableStateOf(QueueState())
        private set
    /** Something to tell the user once, whichever screen is open: a job ended, or a file would not open. */
    var report by mutableStateOf<String?>(null)
        private set
    /** How each History entry's file looked when last checked. An entry not yet checked is absent. */
    var files by mutableStateOf(emptyMap<String, FileState>())
        private set
    /** True while Open or Share is checking a file, so that a second tap does not launch twice. */
    private var checking = false
    /** Entries whose file is being read and checked before it is deleted. */
    var verifying by mutableStateOf(emptySet<String>())
        private set

    /** Android needs the user's consent to delete this entry's file: shown once, then taken by [takeConsent]. */
    var consent by mutableStateOf<IntentSender?>(null)
        private set

    init {
        stopReports = downloads.observeReports {
            drain.jobEnded(it.id, savedFile = it.saved != null)
            report = "${it.title}: ${it.message}"
        }
        stopObserving = downloads.observe(::show)
    }

    private fun show(state: QueueState) {
        queue = state
        if (drain.emptiedBy(state)) drained = true
        if (state.history != checkedHistory) refreshFiles()
    }

    /** Files can be moved, changed or deleted by other apps at any time. */
    fun refreshFiles() {
        if (closed) return
        val history = queue.history
        checkedHistory = history
        io.execute {
            // A file the user deleted in the app is known to be gone; only the others are checked.
            val checked = history.filterNot { it.deleted }.associate { it.id to savedFileState(savedFiles, it.saved()) }
            // Without an answer from MediaStore, what was known before stands.
            main.post { if (!closed) files = checked.mapValues { (id, state) -> known(id, state) } }
        }
    }

    private fun known(id: String, state: FileState) =
        if (state == FileState.UNKNOWN) files[id] ?: FileState.UNKNOWN else state

    private fun HistoryEntry.saved() =
        SavedFile(uri, displayName, MediaPublisher.DESTINATION, bytes.takeIf { verified }, sha256)

    /**
     * Looks at the file again before Open or Share, as it may have changed since the list was drawn. [launch] runs only
     * while something can still be opened under the entry's identity; otherwise the user is told.
     */
    fun withFile(entry: HistoryEntry, launch: () -> Unit) {
        if (checking) return
        checking = true
        io.execute {
            val state = savedFileState(savedFiles, entry.saved())
            main.post {
                checking = false
                if (closed) return@post
                files = files + (entry.id to known(entry.id, state))
                when (state) {
                    FileState.AVAILABLE, FileState.CHANGED -> launch()
                    FileState.UNAVAILABLE -> tell(R.string.history_open_unavailable)
                    FileState.UNKNOWN -> tell(R.string.history_delete_access)
                }
            }
        }
    }

    fun reportShown() {
        report = null
    }

    fun openFailed() {
        report = getApplication<Application>().getString(R.string.library_open_failed)
        refreshFiles()
    }

    fun noAppToOpen() = tell(R.string.library_no_app)

    fun startQueue() = downloads.startQueue()

    /** Pausing one of two running downloads leaves the other running; the waiting ones are held, and the user is told. */
    fun pause(id: String) {
        val holdsWaiting = pauseHoldsWaitingJobs(queue, id)
        downloads.pause(id)
        if (holdsWaiting) tell(R.string.queue_pause_holds)
    }

    /** The "Downloads at the same time" preference, applied now; a lower value stops nothing. */
    fun applyLimit(limit: Int) = downloads.setLimit(limit)

    fun resume(id: String) = downloads.resume(id)

    fun cancel(id: String) = downloads.cancel(id)

    fun remove(id: String) = downloads.remove(id)

    fun move(id: String, up: Boolean) = downloads.move(id, up)

    /** Removes every record. The saved files stay. */
    fun clearHistory() = downloads.clearHistory(io) { left ->
        val resources = getApplication<Application>().resources
        if (left > 0) report = resources.getQuantityString(R.plurals.files_history_clear_failed, left, left)
        else if (left < 0) tell(R.string.files_history_clear_error)
    }

    /** Removes the record only. The saved file stays. */
    fun removeHistory(id: String) {
        if (!downloads.removeHistory(id)) tell(R.string.history_remove_failed)
    }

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
        // The content is read first, which takes a while for a large file: one request per entry at a time.
        if (entry.id in verifying) return
        verifying = verifying + entry.id
        io.execute {
            val result = removeSavedFile(savedFiles, entry.saved())
            // Also when the screen has gone meanwhile: a file that was deleted must still be recorded.
            main.post {
                verifying = verifying - entry.id
                deleted(entry, result, keepForRedownload)
            }
        }
    }

    private fun deleted(entry: HistoryEntry, result: Removal<IntentSender>, keep: Boolean) = when (result) {
        Removal.Removed -> removed(entry, keep)
        // Someone else removed it a moment before: not the app's deletion, so the entry stays and says File unavailable.
        Removal.AlreadyGone -> unavailable(R.string.history_delete_gone)
        // Not seen is not gone: say only that the file is unavailable, and let the row's own check mark it.
        Removal.NotVisible -> unavailable(R.string.history_delete_unavailable)
        Removal.NotSavedFile -> unavailable(R.string.history_delete_foreign)
        Removal.NoFingerprint -> tell(R.string.history_delete_unchecked)
        Removal.Unverified -> unavailable(R.string.history_delete_unverified)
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
            HistoryChange.MARK_DELETED -> tell(
                if (downloads.markHistoryDeleted(entry.id)) R.string.history_deleted_kept
                else R.string.history_deleted_unrecorded,
            )
            HistoryChange.REMOVE_ENTRY -> tell(
                if (downloads.removeHistory(entry.id, HistoryEvent.FILE_DELETED)) R.string.history_deleted_removed
                else R.string.history_deleted_unrecorded,
            )
            HistoryChange.KEEP_AS_IS -> Unit
        }
        refreshFiles()
    }

    private fun unavailable(message: Int) {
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
        io.execute {
            val result = afterConsent(savedFiles, entry.uri)
            main.post { deleted(entry, result, keep) }
        }
    }

    private fun tell(message: Int) {
        report = getApplication<Application>().getString(message)
    }

    override fun onCleared() {
        closed = true
        stopObserving()
        stopReports()
        io.shutdown()
    }
}
