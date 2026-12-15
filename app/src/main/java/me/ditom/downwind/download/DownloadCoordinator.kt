package me.ditom.downwind.download

import android.net.Uri
import android.os.CancellationSignal
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import me.ditom.downwind.media.MediaPostprocessFailure
import me.ditom.downwind.media.MediaPostprocessRequest
import me.ditom.downwind.media.MediaPostprocessResult
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.MediaProcessingProgress
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.storage.PublicationListener
import me.ditom.downwind.storage.PublicationName
import me.ditom.downwind.storage.PublicationResult
import me.ditom.downwind.storage.StagedMedia
import me.ditom.downwind.transfer.OperationDeadline
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferJob
import me.ditom.downwind.transfer.TransferProgress
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferResult
import me.ditom.downwind.transfer.TransferRole

internal enum class DownloadStage { PREPARING, TRANSFERRING, VALIDATING, PROCESSING, PUBLISHING }

internal data class DownloadUpdate(
    val stage: DownloadStage,
    val progress: TransferProgress? = null,
    val processing: MediaProcessingProgress? = null,
    val stream: TransferRole? = null,
    val streamProgress: TransferProgress? = null,
)

internal sealed interface DownloadOutcome {
    data class Saved(val publication: PublicationResult.Published) : DownloadOutcome
    data class SavedWithoutMetadata(val publication: PublicationResult.CommittedMetadataUnavailable) : DownloadOutcome
    data class TransferFailed(val reason: TransferFailure, val stream: TransferRole? = null) : DownloadOutcome
    data class PostprocessingFailed(val failure: MediaPostprocessResult.Failure) : DownloadOutcome
    data class PublicationFailed(val failure: PublicationResult.Failure) : DownloadOutcome
    /** [interrupted] when the stop came from [DownloadJob.interrupt], not from the user. */
    data class Cancelled(val pendingCleanupUnconfirmed: Uri? = null, val interrupted: Boolean = false) : DownloadOutcome
}

/** [retainedForResume] marks a stopped job whose verified partial data was kept for a later Resume. */
internal data class DownloadResult(
    val outcome: DownloadOutcome,
    val stagingCleanupFailed: Boolean = false,
    val retainedForResume: Boolean = false,
)

internal class DownloadJob internal constructor(deadline: OperationDeadline) {
    internal val transfer = TransferJob(deadline)
    internal val publication = CancellationSignal()

    /** Runs before a user cancellation takes effect, for example to record the user's intent. */
    @Volatile internal var onCancel: (() -> Unit)? = null

    /** Runs before a user pause takes effect. */
    @Volatile internal var onPause: (() -> Unit)? = null

    @Volatile var interrupted = false
        private set

    fun cancel() {
        if (!interrupted) onCancel?.invoke()
        stop()
    }

    /** Stops like [cancel], but the stop is not the user's choice: a retained job keeps its data. */
    fun interrupt() {
        interrupted = true
        stop()
    }

    /** The user's pause: an interruption that is recorded as their choice. */
    fun pause() {
        if (!interrupted) onPause?.invoke()
        interrupt()
    }

    private fun stop() {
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

/** Longest allowance for processing and publication after the transfers, for the largest accepted input. */
internal const val MAX_FINALIZATION_MILLIS = 45 * 60 * 1000L

/**
 * Runs jobs on [worker]: at most [capacity] at once, each on its own thread, with its own staging, child processes and
 * publication. A job that would exceed [capacity] is refused with [DownloadStart.Busy]; the queue's limit is what
 * normally keeps it below that.
 */
internal class DownloadCoordinator(
    private val worker: Executor,
    private val publisher: MediaPublisher,
    private val nanoTime: () -> Long = System::nanoTime,
    private val maxTimeoutMillis: Long = 30_000,
    private val capacity: Int = 1,
) {
    private val active = AtomicInteger()
    // One process-wide latch: an FFmpeg child whose release was not confirmed makes every new job unsafe.
    private val unreapedChild = AtomicBoolean()

    init {
        require(capacity >= 1)
    }

    private fun admit(): Boolean {
        while (true) {
            val running = active.get()
            if (running >= capacity) return false
            if (active.compareAndSet(running, running + 1)) return true
        }
    }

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
            is TransferResult.Failure -> transferFailure(transfer.reason)
        }
    }

    /** Transfers the planned sources sequentially and owns every staged artifact it receives. */
    fun start(
        displayName: String,
        plan: DownloadPlan,
        transfer: DownloadTransfer,
        processor: MediaPostprocessor,
        timeoutMillis: Long = 30_000,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
    ): DownloadStart = start(displayName, plan, transfer, processor, timeoutMillis, PublicationListener.NONE,
        onUpdate, onResult)

