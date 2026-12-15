package me.ditom.downwind.download

internal enum class AddResult { ADDED, DUPLICATE, FULL }

/**
 * The queue over the journal: one record per entry, ordered by [DownloadRecord.order]. It changes records
 * that no job owns; the running job's record belongs to its [JobHandle]. Not thread-safe: use one thread.
 */
internal class DownloadQueue(
    val journal: DownloadJournal,
    private val publications: PublicationCheck,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    fun items(): List<DownloadRecord> = journal.entries().mapNotNull { it.second }
        .sortedWith(compareBy<DownloadRecord> { it.order }.thenBy { it.createdAtMillis }.thenBy { it.id })

    fun find(id: String) = journal.load(id)

    /**
     * Appends [record] as queued. The same video and format is not queued twice; a failed or cancelled
     * entry of it is replaced.
     */
    fun add(record: DownloadRecord): AddResult {
        val items = items()
        val same = items.filter { it.source == record.source && it.format == record.format }
        if (same.any { it.phase != JobPhase.FAILED && it.phase != JobPhase.CANCELLED }) return AddResult.DUPLICATE
        same.forEach { remove(it.id) }
        if (items.size - same.size >= LIMIT) return AddResult.FULL
        journal.save(record.copy(phase = JobPhase.QUEUED, reason = null, updatedAtMillis = nowMillis(),
            order = (items.maxOfOrNull { it.order } ?: 0) + 1))
        return AddResult.ADDED
    }

    /** Swaps [id] with its neighbour, passing over every running job in [activeIds]. */
    fun move(id: String, up: Boolean, activeIds: Set<String> = emptySet()) {
        val items = items().filter { it.id !in activeIds }
        val from = items.indexOfFirst { it.id == id }
        if (from < 0) return
        val to = from + if (up) -1 else 1
        val other = items.getOrNull(to) ?: return
        val record = items[from]
        // Equal positions, left by an interrupted swap, are separated here.
        val (first, second) = if (record.order == other.order) {
            if (up) other.order to other.order + 1 else other.order + 1 to other.order
        } else other.order to record.order
        journal.save(record.copy(order = first))
        journal.save(other.copy(order = second))
    }

    /** The job is about to run. */
    fun start(id: String): DownloadRecord? = change(id, JobPhase.QUEUED) { it.copy(phase = JobPhase.RUNNING, reason = null) }

    /** Keeps a waiting job from starting until it is resumed. */
    fun hold(id: String) = change(id, JobPhase.QUEUED) { it.copy(phase = JobPhase.PAUSED) }

    /** Resume or retry: a stopped job waits for its turn again. Failed and cancelled jobs start over. */
    fun requeue(id: String) = change(id, JobPhase.PAUSED, JobPhase.INTERRUPTED, JobPhase.FAILED, JobPhase.CANCELLED) {
        val ready = if (it.phase == JobPhase.FAILED || it.phase == JobPhase.CANCELLED) {
            journal.releaseData(removePublication(publications, it, journal.others(it)) ?: it)
        } else it
        ready.copy(phase = JobPhase.QUEUED, reason = null)
    }

    /** Cancels a job that is not running: its data is deleted and the entry stays until removed. */
    fun cancel(id: String) = change(id, JobPhase.QUEUED, JobPhase.RUNNING, JobPhase.PAUSED, JobPhase.INTERRUPTED,
        JobPhase.CANCELLING) {
        journal.releaseData(removePublication(publications, it, journal.others(it)) ?: it)
            .copy(phase = JobPhase.CANCELLED, reason = null)
    }

    /**
     * Records why a started job ended without transferring anything. Does nothing when the record is
     * already settled, for example removed.
     */
    fun settle(id: String, phase: JobPhase, reason: String?) =
        change(id, JobPhase.RUNNING) { it.copy(phase = phase, reason = reason) }

    /** Deletes the entry and its data. A saved file is never touched. The caller excludes the running job. */
    fun remove(id: String): Boolean {
        val record = journal.load(id) ?: return false
        removePublication(publications, record, journal.others(record))
        return journal.delete(id)
    }

    private fun change(id: String, vararg from: JobPhase, next: (DownloadRecord) -> DownloadRecord): DownloadRecord? {
        val record = journal.load(id)?.takeIf { it.phase in from } ?: return null
        return next(record).copy(updatedAtMillis = nowMillis()).also(journal::save)
    }

    companion object {
        const val LIMIT = 50
    }
}
