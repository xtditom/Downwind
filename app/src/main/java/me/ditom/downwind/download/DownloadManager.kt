package me.ditom.downwind.download

import java.io.IOException
import java.util.concurrent.Executor

/**
 * The most downloads that may run at once, and the highest value of the "Downloads at the same time" preference.
 * One less than DNS_SLOTS in downwind_https.py; a JVM test compares them.
 */
internal const val MAX_CONCURRENT_JOBS = 2

/** The reason of a job whose lookup YouTube turned away. Nothing more may start after it until the user says so. */
internal const val REFUSED_REASON = "LISTING_REFUSED"

/** Why the app stops a running job: only [CANCEL] gives up its data. */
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
    /** Every running job, in the order they started. At most [limit]. */
    val activeJobs: List<ActiveDownload> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    /** An engine change is in progress; no job starts until it ends. */
    val changingEngine: Boolean = false,
    /** An app update is being installed; no job starts until its install session is over. */
    val installingUpdate: Boolean = false,
    /** How many jobs may run at once now (the preference, 1 or [MAX_CONCURRENT_JOBS]). */
    val limit: Int = 1,
    /**
     * Whether waiting jobs start when a slot is free. Start, Resume and adding to a queue with nothing waiting set it;
     * a pause, a refusal by YouTube, or another failure that would stop the next job too clears it. Jobs already
     * running are not affected.
     */
    val running: Boolean = false,
) {
    val waiting get() = items.count { it.record.phase == JobPhase.QUEUED }

    /** The job that has run longest: the one the Home strip and the foreground notification show. Null when none runs. */
    val active: ActiveDownload? get() = activeJobs.firstOrNull()

    fun activeFor(id: String): ActiveDownload? = activeJobs.firstOrNull { it.id == id }

    fun isActive(id: String) = activeJobs.any { it.id == id }
}

internal data class JobReport(val id: String, val title: String, val message: String, val saved: HistoryEntry?)

/**
 * Process-wide owner of the queue. It runs up to [QueueState.limit] jobs at once (one by default) and starts the next
 * waiting job when one ends in a way that does not concern it. Queued jobs start only after the user asked: nothing
 * starts by itself after a process restart. Use from one thread, the one [post] runs on.
 */
