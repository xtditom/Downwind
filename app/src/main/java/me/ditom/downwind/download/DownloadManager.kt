package me.ditom.downwind.download

import java.io.IOException
import java.util.concurrent.Executor

/** Why the app stops the running job: only [CANCEL] gives up its data. */
internal enum class StopKind { PAUSE, CANCEL, INTERRUPT }

internal fun interface JobControl {
    fun stop(kind: StopKind)
}

internal sealed interface JobEnd {
    /** The runner wrote the job's final record, or its history entry. */
    data class Finished(val continueQueue: Boolean, val message: String, val saved: HistoryEntry? = null) : JobEnd

    /** Nothing was transferred. A [jobSpecific] failure says nothing about the next job. */
    data class NotStarted(val reason: String, val jobSpecific: Boolean) : JobEnd
}

/** Runs one job. Calls [onEnd] exactly once, possibly before returning; both callbacks may use any thread. */
internal fun interface JobRunner {
    fun run(record: DownloadRecord, onUpdate: (DownloadUpdate) -> Unit, onEnd: (JobEnd) -> Unit): JobControl
}

internal data class QueueItem(val record: DownloadRecord, val keptBytes: Long) {
    val totalBytes get() = record.streams.sumOf { it.bytes }
}

internal data class ActiveDownload(
    val id: String,
    val title: String,
    val update: DownloadUpdate? = null,
    val rate: Rate? = null,
    /** Set once a stop was requested and the job has not ended yet. */
    val stopping: StopKind? = null,
)

internal data class QueueState(
    /** False until the journal has been recovered; nothing can be changed before that. */
    val ready: Boolean = false,
    val items: List<QueueItem> = emptyList(),
    val active: ActiveDownload? = null,
    val history: List<HistoryEntry> = emptyList(),
    /** An engine change is in progress; no job starts until it ends. */
    val changingEngine: Boolean = false,
) {
    val waiting get() = items.count { it.record.phase == JobPhase.QUEUED }
}

internal data class JobReport(val id: String, val title: String, val message: String, val saved: HistoryEntry?)

/**
 * Process-wide owner of the queue. It runs one job at a time and starts the next when one ends in a way
 * that does not concern it. Queued jobs start only after the user asked: nothing starts by itself after a
 * process restart. Use from one thread, the one [post] runs on.
 */
