package me.ditom.downwind.background

import android.content.Context
import android.text.format.Formatter
import me.ditom.downwind.download.ActiveDownload
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.download.notStartedMessage
import me.ditom.downwind.media.MediaPostprocessFailure
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferRole

/** One status line and an optional determinate fraction, shared by the screen and the notification. */
internal data class ProgressText(val text: String, val fraction: Float?)

/** The running job's progress, with speed and time left while it downloads. */
internal fun ActiveDownload.describe(context: Context): ProgressText {
    val progress = update?.describe(context) ?: ProgressText("Preparing download…", null)
    val speed = rate?.bytesPerSecond ?: return progress
    val left = rate.remainingSeconds?.let { " · ${duration(it)} left" }.orEmpty()
    return progress.copy(text = "${progress.text} · ${Formatter.formatShortFileSize(context, speed)}/s$left")
}

internal fun duration(seconds: Long) = when {
    seconds >= 3600 -> "${seconds / 3600} h ${seconds / 60 % 60} min"
    seconds >= 60 -> "${(seconds + 30) / 60} min"
    else -> "${maxOf(seconds, 1)} s"
}

internal fun DownloadUpdate.describe(context: Context): ProgressText {
    val label = when (stage) {
        DownloadStage.PREPARING -> "Preparing download…"
        DownloadStage.TRANSFERRING -> when (stream) {
            TransferRole.VIDEO_ONLY -> "Downloading video…"
            TransferRole.AUDIO_ONLY -> "Downloading audio…"
            else -> "Downloading…"
        }
        DownloadStage.VALIDATING -> "Checking media…"
        DownloadStage.PROCESSING -> "Preparing the playback file…"
        DownloadStage.PUBLISHING -> "Saving to Downloads…"
    }
    val bytes = progress
    val detail = if (bytes != null && stage == DownloadStage.TRANSFERRING) {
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
    }
    return ProgressText(if (detail == null) label else "$label $detail", fraction?.coerceIn(0f, 1f))
}

/** The message for a finished job. */
internal fun DownloadResult.describe(mimeType: String): String {
    if (retainedForResume) return "Download interrupted: ${interruption()} The downloaded data is kept. Resume to continue."
    val message = when (val outcome = outcome) {
        is DownloadOutcome.Saved -> "Saved ${outcome.publication.displayName} to Downloads/Downwind."
        is DownloadOutcome.SavedWithoutMetadata -> "Saved to Downloads/Downwind."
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
    is DownloadOutcome.PublicationFailed -> "the file could not be saved to Downloads. Check available storage."
    else -> "the download stopped."
}

/** Why a stopped or failed entry is in that state, from its record's reason code. */
internal fun reasonMessage(reason: String?): String? = when {
    reason == null -> null
    reason == "PROCESS_STOPPED" -> "Downwind closed while downloading."
    reason == "STOPPED" -> "Android stopped the background download."
    reason == "EXPIRED" -> "The kept data was removed after 7 days."
    reason == "TRANSFER_STORAGE" || reason == "PROCESSING_STORAGE" -> "Not enough storage, or a file could not be written."
    reason == "TRANSFER_UNEXPECTED_RESPONSE" -> "YouTube refused or changed the media request."
    reason == "TRANSFER_DEADLINE" -> "The transfer timed out."
    reason == "TRANSFER_INTERRUPTED" || reason == "TRANSFER_TLS" -> "The media connection failed."
    reason == "TRANSFER_INVALID_MEDIA" || reason == "TRANSFER_ARTIFACT_MISMATCH" -> "The received media failed validation."
    reason == "TRANSFER_SIZE_LIMIT" || reason == "TRANSFER_POLICY_DENIED" -> "This source is outside the download limits."
    reason.startsWith("PROCESSING_") -> "The playback file could not be prepared."
    reason.startsWith("PUBLICATION_") -> "The file could not be saved to Downloads."
    reason.startsWith("TRANSFER_") -> "The download could not finish."
    else -> notStartedMessage(reason)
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
