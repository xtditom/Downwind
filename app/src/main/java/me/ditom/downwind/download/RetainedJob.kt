package me.ditom.downwind.download

import android.net.Uri
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import me.ditom.downwind.storage.MediaStaging
import me.ditom.downwind.storage.PublicationListener
import me.ditom.downwind.transfer.MediaInspection
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferJob
import me.ditom.downwind.transfer.TransferProgress
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferResult

/** Transfers one stream into the directory that [RetainedJob] keeps for it. */
internal fun interface RetainedStreamTransfer {
    fun stage(request: TransferRequest, directory: File, job: TransferJob, update: (DownloadUpdate) -> Unit): TransferResult
}

/**
 * Connects one coordinator job to its persistent record: each stream reuses its kept directory, a
 * completed stream is recorded with its SHA-256 and reused only while its bytes still match, each
 * publication step is recorded before the next starts, and [finish] keeps or discards the job.
 */
internal class RetainedJob(
    private val journal: DownloadJournal,
    val handle: JobHandle,
    private val check: PublicationCheck,
    private val history: DownloadHistory,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    /** With [online] false, only completed streams are used; nothing is downloaded. */
    fun transfer(online: Boolean, base: RetainedStreamTransfer) = DownloadTransfer { request, job, update ->
        val stream = handle.record().streams.firstOrNull { it.role == request.role }
        if (stream == null || request.expectedBytes != stream.bytes) {
            return@DownloadTransfer TransferResult.Failure(TransferFailure.POLICY_DENIED)
        }
        val directory = handle.streamDirectory(request.role)
        try {
            handle.update { if (it.phase == JobPhase.RUNNING) it else it.copy(phase = JobPhase.RUNNING, reason = null) }
            stream.completed?.let { done ->
                reuse(directory, stream, done, job)?.let { staged ->
                    update(DownloadUpdate(DownloadStage.VALIDATING, TransferProgress(stream.bytes, stream.bytes)))
                    return@DownloadTransfer staged
                }
                job.stopReason()?.let { return@DownloadTransfer TransferResult.Failure(it) }
                // The kept file no longer matches its record: forget it and download the stream again.
                directory.deleteRecursively()
                handle.update { it.withStream(stream.copy(completed = null)) }
            }
            if (!online) return@DownloadTransfer TransferResult.Failure(TransferFailure.INTERRUPTED)
            val result = base.stage(request, directory, job, update)
            if (result is TransferResult.Staged) {
                val media = result.media
                val sha256 = media.sha256 ?: return@DownloadTransfer result
                handle.update {
                    it.withStream(stream.copy(completed = CompletedStream(sha256, media.durationMs, media.codecs, media.m4a)))
                }
            }
            result
        } catch (_: IOException) {
            TransferResult.Failure(TransferFailure.STORAGE)
        }
    }

    val publication = object : PublicationListener {
        override fun starting() = handle.update {
            it.withoutPublication().copy(phase = JobPhase.PUBLISHING, publishStartedAtSeconds = nowMillis() / 1000)
        }

        override fun pending(uri: Uri) = handle.update { it.copy(pendingUri = uri.toString()) }

        override fun verified(sha256: ByteArray, bytes: Long) =
            handle.update { it.copy(outputSha256 = sha256.hex(), outputBytes = bytes) }
    }

    /**
     * Writes the job's final state. A saved file goes to the history. A retainable stop keeps the data as
     * paused or interrupted. Anything else deletes the data and any pending entry, and leaves a cancelled or
     * failed record that can be retried. Returns the result to report.
     */
    fun finish(result: DownloadResult): DownloadResult {
        when (val outcome = result.outcome) {
            is DownloadOutcome.Saved -> saved(outcome.publication.uri, outcome.publication.displayName,
                outcome.publication.bytes)
            is DownloadOutcome.SavedWithoutMetadata -> saved(outcome.publication.uri,
                handle.record().displayName, outcome.publication.bytes)
            else -> return stopped(result)
        }
        return result
    }

    private fun saved(uri: Uri, displayName: String, bytes: Long) {
        try {
            history.add(HistoryEntry.of(handle.record(), uri.toString(), displayName, bytes, nowMillis()))
        } catch (_: IOException) {
            // The record names the committed entry, so the next recovery adds it to the history.
            return
        }
        // The committed entry is the user's file now; only the job's private data is removed.
        handle.discard()
    }

    private fun stopped(result: DownloadResult): DownloadResult {
        val outcome = result.outcome
        val unconfirmed = (outcome as? DownloadOutcome.PublicationFailed)?.failure?.cleanupUnconfirmed
            ?: (outcome as? DownloadOutcome.Cancelled)?.pendingCleanupUnconfirmed
        fun DownloadRecord.withoutEntry() = if (unconfirmed == null) withoutPublication()
        else copy(pendingUri = unconfirmed.toString(), outputSha256 = null, outputBytes = null)
        if (!handle.isCancelling() && outcome.retainable()) {
            try {
                handle.settle {
                    it.withoutEntry().copy(
                        phase = if (handle.isPausing()) JobPhase.PAUSED else JobPhase.INTERRUPTED,
                        reason = if (handle.isPausing()) null else reasonCode(outcome), updatedAtMillis = nowMillis())
                }
                return result.copy(retainedForResume = true)
            } catch (_: IOException) {
                // Without a durable record the data cannot be resumed safely.
            }
        }
        val record = handle.record()
        val cancelled = handle.isCancelling() || outcome is DownloadOutcome.Cancelled
        val released = journal.releaseData(removePublication(check, record, journal.others(record)) ?: record.withoutEntry())
        try {
            handle.settle {
                released.copy(phase = if (cancelled) JobPhase.CANCELLED else JobPhase.FAILED,
                    reason = if (cancelled) null else reasonCode(outcome), updatedAtMillis = nowMillis())
            }
        } catch (_: IOException) {
            handle.discard()
        }
        return result
    }

    private fun reuse(directory: File, stream: StreamRecord, done: CompletedStream, job: TransferJob): TransferResult.Staged? {
        val file = File(directory, MEDIA)
        if (!file.isFile || file.length() != stream.bytes) return null
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                if (job.stopReason() != null) return null
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        if (digest.digest().hex() != done.sha256) return null
        return TransferResult.Staged(file,
            MediaInspection(stream.bytes, done.durationMs, done.codecs, done.m4a, done.sha256), MediaStaging.borrow(directory))
    }

    companion object {
        /** The staged file name inside a stream directory, as ProgressiveTransfer writes it. */
        const val MEDIA = "media.mp4"

        fun reasonCode(outcome: DownloadOutcome): String = when {
            outcome is DownloadOutcome.TransferFailed -> "TRANSFER_${outcome.reason.name}"
            outcome is DownloadOutcome.PostprocessingFailed -> "PROCESSING_${outcome.failure.reason.name}"
            outcome is DownloadOutcome.PublicationFailed -> "PUBLICATION_${outcome.failure.reason.name}"
            else -> "STOPPED"
        }
    }
}

internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