internal class DownloadManager(
    private val queue: DownloadQueue,
    private val history: DownloadHistory,
    private val runner: JobRunner,
    private val post: (() -> Unit) -> Unit,
    private val nanoTime: () -> Long = System::nanoTime,
    /** Called when the manager goes from idle to running a job. */
    private val onActive: () -> Unit = {},
) {
    private val listeners = LinkedHashSet<(QueueState) -> Unit>()
    private val reportListeners = LinkedHashSet<(JobReport) -> Unit>()
    private var control: JobControl? = null
    private var run = 0
    private var rate = TransferRate(nanoTime)

    var state = QueueState()
        private set

    /** Calls [listener] now and on every change. Invoke the returned function to stop. */
    fun observe(listener: (QueueState) -> Unit): () -> Unit {
        listeners += listener
        listener(state)
        return { listeners -= listener }
    }

    /** [listener] is told once about each job that ends, before the state changes. */
    fun observeReports(listener: (JobReport) -> Unit): () -> Unit {
        reportListeners += listener
        return { reportListeners -= listener }
    }

    /** [recover] brings the journal up to date off this thread; the queue is usable afterwards. */
    fun load(io: Executor, recover: () -> Unit) = io.execute {
        try {
            recover()
        } finally {
            post {
                state = state.copy(ready = true)
                refresh()
            }
        }
    }

    /**
     * Queues [record]. It starts at once when nothing runs and no earlier job is waiting; a waiting queue
     * that was stopped stays stopped. [redownloadOf] is the History entry a Redownload started from.
     */
    fun add(record: DownloadRecord, redownloadOf: String? = null): AddResult {
        if (!state.ready) return AddResult.FULL
        val waiting = state.waiting > 0
        val result = guard(AddResult.FULL) { queue.add(record) }
        // Linked before the job can run. A link that cannot be written only means that the old entry stays.
        if (result == AddResult.ADDED && redownloadOf != null) {
            guard(false) { history.markRedownload(redownloadOf, record) }
        }
        if (result == AddResult.ADDED && !waiting) advance(record.id)
        refresh()
        return result
    }

    /** Runs the waiting jobs in order. */
    fun startQueue() {
        advance()
        refresh()
    }

    /** Pausing the running job also stops the queue. A waiting job is only held back. */
    fun pause(id: String) {
        if (!stopActive(id, StopKind.PAUSE)) change { queue.hold(id) }
    }

    fun cancel(id: String) {
        if (!stopActive(id, StopKind.CANCEL)) change { queue.cancel(id) }
    }

    /** Resume or retry. It runs now when nothing else does, otherwise in its turn. */
    fun resume(id: String) {
        if (state.active?.id == id) return
        change { queue.requeue(id) }
        advance(id)
        refresh()
    }

    fun remove(id: String) {
        if (state.active?.id != id) change { queue.remove(id) }
    }

    fun move(id: String, up: Boolean) = change { queue.move(id, up, state.active?.id) }

    /** Removes the entry only. The saved file stays. False when the entry could not be removed. */
    fun removeHistory(id: String, why: HistoryEvent = HistoryEvent.REMOVED) =
        change(false) { history.remove(id, why) }

    /** Keeps the entry but records that the user deleted its file in the app (for Redownload). False when not written. */
    fun markHistoryDeleted(id: String) = change(false) { history.markDeleted(id) }

    /** Removes every History record on [io]. [done] gets how many stayed, or -1 when clearing failed. */
    fun clearHistory(io: Executor, done: (Int) -> Unit) = io.execute {
        val left = runCatching { history.clear() }.getOrDefault(-1)
        post {
            refresh()
            done(left)
        }
    }

    /** Stops the running job without the user's request, for example at Android's time limit. */
    fun interrupt() {
        state.active?.let { stopActive(it.id, StopKind.INTERRUPT) }
    }

    /** An engine change excludes every job. False while one runs or another change is in progress. */
    fun beginEngineChange(): Boolean {
        if (state.active != null || state.changingEngine) return false
        publish(state.copy(changingEngine = true))
        return true
    }

    fun endEngineChange() = publish(state.copy(changingEngine = false))

    private fun stopActive(id: String, kind: StopKind): Boolean {
        val active = state.active?.takeIf { it.id == id } ?: return false
        if (active.stopping == null) {
            publish(state.copy(active = active.copy(stopping = kind, update = null, rate = null)))
            control?.stop(kind)
        }
        return true
    }

    /** [following] the job that just ended: the app is already marked active. */
    private fun advance(preferred: String? = null, following: Boolean = false) {
        if (!state.ready || state.active != null || state.changingEngine) return
        val record = guard(null) {
            val next = preferred?.let(queue::find)?.takeIf { it.phase == JobPhase.QUEUED }
                ?: queue.items().firstOrNull { it.phase == JobPhase.QUEUED }
            next?.let { queue.start(it.id) }
        } ?: return
        val token = ++run
        val progress = ProgressThrottle(nanoTime)
        rate = TransferRate(nanoTime)
        control = null
        state = state.copy(active = ActiveDownload(record.id, record.title))
        refresh()
        if (!following) onActive()
        val started = runner.run(
            record,
            { update -> if (progress.admits(update)) post { if (token == run) progressed(update) } },
            { end -> post { if (token == run) ended(record, end) } },
        )
        // A job that already ended must not replace the control of the one that followed it.
        if (token == run) control = started
    }

    private fun progressed(update: DownloadUpdate) {
        val active = state.active ?: return
        if (active.stopping == null) publish(state.copy(active = active.copy(update = update, rate = rate.sample(update))))
    }

    private fun ended(record: DownloadRecord, end: JobEnd) {
        val stopping = state.active?.stopping
        run++
        control = null
        val continueQueue: Boolean
        val message: String
        var saved: HistoryEntry? = null
        when (end) {
            is JobEnd.Finished -> {
                continueQueue = end.continueQueue
                message = end.message
                saved = end.saved
            }
            is JobEnd.NotStarted -> {
                continueQueue = stopping == StopKind.CANCEL || stopping == null && end.jobSpecific
                message = when (stopping) {
                    StopKind.CANCEL -> "Download cancelled."
                    StopKind.PAUSE -> "Download paused."
                    else -> notStartedMessage(end.reason)
                }
                guard(Unit) {
                    when (stopping) {
                        StopKind.CANCEL -> queue.cancel(record.id)
                        StopKind.PAUSE -> queue.settle(record.id, JobPhase.PAUSED, null)
                        StopKind.INTERRUPT -> queue.settle(record.id, JobPhase.INTERRUPTED, "STOPPED")
                        // A job-specific failure with nothing kept has nothing to resume.
                        null -> queue.settle(record.id,
                            if (end.jobSpecific && queue.journal.keptBytes(record) == 0L) JobPhase.FAILED
                            else JobPhase.INTERRUPTED, end.reason)
                    }
                }
            }
        }
        val report = JobReport(record.id, record.title, message, saved)
        reportListeners.toList().forEach { it(report) }
        state = state.copy(active = null)
        if (continueQueue) advance(following = true)
        refresh()
    }

    private fun change(action: () -> Unit) = change(Unit, action)

    private fun <T> change(refused: T, action: () -> T): T {
        if (!state.ready) return refused
        val result = guard(refused, action)
        refresh()
        return result
    }

    /** A failed write leaves the earlier record in place; the queue shows what is on disk. */
    private fun <T> guard(fallback: T, action: () -> T): T = try {
        action()
    } catch (_: IOException) {
        fallback
    }

    private fun refresh() {
        if (!state.ready) return publish(state)
        publish(state.copy(
            items = queue.items().map { QueueItem(it, queue.journal.keptBytes(it)) },
            history = history.list(),
        ))
    }

    private fun publish(next: QueueState) {
        state = next
        listeners.toList().forEach { it(next) }
    }

    /**
     * A large file reports progress thousands of times. Changes of stage or stream and a finished count
     * always pass; other updates at most ten a second. Used from the job's thread only.
     */
    private class ProgressThrottle(private val nanoTime: () -> Long) {
        private var stage: DownloadStage? = null
        private var stream: Any? = null
        private var postedAt = 0L

        fun admits(update: DownloadUpdate): Boolean {
            val now = nanoTime()
            val complete = update.progress?.let { it.downloadedBytes == it.totalBytes } == true
            if (update.stage == stage && update.stream == stream && !complete && now - postedAt < 100_000_000) {
                return false
            }
            stage = update.stage
            stream = update.stream
            postedAt = now
            return true
        }
    }
}

/** Why a job could not start transferring, from [JobEnd.NotStarted.reason] or a record's reason. */
internal fun notStartedMessage(reason: String) = when (reason) {
    "LISTING_NETWORK" -> "Could not reach YouTube securely. Check your connection."
    "LISTING_TIMEOUT" -> "Fetching video information timed out."
    "LISTING_ACCESS" -> "This video is not available here."
    "LISTING_WEBVIEW" -> "Update Android System WebView, then try again."
    "LISTING_RUNTIME" -> "The engine could not start. Check available memory."
    "LISTING_UNREVIEWED_PLAYER", "LISTING_EXTRACTION", "LISTING_UNSUPPORTED_URL" ->
        "Downwind could not read this video's information. An engine update may help."
    "FORMAT_UNAVAILABLE" -> "YouTube no longer offers this format for the video."
    else -> "The download could not start."
}