    /** As above; [publication] observes each publication step of this job. */
    fun start(
        displayName: String,
        plan: DownloadPlan,
        transfer: DownloadTransfer,
        processor: MediaPostprocessor,
        timeoutMillis: Long,
        publication: PublicationListener,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
    ): DownloadStart = startJob(displayName, onUpdate, onResult, timeoutMillis, publication) { job, update ->
        if (PublicationName.parse(displayName)?.mimeType != plan.outputMime) return@startJob invalidOutputName()
        val owned = mutableListOf<StagedMedia>()
        var prepared: Preparation? = null
        var cleanupFailed: Boolean
        try {
            prepared = preparePlan(plan, transfer, processor, job, update, owned)
        } finally {
            val result = prepared
            if (result is Preparation.Ready) owned.remove(result.source)
            val keepInputs = result is Preparation.Failed &&
                (result.result.outcome as? DownloadOutcome.PostprocessingFailed)?.failure?.inputReleaseUnconfirmed == true
            cleanupFailed = keepInputs
            if (!keepInputs) owned.forEach { if (!closeStaging(it)) cleanupFailed = true }
        }
        when (val result = checkNotNull(prepared)) {
            is Preparation.Ready -> result.copy(stagingCleanupFailed = cleanupFailed)
            is Preparation.Failed -> result.copy(result = result.result.copy(
                stagingCleanupFailed = result.result.stagingCleanupFailed || cleanupFailed))
        }
    }

    private fun preparePlan(
        plan: DownloadPlan,
        transfer: DownloadTransfer,
        processor: MediaPostprocessor,
        job: DownloadJob,
        update: (DownloadUpdate) -> Unit,
        owned: MutableList<StagedMedia>,
    ): Preparation {
        val sources = plan.sources()
        val totals = sources.map { it.expectedBytes }.toMutableList()
        var stagedBytes = 0L
        for ((index, request) in sources.withIndex()) {
            var received = 0L
            fun emit(stage: DownloadStage, progress: TransferProgress?) {
                if (progress != null) {
                    received = progress.downloadedBytes
                    progress.totalBytes?.let { totals[index] = it }
                }
                val total = totals.filterNotNull().takeIf { it.size == totals.size }?.sum()
                update(DownloadUpdate(stage, TransferProgress(stagedBytes + received, total), stream = request.role,
                    streamProgress = TransferProgress(received, totals[index])))
            }
            job.transfer.stopReason()?.let { return transferFailure(it, request.role) }
            emit(DownloadStage.TRANSFERRING, null)
            job.transfer.stopReason()?.let { return transferFailure(it, request.role) }
            val result = try {
                transfer.stage(request, job.transfer) { event ->
                    if (event.stage == DownloadStage.VALIDATING || event.progress != null) emit(event.stage, event.progress)
                }
            } catch (_: Exception) {
                TransferResult.Failure(TransferFailure.ENGINE)
            }
            when (result) {
                is TransferResult.Failure -> return transferFailure(result.reason, request.role)
                is TransferResult.Staged -> {
                    owned += result
                    val bytes = result.media.bytes
                    emit(DownloadStage.VALIDATING, TransferProgress(bytes, bytes))
                    stagedBytes += bytes
                }
            }
        }
        val first = owned.first()
        val postprocess = when (plan) {
            is DownloadPlan.Progressive -> null
            is DownloadPlan.SaveAudio -> if (first.media.m4a) null else MediaPostprocessRequest.ExtractAudio(first.file)
            is DownloadPlan.ExtractAudio -> MediaPostprocessRequest.ExtractAudio(first.file)
            is DownloadPlan.Merge -> MediaPostprocessRequest.Merge(first.file, owned[1].file)
        }
        return if (postprocess == null) Preparation.Ready(first) else preparePostprocessing(processor, postprocess, job, update)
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
        if (PublicationName.parse(displayName)?.mimeType != mime) return@startJob invalidOutputName()
        preparePostprocessing(processor, request, job, update)
    }

