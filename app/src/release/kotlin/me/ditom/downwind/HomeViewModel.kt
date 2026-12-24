package me.ditom.downwind

import android.app.Application
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import me.ditom.downwind.R
import me.ditom.downwind.background.Downloads
import me.ditom.downwind.download.AddResult
import me.ditom.downwind.download.HistoryEntry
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
import me.ditom.downwind.presentation.KeptVariants
import me.ditom.downwind.presentation.NoticeKind
import me.ditom.downwind.presentation.TimedNotice
import me.ditom.downwind.presentation.canRetryLookup
import me.ditom.downwind.presentation.choiceForKind
import me.ditom.downwind.presentation.lookedUp
import me.ditom.downwind.presentation.preferredChoice
import me.ditom.downwind.presentation.preferredVideoChoice
import me.ditom.downwind.presentation.redownloadChoice
import me.ditom.downwind.presentation.sourceLink

internal sealed interface Lookup {
    data object Idle : Lookup
    data object Loading : Lookup
    data class Ready(val listing: YouTubeListing) : Lookup
    /** [retryable] when checking the same link again can end differently. */
    data class Failed(val message: String, val retryable: Boolean) : Lookup
}

/**
 * The link being prepared. Only the link text is saved across process death: a listing holds signed media
 * addresses and stays in memory.
 */