internal class DownloadManager(
    private val queue: DownloadQueue,
    private val history: DownloadHistory,
    private val runner: JobRunner,
    private val post: (() -> Unit) -> Unit,
    private val nanoTime: () -> Long = System::nanoTime,
    /** Called when the manager goes from idle to running a job. */
    private val onActive: () -> Unit = {},
    limit: Int = 1,
    /** An install session outlived the process that made it, so the queue starts held. */
    installingUpdate: Boolean = false,
) {
    private class Slot(val token: Int, val record: DownloadRecord, val rate: TransferRate) {
        var control: JobControl? = null
    }

    private val listeners = LinkedHashSet<(QueueState) -> Unit>()
    private val reportListeners = LinkedHashSet<(JobReport) -> Unit>()

    // One per running job. A callback of a job that already ended finds no slot, or another job's token, and is ignored.
    private val slots = LinkedHashMap<String, Slot>()
    private var tokens = 0

    // Read by job threads to scale the progress throttle.
    @Volatile
    private var runningCount = 0

    var state = QueueState(limit = limit.coerceIn(1, MAX_CONCURRENT_JOBS), installingUpdate = installingUpdate)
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
     * Queues [record]. It starts at once when a slot is free and no earlier job is waiting; a waiting queue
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
        if (result == AddResult.ADDED && !waiting) {
            setRunning(true)
            fill(record.id)
        }
        refresh()
        return result
    }

    /** Runs the waiting jobs in order, as many at once as the limit allows. */
    fun startQueue() {
        setRunning(true)
        fill()
        refresh()
    }

    /** Stops waiting jobs from starting until the user starts or resumes the queue. Running jobs carry on. */
    fun hold() {
        if (state.running) publish(state.copy(running = false))
    }

    /**
     * Pausing a running job also stops the queue:the others keep running, but no waiting job starts until the queue
     * is started again. A waiting job is only held back.
     */
    fun pause(id: String) {
        if (!stopActive(id, StopKind.PAUSE)) change { queue.hold(id) }
    }

    fun cancel(id: String) {
        if (!stopActive(id, StopKind.CANCEL)) change { queue.cancel(id) }
    }

    /** Resume or retry. It runs now when a slot is free, otherwise in its turn. It starts the queue again. */
    fun resume(id: String) {
        if (state.isActive(id)) return
        change { queue.requeue(id) }
        setRunning(true)
        fill(id)
        refresh()
    }

    fun remove(id: String) {
        if (!state.isActive(id)) change { queue.remove(id) }
    }

    fun move(id: String, up: Boolean) = change { queue.move(id, up, state.activeJobs.mapTo(HashSet()) { it.id }) }

    /**
     * Changes how many jobs may run at once. A higher limit starts waiting jobs at once if the queue is running; a
     * lower one stops nothing, and no job starts until fewer than the new limit are running.
     */
    fun setLimit(value: Int) {
        val next = value.coerceIn(1, MAX_CONCURRENT_JOBS)
        if (next == state.limit) return
        publish(state.copy(limit = next))
        if (state.running) fill()
        refresh()
    }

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

    /** Stops every running job without the user's request, for example at Android's time limit. */
    fun interrupt() {
        state.activeJobs.map { it.id }.forEach { stopActive(it, StopKind.INTERRUPT) }
    }

    /** An engine change excludes every job. False while one runs or another change is in progress. */
    fun beginEngineChange(): Boolean {
        if (state.activeJobs.isNotEmpty() || state.changingEngine || state.installingUpdate) return false
        publish(state.copy(changingEngine = true))
        return true
    }

    fun endEngineChange() = publish(state.copy(changingEngine = false))

    /** Installing the app update ends the process, so it waits for running jobs and engine changes. */
    fun holdForUpdate(): Boolean {
        if (state.activeJobs.isNotEmpty() || state.changingEngine || state.installingUpdate) return false
        publish(state.copy(installingUpdate = true))
        return true
    }

    /**
     * Call only with evidence that the install session is over. Nothing starts by itself afterwards: waiting jobs
     * wait for the user to start the queue.
     */
    fun releaseUpdateHold() {
        if (state.installingUpdate) publish(state.copy(installingUpdate = false, running = false))
    }

    private fun stopActive(id: String, kind: StopKind): Boolean {
        val active = state.activeFor(id) ?: return false
        if (active.stopping == null) {
            publish(state.copy(activeJobs = state.activeJobs.map {
                if (it.id == id) it.copy(stopping = kind, update = null, rate = null) else it
            }))
            slots[id]?.control?.stop(kind)
        }
        return true
    }

    private fun setRunning(value: Boolean) {
        if (state.running != value) state = state.copy(running = value)
    }

    /**
     * Starts waiting jobs while a slot is free, [preferred] first. [following] the job that just ended: the app is
     * already marked active. A waiting job whose file name a running job also uses is skipped; the queue never admits
     * two of them, so this is a second line against two jobs publishing under one name.
     */
    private fun fill(preferred: String? = null, following: Boolean = false) {
        var first = preferred
        while (state.ready && !state.changingEngine && !state.installingUpdate && slots.size < state.limit) {
            val record = guard(null) {
                val busyNames = slots.values.mapTo(HashSet()) { it.record.displayName }
                val waiting = queue.items().filter { it.phase == JobPhase.QUEUED && it.displayName !in busyNames }
                val next = first?.let { id -> waiting.firstOrNull { it.id == id } } ?: waiting.firstOrNull()
                next?.let { queue.start(it.id) }
            } ?: break
            first = null
            launch(record, following)
        }
    }

    private fun launch(record: DownloadRecord, following: Boolean) {
        val token = ++tokens
        val progress = ProgressThrottle(nanoTime) { runningCount }
        val wasIdle = slots.isEmpty()
        slots[record.id] = Slot(token, record, TransferRate(nanoTime))
        runningCount = slots.size
        state = state.copy(activeJobs = state.activeJobs + ActiveDownload(record.id, record.title))
        refresh()
        if (wasIdle && !following) onActive()
        val started = runner.run(
            record,
            { update ->
                if (progress.admits(update)) post { if (slots[record.id]?.token == token) progressed(record.id, update) }
            },
            { end -> post { if (slots[record.id]?.token == token) ended(record, end) } },
        )
        // A job that already ended must not give its control to the one that followed it.
        slots[record.id]?.takeIf { it.token == token }?.control = started
    }

    private fun progressed(id: String, update: DownloadUpdate) {
        val active = state.activeFor(id) ?: return
        val slot = slots[id] ?: return
        if (active.stopping == null) {
            val rate = slot.rate.sample(update)
            publish(state.copy(activeJobs = state.activeJobs.map {
                if (it.id == id) it.copy(update = update, rate = rate) else it
            }))
        }
    }

    private fun ended(record: DownloadRecord, end: JobEnd) {
        val stopping = state.activeFor(record.id)?.stopping
        slots.remove(record.id)
        runningCount = slots.size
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
                // A refusal holds the queue whatever else was happening to the job.
                continueQueue = end.reason != REFUSED_REASON &&
                    (stopping == StopKind.CANCEL || stopping == null && end.jobSpecific)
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
        state = state.copy(activeJobs = state.activeJobs.filter { it.id != record.id })
        // Jobs that still run carry on; what stops here is only the starting of waiting ones.
        if (!continueQueue) setRunning(false)
        else if (state.running) fill(following = true)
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
     * always pass; other updates at most ten a second in all (so each of several jobs gets a share). Used from the
     * job's thread only.
     */
    private class ProgressThrottle(private val nanoTime: () -> Long, private val concurrent: () -> Int) {
        private var stage: DownloadStage? = null
        private var stream: Any? = null
        private var postedAt = 0L

        fun admits(update: DownloadUpdate): Boolean {
            val now = nanoTime()
            val complete = update.progress?.let { it.downloadedBytes == it.totalBytes } == true
            val interval = 100_000_000L * concurrent().coerceAtLeast(1)
            if (update.stage == stage && update.stream == stream && !complete && now - postedAt < interval) {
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
    "LISTING_ACCESS" -> "YouTube says this video is not available."
    REFUSED_REASON -> "YouTube refused the request. Wait a few minutes before resuming."
    "LISTING_WEBVIEW" -> "Update Android System WebView, then try again."
    "LISTING_RUNTIME" -> "The engine could not start. Check available memory."
    "LISTING_UNREVIEWED_PLAYER", "LISTING_EXTRACTION", "LISTING_UNSUPPORTED_URL" ->
        "Downwind could not read this video's information. An engine update may help."
    "FORMAT_UNAVAILABLE" -> "YouTube no longer offers this format for the video."
    else -> "The download could not start."
}
