package me.ditom.downwind.download

import android.net.Uri
import android.os.CancellationSignal
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import me.ditom.downwind.media.MediaPostprocessFailure
import me.ditom.downwind.media.MediaPostprocessRequest
import me.ditom.downwind.media.MediaPostprocessResult
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.MediaProcessingProgress
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.storage.PublicationName
import me.ditom.downwind.storage.PublicationResult
import me.ditom.downwind.storage.StagedMedia
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferJob
import me.ditom.downwind.transfer.TransferProgress
import me.ditom.downwind.transfer.TransferResult

internal enum class DownloadStage { PREPARING, TRANSFERRING, VALIDATING, PROCESSING, PUBLISHING }

internal data class DownloadUpdate(
    val stage: DownloadStage,
    val progress: TransferProgress? = null,
    val processing: MediaProcessingProgress? = null,
)

internal sealed interface DownloadOutcome {
    data class Saved(val publication: PublicationResult.Published) : DownloadOutcome
    data class SavedWithoutMetadata(val publication: PublicationResult.CommittedMetadataUnavailable) : DownloadOutcome
    data class TransferFailed(val reason: TransferFailure) : DownloadOutcome
    data class PostprocessingFailed(val failure: MediaPostprocessResult.Failure) : DownloadOutcome
    data class PublicationFailed(val failure: PublicationResult.Failure) : DownloadOutcome
    data class Cancelled(val pendingCleanupUnconfirmed: Uri? = null) : DownloadOutcome
}

internal data class DownloadResult(val outcome: DownloadOutcome, val stagingCleanupFailed: Boolean = false)

internal class DownloadJob internal constructor() {
    internal val transfer = TransferJob()
    internal val publication = CancellationSignal()

    fun cancel() {
        transfer.cancel()
        publication.cancel()
    }
}

internal sealed interface DownloadStart {
    data class Accepted(val job: DownloadJob) : DownloadStart
    data object Busy : DownloadStart
    data object Unavailable : DownloadStart
}

internal fun interface DownloadStager {
    fun stage(job: TransferJob, onUpdate: (DownloadUpdate) -> Unit): TransferResult
}

internal class DownloadCoordinator(private val worker: Executor, private val publisher: MediaPublisher) {
    private val active = AtomicBoolean()

    /** Accepted jobs emit updates and one result on the worker. Rejections have no callbacks. */
    fun start(
        displayName: String,
        stager: DownloadStager,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
    ): DownloadStart = startJob(displayName, onUpdate, onResult) { job, update ->
        val transfer = try {
            stager.stage(job.transfer, update)
        } catch (_: Exception) {
            TransferResult.Failure(TransferFailure.ENGINE)
        }
        when (transfer) {
            is TransferResult.Staged -> Preparation.Ready(transfer)
            is TransferResult.Failure -> {
                val outcome = if (transfer.reason == TransferFailure.CANCELLED) DownloadOutcome.Cancelled()
                else DownloadOutcome.TransferFailed(transfer.reason)
                Preparation.Failed(DownloadResult(outcome, transfer.reason == TransferFailure.CLEANUP))
            }
        }
    }

    /** The caller keeps the input files open and unchanged until the result callback. */
    fun startPostprocessing(
        displayName: String,
        processor: MediaPostprocessor,
        request: MediaPostprocessRequest,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
    ): DownloadStart = startJob(displayName, onUpdate, onResult) { job, update ->
        val mime = when (request) {
            is MediaPostprocessRequest.Merge -> "video/mp4"
            is MediaPostprocessRequest.ExtractAudio -> "audio/mp4"
        }
        if (PublicationName.parse(displayName)?.mimeType != mime) {
            return@startJob Preparation.Failed(DownloadResult(
                DownloadOutcome.PublicationFailed(PublicationResult.Failure(PublicationFailure.INVALID_NAME))))
        }
        update(DownloadUpdate(DownloadStage.PROCESSING))
        when (val processed = processor.stage(request, job.transfer) {
            update(DownloadUpdate(DownloadStage.PROCESSING, processing = it))
        }) {
            is MediaPostprocessResult.Completed -> Preparation.Ready(processed.artifact)
            is MediaPostprocessResult.Failure -> {
                val outcome = if (processed.reason == MediaPostprocessFailure.CANCELLED) DownloadOutcome.Cancelled()
                else DownloadOutcome.PostprocessingFailed(processed)
                Preparation.Failed(DownloadResult(outcome, processed.reason == MediaPostprocessFailure.CLEANUP))
            }
        }
    }

    private sealed interface Preparation {
        data class Ready(val source: StagedMedia) : Preparation
        data class Failed(val result: DownloadResult) : Preparation
    }

    private fun startJob(
        displayName: String,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
        prepare: (DownloadJob, (DownloadUpdate) -> Unit) -> Preparation,
    ): DownloadStart {
        if (!active.compareAndSet(false, true)) return DownloadStart.Busy
        val job = DownloadJob()
        try {
            worker.execute {
                val result = try {
                    run(job, displayName, prepare) { update ->
                        // An observer can disappear while the worker still owns the job.
                        try {
                            onUpdate(update)
                        } catch (_: RuntimeException) {
                            // The observer cannot change the transfer or publication result.
                        }
                    }
                } finally {
                    active.set(false)
                }
                onResult(result)
            }
        } catch (_: RejectedExecutionException) {
            active.set(false)
            return DownloadStart.Unavailable
        }
        return DownloadStart.Accepted(job)
    }

    private fun run(
        job: DownloadJob,
        displayName: String,
        prepare: (DownloadJob, (DownloadUpdate) -> Unit) -> Preparation,
        update: (DownloadUpdate) -> Unit,
    ): DownloadResult {
        update(DownloadUpdate(DownloadStage.PREPARING))
        val source = when (val prepared = prepare(job, update)) {
            is Preparation.Failed -> return prepared.result
            is Preparation.Ready -> prepared.source
        }
        var cleanupFailed = false
        val publication = try {
            val total = source.media.bytes
            update(DownloadUpdate(DownloadStage.PUBLISHING, TransferProgress(0, total)))
            publisher.publish(source, displayName, job.publication) { bytes ->
                update(DownloadUpdate(DownloadStage.PUBLISHING, TransferProgress(bytes, total)))
            }
        } catch (_: Exception) {
            PublicationResult.Failure(PublicationFailure.COPY_FAILED)
        } finally {
            try {
                source.close()
            } catch (_: IOException) {
                cleanupFailed = true
            } catch (_: SecurityException) {
                cleanupFailed = true
            }
        }
        // The publisher owns the commit point. A later cancel must preserve its saved outcome.
        val outcome = when (publication) {
            is PublicationResult.Published -> DownloadOutcome.Saved(publication)
            is PublicationResult.CommittedMetadataUnavailable -> DownloadOutcome.SavedWithoutMetadata(publication)
            is PublicationResult.Failure -> if (publication.reason == PublicationFailure.CANCELLED) {
                DownloadOutcome.Cancelled(publication.cleanupUnconfirmed)
            } else DownloadOutcome.PublicationFailed(publication)
        }
        return DownloadResult(outcome, stagingCleanupFailed = cleanupFailed)
    }
}