    private fun preparePostprocessing(
        processor: MediaPostprocessor,
        request: MediaPostprocessRequest,
        job: DownloadJob,
        update: (DownloadUpdate) -> Unit,
    ): Preparation {
        update(DownloadUpdate(DownloadStage.PROCESSING))
        return when (val processed = processor.stage(request, job.transfer) {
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

    private fun transferFailure(reason: TransferFailure, role: TransferRole? = null): Preparation.Failed {
        val outcome = if (reason == TransferFailure.CANCELLED) DownloadOutcome.Cancelled()
        else DownloadOutcome.TransferFailed(reason, role)
        return Preparation.Failed(DownloadResult(outcome, reason == TransferFailure.CLEANUP))
    }

    private fun invalidOutputName() = Preparation.Failed(DownloadResult(
        DownloadOutcome.PublicationFailed(PublicationResult.Failure(PublicationFailure.INVALID_NAME))))

    private sealed interface Preparation {
        data class Ready(val source: StagedMedia, val stagingCleanupFailed: Boolean = false) : Preparation
        data class Failed(val result: DownloadResult) : Preparation
    }

    private fun startJob(
        displayName: String,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
        timeoutMillis: Long = 30_000,
        publication: PublicationListener = PublicationListener.NONE,
        prepare: (DownloadJob, (DownloadUpdate) -> Unit) -> Preparation,
    ): DownloadStart {
        require(timeoutMillis in 1..minOf(maxTimeoutMillis,
            2 * TransferRequest.MAX_TIMEOUT_MILLIS + MAX_FINALIZATION_MILLIS))
        if (!admit()) return DownloadStart.Busy
        if (unreapedChild.get()) {
            active.decrementAndGet()
            return DownloadStart.Unavailable
        }
        val job = DownloadJob(OperationDeadline(timeoutMillis, nanoTime))
        try {
            worker.execute {
                val result = try {
                    run(job, displayName, publication, prepare) { update ->
                        // An observer can disappear while the worker still owns the job.
                        try {
                            onUpdate(update)
                        } catch (_: RuntimeException) {
                            // The observer cannot change the transfer or publication result.
                        }
                    }.let { result ->
                        if ((result.outcome as? DownloadOutcome.PostprocessingFailed)?.failure?.inputReleaseUnconfirmed == true) {
                            unreapedChild.set(true)
                        }
                        val cancelled = result.outcome as? DownloadOutcome.Cancelled
                        if (cancelled != null && job.interrupted) result.copy(outcome = cancelled.copy(interrupted = true))
                        else result
                    }
                } catch (_: Exception) {
                    // Whatever went wrong, the job reports exactly once, so its slot, the engine's job count and its
                    // space reservation are released by the caller. The data of a job that stopped like this is kept.
                    DownloadResult(DownloadOutcome.TransferFailed(TransferFailure.ENGINE))
                } finally {
                    active.decrementAndGet()
                }
                onResult(result)
            }
        } catch (_: RejectedExecutionException) {
            active.decrementAndGet()
            return DownloadStart.Unavailable
        }
        return DownloadStart.Accepted(job)
    }

    private fun run(
        job: DownloadJob,
        displayName: String,
        listener: PublicationListener,
        prepare: (DownloadJob, (DownloadUpdate) -> Unit) -> Preparation,
        update: (DownloadUpdate) -> Unit,
    ): DownloadResult {
        update(DownloadUpdate(DownloadStage.PREPARING))
        val prepared = when (val prepared = prepare(job, update)) {
            is Preparation.Failed -> return prepared.result
            is Preparation.Ready -> prepared
        }
        val source = prepared.source
        var cleanupFailed: Boolean
        val publication = try {
            val total = source.media.bytes
            update(DownloadUpdate(DownloadStage.PUBLISHING, TransferProgress(0, total)))
            publisher.publish(source, displayName, job.publication, deadlineExpired = job.transfer::isExpired,
                onProgress = { bytes -> update(DownloadUpdate(DownloadStage.PUBLISHING, TransferProgress(bytes, total))) },
                listener = listener)
        } catch (_: Exception) {
            PublicationResult.Failure(PublicationFailure.COPY_FAILED)
        } finally {
            cleanupFailed = !closeStaging(source)
        }
        // The publisher owns the commit point. A later cancel must preserve its saved outcome.
        val outcome = when (publication) {
            is PublicationResult.Published -> DownloadOutcome.Saved(publication)
            is PublicationResult.CommittedMetadataUnavailable -> DownloadOutcome.SavedWithoutMetadata(publication)
            is PublicationResult.Failure -> if (publication.reason == PublicationFailure.CANCELLED) {
                DownloadOutcome.Cancelled(publication.cleanupUnconfirmed)
            } else DownloadOutcome.PublicationFailed(publication)
        }
        return DownloadResult(outcome, stagingCleanupFailed = cleanupFailed || prepared.stagingCleanupFailed)
    }

    private fun closeStaging(source: StagedMedia): Boolean = try {
        source.close()
        true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
