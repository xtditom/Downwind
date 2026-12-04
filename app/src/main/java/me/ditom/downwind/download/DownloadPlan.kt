package me.ditom.downwind.download

import me.ditom.downwind.transfer.TransferJob
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferResult
import me.ditom.downwind.transfer.TransferRole

/** Sources come from a trusted adapter. The plan fixes the expected stream roles and output kind. */
internal sealed interface DownloadPlan {
    data class Progressive(val source: TransferRequest) : DownloadPlan
    data class Merge(val video: TransferRequest, val audio: TransferRequest) : DownloadPlan
    data class SaveAudio(val source: TransferRequest) : DownloadPlan
    data class ExtractAudio(val source: TransferRequest) : DownloadPlan

    fun sources(): List<TransferRequest> = when (this) {
        is Progressive -> listOf(source.copy(role = TransferRole.COMBINED))
        is Merge -> listOf(video.copy(role = TransferRole.VIDEO_ONLY), audio.copy(role = TransferRole.AUDIO_ONLY))
        is SaveAudio -> listOf(source.copy(role = TransferRole.AUDIO_ONLY))
        is ExtractAudio -> listOf(source.copy(role = TransferRole.COMBINED))
    }

    val outputMime: String
        get() = when (this) {
            is Progressive, is Merge -> "video/mp4"
            is SaveAudio, is ExtractAudio -> "audio/mp4"
        }
}

internal fun interface DownloadTransfer {
    fun stage(request: TransferRequest, job: TransferJob, onUpdate: (DownloadUpdate) -> Unit): TransferResult
}
