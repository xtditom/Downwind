package me.ditom.downwind.background

import android.content.Context
import android.text.format.Formatter
import me.ditom.downwind.R
import me.ditom.downwind.download.ActiveDownload
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.download.notStartedMessage
import me.ditom.downwind.media.MediaPostprocessFailure
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferRole
import java.text.NumberFormat

/** One status line and an optional determinate fraction, shared by the screen and the notification. */
internal data class ProgressText(val text: String, val fraction: Float?)

/**
 * The running job's progress and time left while it downloads. [detailed] counts in bytes and adds the speed; without it
 * the progress is a percentage.
 */
internal fun ActiveDownload.describe(context: Context, detailed: Boolean = true): ProgressText {
    val progress = update?.describe(context, detailed)
        ?: ProgressText(context.getString(R.string.progress_preparing), null)
    val speed = rate?.bytesPerSecond ?: return progress
    val left = rate.remainingSeconds?.let { " · ${duration(it)} left" }.orEmpty()
    val pace = if (detailed) " · ${Formatter.formatShortFileSize(context, speed)}/s" else ""
    return progress.copy(text = "${progress.text}$pace$left")
}

internal fun duration(seconds: Long) = when {
    seconds >= 3600 -> "${seconds / 3600} h ${seconds / 60 % 60} min"
    seconds >= 60 -> "${(seconds + 30) / 60} min"
    else -> "${maxOf(seconds, 1)} s"
}

internal fun DownloadUpdate.describe(context: Context, detailed: Boolean = true): ProgressText {
    val label = when (stage) {
        DownloadStage.PREPARING -> context.getString(R.string.progress_preparing)
        DownloadStage.TRANSFERRING -> context.getString(
            when (stream) {
                TransferRole.VIDEO_ONLY -> R.string.progress_video
                TransferRole.AUDIO_ONLY -> R.string.progress_audio
                else -> R.string.progress_downloading
            },
        )
        DownloadStage.VALIDATING -> context.getString(R.string.progress_checking)
        DownloadStage.PROCESSING -> context.getString(R.string.progress_processing)
        DownloadStage.PUBLISHING -> context.getString(R.string.progress_saving)
    }
    val bytes = progress
    val counted = if (detailed && bytes != null && stage == DownloadStage.TRANSFERRING) {
        val received = Formatter.formatShortFileSize(context, bytes.downloadedBytes)
        bytes.totalBytes?.let { "$received / ${Formatter.formatShortFileSize(context, it)}" } ?: received
    } else null
    val fraction = when (stage) {
        DownloadStage.TRANSFERRING, DownloadStage.PUBLISHING ->
            bytes?.totalBytes?.takeIf { it > 0 }?.let { bytes.downloadedBytes.toFloat() / it }
        DownloadStage.PROCESSING -> processing?.let { processing ->
            processing.expectedMs?.takeIf { it > 0 }?.let { processing.processedMs.toFloat() / it }
        }
        else -> null
    }?.coerceIn(0f, 1f)
    val detail = counted ?: fraction?.takeIf { !detailed }?.let { NumberFormat.getPercentInstance().format(it) }
    return ProgressText(if (detail == null) label else "$label $detail", fraction)
}

/** The message for a finished job. */
internal fun DownloadResult.describe(mimeType: String): String {
    if (retainedForResume) return "Download interrupted: ${interruption()} The downloaded data is kept. Resume to continue."
    val message = when (val outcome = outcome) {
        is DownloadOutcome.Saved -> "Saved ${outcome.publication.displayName} to ${MediaPublisher.FOLDER}."
        is DownloadOutcome.SavedWithoutMetadata -> "Saved to ${MediaPublisher.FOLDER}."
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
            outcome.failure.reason == PublicationFailure.DEADLINE -> "Saving to ${MediaPublisher.FOLDER} timed out."
            else -> "Could not save to ${MediaPublisher.FOLDER}. Check available storage."
        }
    }
    return if (stagingCleanupFailed) "$message Temporary file cleanup could not be confirmed." else message
}

private fun DownloadResult.interruption() = when (val outcome = outcome) {
    is DownloadOutcome.Cancelled -> "Android stopped the background download."
    is DownloadOutcome.TransferFailed -> when (outcome.reason) {
        TransferFailure.DEADLINE -> "the transfer timed out."
        TransferFailure.STORAGE -> "a file could not be written. Check available storage."
        TransferFailure.UNEXPECTED_RESPONSE -> "YouTube refused or changed the media request."
        else -> "the media connection failed."
    }
    is DownloadOutcome.PostprocessingFailed -> "the playback file could not be prepared. Check available storage."
    is DownloadOutcome.PublicationFailed -> "the file could not be saved to ${MediaPublisher.FOLDER}. Check available storage."
    else -> "the download stopped."
}

/** Why a stopped or failed entry is in that state, from its record's reason code. */
internal fun reasonMessage(context: Context, reason: String?): String? {
    val id = when {
        reason == null -> return null
        reason == "PROCESS_STOPPED" -> R.string.reason_process_stopped
        reason == "STOPPED" -> R.string.reason_stopped
        reason == "EXPIRED" -> R.string.reason_expired
        reason == "TRANSFER_STORAGE" || reason == "PROCESSING_STORAGE" -> R.string.reason_storage
        reason == "TRANSFER_UNEXPECTED_RESPONSE" -> R.string.reason_unexpected_response
        reason == "TRANSFER_DEADLINE" -> R.string.reason_deadline
        reason == "TRANSFER_INTERRUPTED" || reason == "TRANSFER_TLS" -> R.string.reason_connection
        reason == "TRANSFER_INVALID_MEDIA" || reason == "TRANSFER_ARTIFACT_MISMATCH" -> R.string.reason_invalid_media
        reason == "TRANSFER_SIZE_LIMIT" || reason == "TRANSFER_POLICY_DENIED" -> R.string.reason_limits
        reason.startsWith("PROCESSING_") -> R.string.reason_processing
        reason.startsWith("PUBLICATION_") -> R.string.reason_publication
        reason.startsWith("TRANSFER_") -> R.string.reason_transfer_other
        else -> return notStartedMessage(reason)
    }
    return context.getString(id)
}

private fun TransferFailure.message() = when (this) {
    TransferFailure.DEADLINE -> "The transfer timed out."
    TransferFailure.TLS, TransferFailure.INTERRUPTED -> "The media connection failed. Check your connection and retry."
    TransferFailure.STORAGE -> "Could not write a temporary file. Check available storage."
    TransferFailure.INVALID_MEDIA, TransferFailure.ARTIFACT_MISMATCH -> "The received media failed validation."
    TransferFailure.SIZE_LIMIT, TransferFailure.POLICY_DENIED -> "This media source is outside the download limits for this build."
    TransferFailure.UNEXPECTED_RESPONSE -> "YouTube returned an unexpected media response."
    else -> "The download could not finish."
}
