package me.ditom.downwind

import android.app.Application
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import me.ditom.downwind.background.BackgroundDownloads
import me.ditom.downwind.background.DownloadState
import me.ditom.downwind.background.SavedDownload
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.engine.InstalledEngine
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.engine.ListingResult
import me.ditom.downwind.engine.UpdateCheck
import me.ditom.downwind.engine.UpdateInstall
import me.ditom.downwind.engine.YouTubeEngine
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeListing
import me.ditom.downwind.engine.YouTubeMetadata

internal class DownwindDownloadViewModel(application: Application) : AndroidViewModel(application) {
    private val engine = YouTubeEngine.get(application)
    private val main = Handler(Looper.getMainLooper())
    private var closed = false
    private var listing: YouTubeListing? = null
    private var fetchCancellation: CancellationSignal? = null
    private var working = false
    private var downloading = false
    private var lastDownload: DownloadState? = null
    private val stopObserving: () -> Unit

    var url by mutableStateOf("")
        private set
    var metadata by mutableStateOf<YouTubeMetadata?>(null)
        private set
    var selected by mutableStateOf<YouTubeFormat?>(null)
        private set
    var saved by mutableStateOf<SavedDownload?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var update by mutableStateOf<DownloadUpdate?>(null)
        private set
    var canDownload by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var cancelling by mutableStateOf(false)
        private set
    var installedEngine by mutableStateOf<InstalledEngine?>(null)
        private set
    var availableUpdate by mutableStateOf<String?>(null)
        private set
    var engineMessage by mutableStateOf<String?>(null)
        private set

    init {
        engine.engineStatus { onMain { installedEngine = it } }
        // The download belongs to the process, not to this screen. Reflect it, including one that
        // started or finished while the screen was closed.
        stopObserving = BackgroundDownloads.observe(::showDownload)
    }

    fun checkForUpdate() {
        if (busy) return
        startEngineWork("Checking for an engine update…")
        engine.checkForUpdate { outcome ->
            onMain {
                finishOperation()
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
        if (busy) return
        startEngineWork("Downloading and checking yt-dlp $version…")
        // A listing belongs to the engine that produced it.
        clearListing()
        saved = null
        val cancellation = CancellationSignal()
        fetchCancellation = cancellation
        engine.installUpdate(version, cancellation) { outcome ->
            onMain {
                fetchCancellation = null
                finishOperation()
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
        if (busy) return
        startEngineWork("Restoring the earlier engine…")
        clearListing()
        engine.rollbackEngine { restored ->
            onMain {
                finishOperation()
                installedEngine = restored
                availableUpdate = null
                engineMessage = "Using yt-dlp ${restored.version}."
            }
        }
    }

    private fun startEngineWork(status: String) {
        setWorking(true)
        message = null
        engineMessage = status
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
        setWorking(true)
        engineMessage = null
        message = "Fetching video information…"
        val cancellation = CancellationSignal()
        fetchCancellation = cancellation
        engine.fetch(url, cancellation, onEngineFallback = { restored ->
            onMain {
                installedEngine = restored
                engineMessage = "The updated engine could not load. Using yt-dlp ${restored.version}."
            }
        }) { outcome ->
            onMain {
                fetchCancellation = null
                finishOperation()
                if (cancellation.isCanceled) {
                    message = "Fetch cancelled."
                    return@onMain
                }
                message = when (outcome) {
                    ListingResult.Cancelled -> "Fetch cancelled."
                    is ListingResult.Failed -> outcome.reason.message()
                    is ListingResult.Found -> {
                        listing = outcome.listing
                        metadata = outcome.listing.metadata
                        val formats = outcome.listing.metadata.formats
                        canDownload = formats.isNotEmpty()
                        selected = formats.firstOrNull()
                        if (formats.isEmpty()) "This video has no formats supported by this build." else null
                    }
                }
            }
        }
    }

    fun select(format: YouTubeFormat) {
        if (!busy && canDownload && format in metadata?.formats.orEmpty()) selected = format
    }

    /** Call after the notification permission request, whatever its answer: progress also shows here. */
    fun download() {
        val available = listing ?: return
        val format = selected ?: return
        if (busy) return
        val title = metadata?.title ?: "YouTube video"
        saved = null
        val start = BackgroundDownloads.start(getApplication(), title, format.mimeType) { onUpdate, onResult ->
            engine.download(available, format, onUpdate, onResult)
        }
        when (start) {
            is DownloadStart.Accepted -> {
                // The signed endpoints are scoped to one user-initiated attempt.
                listing = null
                canDownload = false
            }
            DownloadStart.Busy -> message = "Another download is running."
            DownloadStart.Unavailable -> message = "The downloader is unavailable. Reopen Downwind and try again."
        }
    }

    fun cancel() {
        if (downloading) {
            BackgroundDownloads.cancel()
            return
        }
        // Update checks and engine restores are short and have nothing to cancel.
        val fetch = fetchCancellation ?: return
        if (cancelling) return
        cancelling = true
        message = "Cancelling…"
        fetch.cancel()
    }

    fun openFailed() {
        message = "Android could not open this file. It is in Downloads/Downwind."
    }

    override fun onCleared() {
        closed = true
        stopObserving()
        // An active download continues in the foreground service; only a listing or update is abandoned.
        fetchCancellation?.cancel()
    }

    private fun clearListing() {
        listing = null
        metadata = null
        selected = null
        canDownload = false
    }

    private fun setWorking(value: Boolean) {
        working = value
        busy = working || downloading
    }

    private fun finishOperation() {
        setWorking(false)
        cancelling = false
    }

    private fun showDownload(state: DownloadState) {
        val previous = lastDownload
        lastDownload = state
        when (state) {
            DownloadState.Idle -> Unit
            is DownloadState.Running -> {
                downloading = true
                busy = true
                cancelling = state.cancelling
                update = state.update
                message = if (state.cancelling) "Cancelling…" else "Preparing download…"
            }
            is DownloadState.Finished -> {
                downloading = false
                busy = working
                cancelling = false
                update = null
                // Show a result once: when it arrives, or when this screen opens after it arrived.
                if (previous != state) {
                    message = state.message
                    saved = state.saved
                }
            }
        }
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
    ListingFailure.RUNTIME -> "The isolated engine could not start or complete its work. Check available memory and retry."
    ListingFailure.EXTRACTION -> "Downwind could not read this video's information. An engine update may help."
}
