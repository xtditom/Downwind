package me.ditom.downwind.presentation

import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.QueueState

/** What a queue row can offer. The set per state is the one the queue has always had; only its layout changed. */
internal enum class QueueAction { PAUSE, RESUME, RETRY, CANCEL, REMOVE, UP, DOWN }

internal data class QueueActionState(val action: QueueAction, val enabled: Boolean = true)

/**
 * The actions of one queue row, in the order they are offered: the main one first (pause, resume or retry), then
 * cancel or remove, then the reorder pair. A running job offers pause and cancel, both unavailable once it is
 * already stopping, and cannot be moved. [movable] is whether there is anything to move past.
 */
internal fun queueActions(
    phase: JobPhase, running: Boolean, stopping: Boolean, movable: Boolean, first: Boolean, last: Boolean,
): List<QueueActionState> {
    if (running) return listOf(QueueActionState(QueueAction.PAUSE, !stopping), QueueActionState(QueueAction.CANCEL, !stopping))
    val main = when (phase) {
        JobPhase.QUEUED -> listOf(QueueAction.PAUSE, QueueAction.REMOVE)
        JobPhase.PAUSED, JobPhase.INTERRUPTED -> listOf(QueueAction.RESUME, QueueAction.CANCEL)
        JobPhase.FAILED, JobPhase.CANCELLED -> listOf(QueueAction.RETRY, QueueAction.REMOVE)
        else -> emptyList()
    }.map { QueueActionState(it) }
    val order = if (movable) listOf(QueueActionState(QueueAction.UP, !first), QueueActionState(QueueAction.DOWN, !last)) else emptyList()
    return main + order
}

/** The state shown on a row as an icon, a word and a colour. */
internal enum class QueueBadge {
    DOWNLOADING, WAITING, PAUSED, INTERRUPTED, FAILED, CANCELLED, STOPPING, PREPARING, CHECKING, MERGING, PROCESSING, SAVING,
}

/**
 * [stage] is the running job's current stage, when the engine has reported one: a job that is merging or saving is not
 * "downloading". [merging] is whether it has two streams to join; one stream is only processed.
 */
internal fun queueBadge(
    phase: JobPhase, running: Boolean, stopping: Boolean, stage: DownloadStage? = null, merging: Boolean = false,
): QueueBadge = when {
    running && stopping -> QueueBadge.STOPPING
    running -> when (stage) {
        null, DownloadStage.TRANSFERRING -> QueueBadge.DOWNLOADING
        DownloadStage.PREPARING -> QueueBadge.PREPARING
        DownloadStage.VALIDATING -> QueueBadge.CHECKING
        DownloadStage.PROCESSING -> if (merging) QueueBadge.MERGING else QueueBadge.PROCESSING
        DownloadStage.PUBLISHING -> QueueBadge.SAVING
    }
    phase == JobPhase.PUBLISHING -> QueueBadge.SAVING
    phase == JobPhase.QUEUED -> QueueBadge.WAITING
    phase == JobPhase.PAUSED -> QueueBadge.PAUSED
    phase == JobPhase.INTERRUPTED -> QueueBadge.INTERRUPTED
    phase == JobPhase.FAILED -> QueueBadge.FAILED
    phase == JobPhase.CANCELLED -> QueueBadge.CANCELLED
    else -> QueueBadge.STOPPING
}

/** The one sentence that says what the user can do next with a stopped job, if there is one. */
internal enum class NextStep { RESUME, FREE_SPACE_RESUME, FREE_SPACE_RETRY, READD_WITH_ANOTHER_FORMAT, RETRY_OR_REMOVE, RETRY_STARTS_AGAIN }

internal fun nextStep(phase: JobPhase, reason: String?): NextStep? {
    val storage = reason == "TRANSFER_STORAGE" || reason == "PROCESSING_STORAGE"
    return when (phase) {
        JobPhase.PAUSED -> NextStep.RESUME
        JobPhase.INTERRUPTED -> if (storage) NextStep.FREE_SPACE_RESUME else NextStep.RESUME
        JobPhase.FAILED -> when {
            reason == "FORMAT_UNAVAILABLE" -> NextStep.READD_WITH_ANOTHER_FORMAT
            storage -> NextStep.FREE_SPACE_RETRY
            else -> NextStep.RETRY_OR_REMOVE
        }
        JobPhase.CANCELLED -> NextStep.RETRY_STARTS_AGAIN
        else -> null
    }
}

/** What the Queue says about itself as a whole, above its rows. */
internal enum class QueueSummary { LOADING, ENGINE_CHANGING, APP_UPDATING, DOWNLOADING, DOWNLOADING_ON_HOLD, STOPPED, IDLE, EMPTY }

/**
 * The queue-wide state. "On hold" is a running job beside waiting ones that will not start by themselves, because a job
 * was paused or stopped the queue: the user must be able to see why nothing new starts, and that Start restarts it.
 */
internal fun queueSummary(queue: QueueState): QueueSummary = when {
    !queue.ready -> QueueSummary.LOADING
    queue.changingEngine -> QueueSummary.ENGINE_CHANGING
    queue.installingUpdate -> QueueSummary.APP_UPDATING
    queue.activeJobs.isNotEmpty() ->
        if (!queue.running && queue.waiting > 0) QueueSummary.DOWNLOADING_ON_HOLD else QueueSummary.DOWNLOADING
    queue.waiting > 0 -> QueueSummary.STOPPED
    queue.items.isNotEmpty() -> QueueSummary.IDLE
    else -> QueueSummary.EMPTY
}

/** Whether the Queue offers Start: jobs wait, and nothing will start them by itself. */
internal fun offersStart(queue: QueueState): Boolean =
    queue.ready && queue.waiting > 0 && (queue.activeJobs.isEmpty() || !queue.running)

/**
 * Whether pausing the running job [id] leaves another job running while waiting ones go on hold. The user is told
 * so once, in every profile.
 */
internal fun pauseHoldsWaitingJobs(queue: QueueState, id: String): Boolean {
    val job = queue.activeFor(id) ?: return false
    return job.stopping == null && queue.running && queue.waiting > 0 && queue.activeJobs.any { it.id != id }
}

/**
 * The job a notification action applies to: the one the action itself names, and only while it runs. An action never
 * falls back to "the running job", so a late tap on a finished job's notification does nothing, and with two jobs a tap
 * can only reach the job whose notification it was on.
 */
internal fun notificationTarget(jobId: String?, queue: QueueState): String? = jobId?.takeIf { queue.isActive(it) }

/** Whether a download added now waits for its turn instead of starting at once. */
internal fun addedJobWaits(queue: QueueState): Boolean = queue.waiting > 0 || queue.activeJobs.size >= queue.limit
