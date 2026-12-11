package me.ditom.downwind.download

import me.ditom.downwind.transfer.TransferJob
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferResult
import me.ditom.downwind.transfer.TransferRole

/** Sources come from a trusted adapter. The plan fixes the expected stream roles and output kind. */
internal sealed interface DownloadPlan {
    data class Progressive(val source: TransferRequest) : DownloadPlan
    /** [webm] for a VP9 and Opus pair; otherwise H.264 or AV1 with AAC in MP4. */
    data class Merge(val video: TransferRequest, val audio: TransferRequest, val webm: Boolean = false) : DownloadPlan
    /** [opus] saves an Opus source as an Ogg Opus file; otherwise AAC as M4A. */
    data class SaveAudio(val source: TransferRequest, val opus: Boolean = false) : DownloadPlan
    data class ExtractAudio(val source: TransferRequest) : DownloadPlan

    fun sources(): List<TransferRequest> = when (this) {
        is Progressive -> listOf(source.copy(role = TransferRole.COMBINED))
        is Merge -> listOf(video.copy(role = TransferRole.VIDEO_ONLY), audio.copy(role = TransferRole.AUDIO_ONLY))
        is SaveAudio -> listOf(source.copy(role = TransferRole.AUDIO_ONLY))
        is ExtractAudio -> listOf(source.copy(role = TransferRole.COMBINED))
    }

    val outputMime: String
        get() = when (this) {
            is Progressive -> "video/mp4"
            is Merge -> if (webm) "video/webm" else "video/mp4"
            is SaveAudio -> if (opus) "audio/ogg" else "audio/mp4"
            is ExtractAudio -> "audio/mp4"
        }
}

internal fun interface DownloadTransfer {
    fun stage(request: TransferRequest, job: TransferJob, onUpdate: (DownloadUpdate) -> Unit): TransferResult
}