internal class HomeViewModel(application: Application, private val saved: SavedStateHandle) :
    AndroidViewModel(application) {
    private val app = application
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
    /** The preferences as they were when this listing arrived; a later change never reselects. */
    var preferences = DownloadPreferences()
        private set
    /** The video choice the preferences made for this listing. Null for a Redownload. */
    var preselected by mutableStateOf<YouTubeFormat?>(null)
        private set
    /** Other variants picked in this listing: a curated list keeps showing them. */
    var kept by mutableStateOf(KeptVariants())
        private set
    /** "Show all available downloads". Lasts as long as the listing; the profile is untouched. */
    var showAll by mutableStateOf(false)
        private set
    /** Qualities whose "Other formats" are open. */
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
    /** An ordinary, passing notice (shown by the shell above the dock). Errors that matter stay on the screen instead. */
    var notice by mutableStateOf<TimedNotice?>(null)
        private set
    private var noticeSerial = 0L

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
            else -> message = link.problem(app, R.string.home_source_clipboard)
        }
    }

    /** A link shared by another app. It is only ever put up for review. */
    fun receive(link: SharedLink) {
        confirming = false
        offered = null
        if (link !is SharedLink.Accepted) {
            message = link.problem(app, R.string.home_source_shared)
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

    /** The saved format a Redownload started from, until its listing arrives. Kept with the link if Android ends the app. */
    private var redownloadFormat: String?
        get() = saved[REDOWNLOAD]
        set(value) {
            saved[REDOWNLOAD] = value
        }

    /** The History entry a Redownload started from, until the link is replaced. Kept like [redownloadFormat]. */
    private var redownloadEntry: String?
        get() = saved[REDOWNLOAD_ENTRY]
        set(value) {
            saved[REDOWNLOAD_ENTRY] = value
        }

    /**
     * Redownload from History: the link is rebuilt from the saved video ID (never a media address), checked through the
     * ordinary listing, and reviewed and confirmed as any other download. Returns false for an ID that cannot be trusted.
     */
    fun redownload(entry: HistoryEntry): Boolean {
        val link = sourceLink(entry.source) ?: return false
        replaceLink(link)
        redownloadFormat = entry.format
        redownloadEntry = entry.id
        fetch()
        return true
    }

    fun fetch() {
        if (lookup == Lookup.Loading || url.isBlank()) return
        discardListing()
        message = null
        notice = null
        lookup = Lookup.Loading
        val cancellation = CancellationSignal()
        val ticket = gate.start(cancellation::cancel)
        engine.fetch(url, cancellation, onEngineFallback = { restored ->
            main.post { message = app.getString(R.string.home_engine_fallback, restored.version) }
        }) { result ->
            main.post {
                // A refusal holds the queue even when this check was cancelled or replaced meanwhile.
                downloads.lookedUp(result)
                if (gate.admits(ticket)) show(result)
            }
        }
    }

    fun cancelFetch() {
        if (lookup != Lookup.Loading) return
        // The running lookup is cancelled and its ticket void: whatever it still reports is turned away.
        gate.supersede()
        lookup = Lookup.Idle
        notice = TimedNotice(app.getString(R.string.home_check_cancelled), NoticeKind.ORDINARY, ++noticeSerial)
    }

    /** The notice went by itself or was dismissed. A newer notice is left alone. */
    fun noticeEnded(serial: Long) {
        if (notice?.serial == serial) notice = null
    }

    private fun show(result: ListingResult) {
        lookup = when (result) {
            ListingResult.Cancelled -> Lookup.Idle
            is ListingResult.Failed -> {
                Lookup.Failed(result.reason.message(app), canRetryLookup(result.reason))
            }
            is ListingResult.Found -> {
                // Chosen once, when the listing arrives. A profile change never reselects.
                lastVideo = null
                lastAudio = null
                val formats = result.listing.metadata.formats
                val wanted = redownloadFormat
                redownloadFormat = null
                val original = wanted?.let { redownloadChoice(formats, it) }
                preferences = AppPreferences.get(app).downloads
                selected = (original ?: preferredChoice(formats, preferences))?.also { remember(formats, it) }
                preselected = if (wanted == null) preferredVideoChoice(formats, preferences) else null
                // Never swap the format silently: say that the saved one is not offered and that another is preselected.
                if (wanted != null && original == null) message = app.getString(R.string.home_redownload_changed)
                Lookup.Ready(result.listing)
            }
        }
    }

    private var lastVideo: YouTubeFormat? = null
    private var lastAudio: YouTubeFormat? = null

    private fun remember(formats: List<YouTubeFormat>, format: YouTubeFormat) {
        if (format.videoCodec == null) lastAudio = format else lastVideo = format
        kept = kept.afterSelecting(formats, format)
    }

    fun select(format: YouTubeFormat) {
        val listing = (lookup as? Lookup.Ready)?.listing ?: return
        if (format in listing.metadata.formats) {
            selected = format
            remember(listing.metadata.formats, format)
        }
    }

    /** The picker was switched to Audio only or to Video: the selection moves with it, so nothing stale stays shown. */
    fun selectKind(audio: Boolean) {
        val listing = (lookup as? Lookup.Ready)?.listing ?: return
        val remembered = if (audio) lastAudio else lastVideo
        val formats = listing.metadata.formats
        if (formats.none { (it.videoCodec == null) == audio }) return
        // Nothing eligible (every video marked unplayable, avoidance on) leaves the choice to the user.
        val choice = choiceForKind(formats, audio, remembered, preferences)
        selected = choice
        if (choice != null) kept = kept.afterSelecting(formats, choice)
    }

    fun toggleShowAll() {
        showAll = !showAll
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
                message = app.getString(R.string.home_wait_engine_change)
            } else {
                discardListing()
                message = app.getString(R.string.home_engine_changed)
            }
            return false
        }
        val record = engine.record(listing, format) ?: return false
        runner.offer(record.id, listing)
        return when (downloads.add(record, redownloadEntry)) {
            AddResult.ADDED -> {
                replaceLink("")
                true
            }
            AddResult.DUPLICATE -> {
                message = app.getString(R.string.home_duplicate)
                false
            }
            AddResult.FULL -> {
                message = app.getString(R.string.home_queue_full)
                false
            }
        }
    }

    private fun replaceLink(value: String) {
        redownloadFormat = null
        redownloadEntry = null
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
        preselected = null
        kept = KeptVariants()
        showAll = false
        expandedGroups = emptySet()
        confirming = false
    }

    override fun onCleared() {
        stopObserving()
        gate.supersede()
    }

    private companion object {
        const val URL = "url"
        const val REDOWNLOAD = "redownload"
        const val REDOWNLOAD_ENTRY = "redownloadEntry"
    }
}

private fun SharedLink.problem(app: Application, @StringRes source: Int): String {
    val name = app.getString(source)
    return when (this) {
        SharedLink.Empty -> app.getString(R.string.home_problem_empty, name)
        SharedLink.Several -> app.getString(R.string.home_problem_several, name)
        else -> app.getString(R.string.home_problem_unsupported, name)
    }
}

private fun ListingFailure.message(app: Application) = app.getString(
    when (this) {
        ListingFailure.UNSUPPORTED_URL -> R.string.fail_unsupported_url
        ListingFailure.NETWORK -> R.string.fail_network
        ListingFailure.TIMEOUT -> R.string.fail_timeout
        ListingFailure.UNREVIEWED_PLAYER -> R.string.fail_unreviewed_player
        ListingFailure.REFUSED -> R.string.fail_refused
        ListingFailure.ACCESS -> R.string.fail_access
        ListingFailure.WEBVIEW -> R.string.fail_webview
        ListingFailure.RUNTIME -> R.string.fail_runtime
        ListingFailure.EXTRACTION -> R.string.fail_extraction
    },
)
