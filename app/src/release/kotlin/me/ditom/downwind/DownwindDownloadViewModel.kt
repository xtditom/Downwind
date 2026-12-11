package me.ditom.downwind

import android.app.Application
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import java.util.concurrent.Executors
import me.ditom.downwind.background.Downloads
import me.ditom.downwind.download.AddResult
import me.ditom.downwind.download.HistoryEntry
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.engine.InstalledEngine
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.engine.ListingResult
import me.ditom.downwind.engine.UpdateCheck
import me.ditom.downwind.engine.UpdateInstall
import me.ditom.downwind.engine.YouTubeEngine
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeListing
import me.ditom.downwind.engine.YouTubeMetadata

internal enum class Screen(val label: String) { ADD("Download"), QUEUE("Queue"), HISTORY("History") }

internal class DownwindDownloadViewModel(application: Application) : AndroidViewModel(application) {
    private val engine = YouTubeEngine.get(application)
    private val downloads = Downloads.manager(application)
    private val runner = Downloads.runner(application)
    private val main = Handler(Looper.getMainLooper())
    private val files = Executors.newSingleThreadExecutor()
    private var closed = false
    private var listing: YouTubeListing? = null
    private var fetchCancellation: CancellationSignal? = null
    private var checkedHistory: List<HistoryEntry> = emptyList()
    private val stopObserving: () -> Unit
    private val stopReports: () -> Unit

    var screen by mutableStateOf(Screen.ADD)
        private set
    var url by mutableStateOf("")
        private set
    var metadata by mutableStateOf<YouTubeMetadata?>(null)
        private set
    var selected by mutableStateOf<YouTubeFormat?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    /** A lookup or engine change started on this screen. Downloads do not make the screen busy. */
    var busy by mutableStateOf(false)
        private set
    var cancelling by mutableStateOf(false)
        private set
    var queue by mutableStateOf(QueueState())
        private set
    /** The last job that ended while this screen was open. */
    var notice by mutableStateOf<String?>(null)
        private set
    /** History entries whose file is no longer readable. */
    var missing by mutableStateOf(emptySet<String>())
        private set
    var installedEngine by mutableStateOf<InstalledEngine?>(null)
        private set
    var availableUpdate by mutableStateOf<String?>(null)
        private set
    var engineMessage by mutableStateOf<String?>(null)
        private set

    init {
        refreshEngine()
        // The queue belongs to the process, not to this screen. Reflect it, including jobs that started or
        // finished while the screen was closed.
        stopReports = downloads.observeReports { notice = "${it.title}: ${it.message}" }
        stopObserving = downloads.observe(::show)
    }

    private fun show(state: QueueState) {
        queue = state
        if (state.history != checkedHistory) refreshFiles()
    }

