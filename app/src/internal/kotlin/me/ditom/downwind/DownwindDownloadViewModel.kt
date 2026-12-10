package me.ditom.downwind

import android.app.Application
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import me.ditom.downwind.download.DownloadJob
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.engine.ListingResult
import me.ditom.downwind.engine.YouTubeEngine
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeListing
import me.ditom.downwind.engine.YouTubeMetadata
import me.ditom.downwind.media.MediaPostprocessFailure
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.transfer.TransferFailure

internal data class SavedDownload(val uri: Uri, val mimeType: String)

internal class DownwindDownloadViewModel(application: Application) : AndroidViewModel(application) {
    private val engine = YouTubeEngine.get(application)
    private val main = Handler(Looper.getMainLooper())
    private var closed = false
    private var listing: YouTubeListing? = null
    private var fetchCancellation: CancellationSignal? = null
    private var job: DownloadJob? = null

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
        message = "Fetching video information…"
        val cancellation = CancellationSignal()
        fetchCancellation = cancellation
        engine.fetch(url.trim(), cancellation) { outcome ->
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

    fun download() {
        val available = listing ?: return
        val format = selected ?: return
        if (busy) return
        busy = true
        message = "Preparing download…"
        saved = null
        when (val start = engine.download(available, format, onUpdate = { event ->
            onMain { if (!cancelling) update = event }
        }, onResult = { result ->
            onMain { showResult(result, format) }
        })) {
            is DownloadStart.Accepted -> {
                job = start.job
                // The signed endpoints are scoped to one user-initiated attempt.
                listing = null
                canDownload = false
            }
            DownloadStart.Busy -> {
                finishOperation()
                message = "Another download is running."
            }
            DownloadStart.Unavailable -> {
                finishOperation()
                message = "The downloader is unavailable. Reopen Downwind and try again."
            }
        }
    }

    fun cancel() {
        if (!busy || cancelling) return
        cancelling = true
        message = "Cancelling…"
        update = null
        fetchCancellation?.cancel()
        job?.cancel()
    }

    fun openFailed() {
        message = "Android could not open this file. It is in Downloads/Downwind."
    }

    override fun onCleared() {
        closed = true
        fetchCancellation?.cancel()
        job?.cancel()
    }

    private fun clearListing() {
        listing = null
        metadata = null
        selected = null
        canDownload = false
    }

    private fun finishOperation() {
        busy = false
        update = null
        cancelling = false
    }

    private fun onMain(action: () -> Unit) {
        main.post { if (!closed) action() }
    }

    private fun showResult(result: DownloadResult, format: YouTubeFormat) {
        job = null
        finishOperation()
        message = when (val outcome = result.outcome) {
            is DownloadOutcome.Saved -> {
                saved = SavedDownload(outcome.publication.uri, outcome.publication.mimeType)
                "Saved ${outcome.publication.displayName} to Downloads/Downwind."
            }
            is DownloadOutcome.SavedWithoutMetadata -> {
                saved = SavedDownload(outcome.publication.uri, format.mimeType)
                "Saved to Downloads/Downwind."
            }
            is DownloadOutcome.Cancelled -> {
                if (outcome.pendingCleanupUnconfirmed == null) "Download cancelled."
                else "Download cancelled. Android could not confirm removal of the pending file."
            }
            is DownloadOutcome.TransferFailed -> outcome.reason.message()
            is DownloadOutcome.PostprocessingFailed -> when (outcome.failure.reason) {
                MediaPostprocessFailure.DEADLINE -> "Media processing timed out."
                MediaPostprocessFailure.STORAGE -> "Media processing could not write its temporary file. Check available storage."
                else -> "FFmpeg could not prepare a playable file."
            }
            is DownloadOutcome.PublicationFailed -> when {
                outcome.failure.cleanupUnconfirmed != null -> "Saving failed. Android could not confirm removal of the pending file."
                outcome.failure.reason == PublicationFailure.DEADLINE -> "Saving to Downloads timed out."
                else -> "Could not save to Downloads. Check available storage."
            }
        }.let { if (result.stagingCleanupFailed) "$it Temporary file cleanup could not be confirmed." else it }
    }
}

private fun ListingFailure.message() = when (this) {
    ListingFailure.UNSUPPORTED_URL -> "Enter the approved YouTube watch URL for this build."
    ListingFailure.NETWORK -> "Could not reach YouTube securely. Check your connection and try again."
    ListingFailure.TIMEOUT -> "Fetching video information timed out."
    ListingFailure.UNREVIEWED_PLAYER -> "This YouTube player revision or challenge is outside the reviewed profile."
    ListingFailure.ACCESS -> "YouTube did not allow access to this video."
    ListingFailure.RUNTIME -> "The isolated engine could not start or complete its work. Check available memory and retry."
    ListingFailure.EXTRACTION -> "Downwind could not read this video's information."
}

private fun TransferFailure.message() = when (this) {
    TransferFailure.DEADLINE -> "The transfer timed out. Fetch video information again to retry."
    TransferFailure.TLS, TransferFailure.INTERRUPTED -> "The media connection failed. Check your connection and fetch video information again."
    TransferFailure.STORAGE -> "Could not write a temporary file. Check available storage."
    TransferFailure.INVALID_MEDIA, TransferFailure.ARTIFACT_MISMATCH -> "The received media failed validation. Fetch video information again to retry."
    TransferFailure.SIZE_LIMIT, TransferFailure.POLICY_DENIED -> "This media source is outside the download limits for this build."
    TransferFailure.UNEXPECTED_RESPONSE -> "YouTube returned an unexpected media response. Fetch video information again to retry."
    else -> "The download could not finish. Fetch video information again to retry."
}
