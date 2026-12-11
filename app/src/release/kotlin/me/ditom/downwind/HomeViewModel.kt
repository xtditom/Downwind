package me.ditom.downwind

import android.app.Application
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import me.ditom.downwind.background.Downloads
import me.ditom.downwind.download.AddResult
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.engine.ListingResult
import me.ditom.downwind.engine.LookupGate
import me.ditom.downwind.engine.ShareArrival
import me.ditom.downwind.engine.SharedLink
import me.ditom.downwind.engine.YouTubeEngine
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeListing
import me.ditom.downwind.engine.shareArrival
import me.ditom.downwind.presentation.defaultChoice

internal sealed interface Lookup {
    data object Idle : Lookup
    data object Loading : Lookup
    data class Ready(val listing: YouTubeListing) : Lookup
    data class Failed(val message: String) : Lookup
}

/**
 * The link being prepared. Only the link text is saved across process death: a listing holds signed media
 * addresses and stays in memory.
 */
internal class HomeViewModel(application: Application, private val saved: SavedStateHandle) :
    AndroidViewModel(application) {
    private val engine = YouTubeEngine.get(application)
    private val downloads = Downloads.manager(application)
    private val runner = Downloads.runner(application)
    private val main = Handler(Looper.getMainLooper())
    private val gate = LookupGate()
    private val stopObserving: () -> Unit

    var url by mutableStateOf(saved.get<String>(URL).orEmpty())
        private set
    var lookup by mutableStateOf<Lookup>(Lookup.Idle)
        private set
    var selected by mutableStateOf<YouTubeFormat?>(null)
        private set
    /** Simple's "More options for this download". Lasts as long as the listing; the profile is untouched. */
    var temporaryAdvanced by mutableStateOf(false)
        private set
    /** Quality groups whose other formats are shown. */
    var expandedGroups by mutableStateOf(emptySet<String>())
        private set
    /** Something that happened to the link or the last request, until the next action. */
    var message by mutableStateOf<String?>(null)
        private set
    /** True while the user is asked to confirm the selected download. */
    var confirming by mutableStateOf(false)
        private set
    /** A shared link waiting for the user to allow it to replace the current one. */
    var offered by mutableStateOf<SharedLink.Accepted?>(null)
        private set
    var queue by mutableStateOf(QueueState())
        private set

    init {
        stopObserving = downloads.observe { queue = it }
    }

    fun editUrl(value: String) {
        replaceLink(value.take(2048))
    }

    fun clear() {
        replaceLink("")
    }

    /** [text] is what the clipboard held when the user pressed Paste. */
    fun paste(text: CharSequence?) {
        when (val link = SharedLink.parse(text)) {
            is SharedLink.Accepted -> replaceLink(link.url)
            else -> message = link.problem("The clipboard")
        }
    }

    /** A link shared by another app. It is only ever put up for review. */
    fun receive(link: SharedLink) {
        confirming = false
        offered = null
        if (link !is SharedLink.Accepted) {
            message = link.problem("The shared content")
            return
        }
        when (shareArrival(url, link.videoId)) {
            ShareArrival.FILL -> replaceLink(link.url)
            ShareArrival.KEEP -> message = null
            ShareArrival.ASK -> offered = link
        }
    }

    fun acceptOffer() {
        offered?.let { replaceLink(it.url) }
    }

    fun declineOffer() {
        offered = null
    }

    fun fetch() {
        if (lookup == Lookup.Loading || url.isBlank()) return
        discardListing()
        message = null
        lookup = Lookup.Loading
        val cancellation = CancellationSignal()
        val ticket = gate.start(cancellation::cancel)
        engine.fetch(url, cancellation, onEngineFallback = { restored ->
            main.post { message = "The updated engine stopped working. Using yt-dlp ${restored.version}." }
        }) { result ->
            main.post { if (gate.admits(ticket)) show(result) }
        }
    }

    fun cancelFetch() {
        if (lookup != Lookup.Loading) return
        gate.supersede()
        lookup = Lookup.Idle
        message = "Fetch cancelled."
    }

    private fun show(result: ListingResult) {
        lookup = when (result) {
            ListingResult.Cancelled -> Lookup.Idle
            is ListingResult.Failed -> Lookup.Failed(result.reason.message())
            is ListingResult.Found -> {
                // Chosen once, when the listing arrives. A profile change never reselects.
                selected = defaultChoice(result.listing.metadata.formats)
                Lookup.Ready(result.listing)
            }
        }
    }

    fun select(format: YouTubeFormat) {
        val listing = (lookup as? Lookup.Ready)?.listing ?: return
        if (format in listing.metadata.formats) selected = format
    }

    fun toggleTemporaryAdvanced() {
        temporaryAdvanced = !temporaryAdvanced
    }

    fun toggleGroup(key: String) {
        expandedGroups = if (key in expandedGroups) expandedGroups - key else expandedGroups + key
    }

    fun requestConfirmation() {
        if (lookup is Lookup.Ready && selected != null && queue.ready) {
            message = null
            confirming = true
        }
    }

    fun dismissConfirmation() {
        confirming = false
    }

    /** Ends the confirmation. False when there is none, so a second tap does nothing. */
    fun confirm(): Boolean = confirming.also { confirming = false }

    /** Call after the notification permission request, whatever its answer. True when the job was queued. */
    fun add(): Boolean {
        val listing = (lookup as? Lookup.Ready)?.listing ?: return false
        val format = selected ?: return false
        val state = downloads.state
        if (!state.ready) return false
        if (!engine.generation.admits(listing.generation, state.changingEngine)) {
            if (state.changingEngine) {
                message = "Wait for the engine change to finish."
            } else {
                discardListing()
                message = "The engine changed. Fetch the video information again."
            }
            return false
        }
        val record = engine.record(listing, format) ?: return false
        runner.offer(record.id, listing)
        return when (downloads.add(record)) {
            AddResult.ADDED -> {
                replaceLink("")
                true
            }
            AddResult.DUPLICATE -> {
                message = "This video and format is already in the queue."
                false
            }
            AddResult.FULL -> {
                message = "The queue is full. Remove some entries first."
                false
            }
        }
    }

    private fun replaceLink(value: String) {
        url = value
        saved[URL] = value
        discardListing()
        offered = null
        message = null
    }

    /** Also turns away the result of a lookup that is still running. */
    private fun discardListing() {
        gate.supersede()
        lookup = Lookup.Idle
        selected = null
        temporaryAdvanced = false
        expandedGroups = emptySet()
        confirming = false
    }

    override fun onCleared() {
        stopObserving()
        gate.supersede()
    }

    private companion object {
        const val URL = "url"
    }
}

private fun SharedLink.problem(source: String) = when (this) {
    SharedLink.Empty -> "$source did not contain any text."
    SharedLink.Several -> "$source has links to several videos. Use one link."
    else -> "$source did not contain a supported YouTube video link."
}

private fun ListingFailure.message() = when (this) {
    ListingFailure.UNSUPPORTED_URL -> "Enter a link to a single YouTube video."
    ListingFailure.NETWORK -> "Could not reach YouTube securely. Check your connection and try again."
    ListingFailure.TIMEOUT -> "Fetching video information timed out."
    ListingFailure.UNREVIEWED_PLAYER ->
        "YouTube's player did not fit what this engine can run safely. Check for an engine update in Settings."
    ListingFailure.ACCESS -> "This video is not available here. Private, age-restricted and live videos are not supported."
    ListingFailure.WEBVIEW ->
        "Downwind needs an up-to-date Android System WebView. Update it, then try again."
    ListingFailure.RUNTIME -> "The isolated engine could not start or complete its work. Check available memory and retry."
    ListingFailure.EXTRACTION ->
        "Downwind could not read this video's information. An engine update in Settings may help."
}