    fun open(next: Screen) {
        screen = next
        if (next == Screen.HISTORY) refreshFiles()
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
            onMain { missing = gone }
        }
    }

    fun setVideoUrl(value: String) {
        if (busy) return
        url = value.take(2048)
        clearListing()
        message = null
    }

    fun fetch() {
        if (busy) return
        clearListing()
        busy = true
        engineMessage = null
        message = "Fetching video information…"
        val cancellation = CancellationSignal()
        fetchCancellation = cancellation
        engine.fetch(url, cancellation, onEngineFallback = { restored ->
            onMain {
                installedEngine = restored
                engineMessage = "The updated engine stopped working. Using yt-dlp ${restored.version}."
            }
        }) { outcome ->
            onMain {
                fetchCancellation = null
                finishWork()
                message = if (cancellation.isCanceled) "Fetch cancelled." else when (outcome) {
                    ListingResult.Cancelled -> "Fetch cancelled."
                    is ListingResult.Failed -> outcome.reason.message()
                    is ListingResult.Found -> showListing(outcome.listing)
                }
            }
        }
    }

    private fun showListing(found: YouTubeListing): String? {
        listing = found
        metadata = found.metadata
        selected = found.metadata.formats.firstOrNull()
        return if (selected == null) "This video has no formats supported by this build." else null
    }

    fun select(format: YouTubeFormat) {
        if (!busy && format in metadata?.formats.orEmpty()) selected = format
    }

    /** Call after the notification permission request, whatever its answer: progress also shows here. */
    fun add() {
        val available = listing ?: return
        val format = selected ?: return
        if (busy || !queue.ready) return
        val record = engine.record(available, format) ?: return
        runner.offer(record.id, available)
        when (downloads.add(record)) {
            AddResult.ADDED -> {
                url = ""
                clearListing()
                message = null
                notice = null
                screen = Screen.QUEUE
            }
            AddResult.DUPLICATE -> message = "This video and format is already in the queue."
            AddResult.FULL -> message = "The queue is full. Remove some entries first."
        }
    }

    fun cancelFetch() {
        // Update checks and engine restores are short and have nothing to cancel.
        val fetch = fetchCancellation ?: return
        if (cancelling) return
        cancelling = true
        message = "Cancelling…"
        fetch.cancel()
    }

    fun startQueue() = act { downloads.startQueue() }

    fun pause(id: String) = act { downloads.pause(id) }

    fun resume(id: String) = act { downloads.resume(id) }

    fun cancel(id: String) = act { downloads.cancel(id) }

    fun remove(id: String) = act { downloads.remove(id) }

    fun move(id: String, up: Boolean) = act { downloads.move(id, up) }

    fun removeHistory(id: String) = downloads.removeHistory(id)

    private fun act(action: () -> Unit) {
        notice = null
        action()
    }

    fun openFailed() {
        notice = "Android could not open this file. It may have been moved or deleted."
        refreshFiles()
    }

    fun checkForUpdate() {
        if (busy) return
        startEngineWork("Checking for an engine update…")
        engine.checkForUpdate { outcome ->
            onMain {
                finishWork()
                availableUpdate = (outcome as? UpdateCheck.Available)?.version
                engineMessage = when (outcome) {
                    is UpdateCheck.Available -> "yt-dlp ${outcome.version} is available."
                    UpdateCheck.UpToDate -> "The engine is up to date."
                    UpdateCheck.Failed -> "Could not check for updates. Check your connection and try again."
                }
            }
        }
    }

    fun installUpdate() {
        val version = availableUpdate ?: return
        if (busy || !beginEngineChange()) return
        startEngineWork("Downloading and checking yt-dlp $version…")
        val cancellation = CancellationSignal()
        fetchCancellation = cancellation
        engine.installUpdate(version, cancellation) { outcome ->
            endEngineChange()
            onMain {
                fetchCancellation = null
                finishWork()
                message = null
                engineMessage = when (outcome) {
                    is UpdateInstall.Installed -> {
                        installedEngine = outcome.engine
                        availableUpdate = null
                        "Updated to yt-dlp ${outcome.engine.version}."
                    }
                    is UpdateInstall.Failed -> outcome.message
                }
            }
        }
    }

    fun rollbackEngine() {
        if (busy || !beginEngineChange()) return
        startEngineWork("Restoring the earlier engine…")
        engine.rollbackEngine { restored ->
            endEngineChange()
            onMain {
                finishWork()
                installedEngine = restored
                availableUpdate = null
                engineMessage = "Using yt-dlp ${restored.version}."
            }
        }
    }

    private fun beginEngineChange(): Boolean {
        if (!downloads.beginEngineChange()) {
            engineMessage = "Wait for the running download, or pause it, before changing the engine."
            return false
        }
        // A listing belongs to the engine that produced it.
        clearListing()
        runner.forgetListings()
        return true
    }

    /** Runs even when this screen has closed, so the queue is never left held. */
    private fun endEngineChange() {
        main.post { downloads.endEngineChange() }
    }

    private fun startEngineWork(status: String) {
        busy = true
        message = null
        engineMessage = status
    }

    private fun refreshEngine() = engine.engineStatus { onMain { installedEngine = it } }

    override fun onCleared() {
        closed = true
        stopObserving()
        stopReports()
        files.shutdown()
        // Downloads continue in the foreground service; only a listing or update is abandoned.
        fetchCancellation?.cancel()
    }

    private fun clearListing() {
        listing = null
        metadata = null
        selected = null
    }

    private fun finishWork() {
        busy = false
        cancelling = false
    }

    private fun onMain(action: () -> Unit) {
        main.post { if (!closed) action() }
    }
}

private fun ListingFailure.message() = when (this) {
    ListingFailure.UNSUPPORTED_URL -> "Enter a link to a single YouTube video."
    ListingFailure.NETWORK -> "Could not reach YouTube securely. Check your connection and try again."
    ListingFailure.TIMEOUT -> "Fetching video information timed out."
    ListingFailure.UNREVIEWED_PLAYER ->
        "YouTube's player did not fit what this engine can run safely. Check for an engine update."
    ListingFailure.ACCESS -> "This video is not available here. Private, age-restricted and live videos are not supported."
    ListingFailure.WEBVIEW ->
        "Downwind needs an up-to-date Android System WebView. Update it, then try again."
    ListingFailure.RUNTIME -> "The isolated engine could not start or complete its work. Check available memory and retry."
    ListingFailure.EXTRACTION -> "Downwind could not read this video's information. An engine update may help."
}
