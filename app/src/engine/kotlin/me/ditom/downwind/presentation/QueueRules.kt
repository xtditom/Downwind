package me.ditom.downwind.presentation

import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.JobPhase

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
