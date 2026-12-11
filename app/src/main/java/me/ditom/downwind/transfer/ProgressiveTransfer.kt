package me.ditom.downwind.transfer

import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import me.ditom.downwind.storage.MediaStaging
import me.ditom.downwind.storage.StagedMedia

internal enum class TransferRole {
    PROGRESSIVE, COMBINED, VIDEO_ONLY, AUDIO_ONLY;

    fun accepts(codecs: Set<String>) = when (this) {
        PROGRESSIVE -> codecs.isNotEmpty() && codecs.all { it == "h264" || it == "aac" }
        COMBINED -> codecs == setOf("h264", "aac")
        VIDEO_ONLY -> codecs.size == 1 && codecs.first() in setOf("h264", "vp9", "av1")
        AUDIO_ONLY -> codecs == setOf("aac") || codecs == setOf("opus")
    }
}

internal data class TransferRequest(
    val url: String,
    val maxBytes: Long,
    val timeoutMillis: Long,
    val expectedBytes: Long? = null,
    val role: TransferRole = TransferRole.PROGRESSIVE,
) {
    override fun toString() = "TransferRequest(role=$role, maxBytes=$maxBytes, timeoutMillis=$timeoutMillis)"

    companion object {
        // One stream's budget. A job that outlasts it, or its signed URL, is kept for Resume.
        const val MAX_TIMEOUT_MILLIS = 2 * 60 * 60 * 1000L
        const val DEFAULT_MAX_BYTES = 32L * 1024 * 1024
    }
}
internal data class TransferProgress(val downloadedBytes: Long, val totalBytes: Long?)
/** [sha256] is the lowercase hex digest of the staged file when the transfer reported one. */
internal data class MediaInspection(
    val bytes: Long, val durationMs: Long, val codecs: Set<String>, val m4a: Boolean = false, val sha256: String? = null,
)

internal enum class TransferFailure {
    INVALID_INPUT, BUSY, POLICY_DENIED, INTERRUPTED, CANCELLED, DEADLINE, SIZE_LIMIT,
    TLS, UNEXPECTED_RESPONSE, ARTIFACT_MISMATCH, STORAGE, INVALID_MEDIA, ENGINE, CLEANUP,
}

internal sealed interface TransferResult {
    data class Failure(val reason: TransferFailure) : TransferResult

    // The caller owns this private artifact until it closes it, including after publishing a copy.
    class Staged internal constructor(
        file: File,
        media: MediaInspection,
        staging: MediaStaging,
    ) : TransferResult, StagedMedia(file, media, staging)
}

internal class TransferJob(private val deadline: OperationDeadline? = null) {
    private val cancelled = AtomicBoolean()
    fun cancel() = cancelled.set(true)
    internal fun isCancelled() = cancelled.get()
    internal fun isExpired() = deadline?.expired() == true

    internal fun stopReason(): TransferFailure? = when {
        isCancelled() -> TransferFailure.CANCELLED
        isExpired() -> TransferFailure.DEADLINE
        else -> null
    }
}

internal class TransferException(val failure: TransferFailure) : Exception()

// Call on a background thread. A staged result is ready for publication.
internal class ProgressiveTransfer(
    private val privateCache: File,
    private val maxTimeoutMillis: Long = 30_000,
    private val maxBytes: Long = TransferRequest.DEFAULT_MAX_BYTES,
    private val transferAndInspect: (
        TransferRequest, File, (TransferProgress?) -> Unit,
    ) -> MediaInspection,
) {
    private val active = AtomicBoolean()

    /**
     * [retained], when given, is a caller-owned directory whose partial bytes survive failures and later
     * attempts; the caller discards it. Otherwise a private directory is created and removed on failure.
     */
    fun stage(
        request: TransferRequest,
        job: TransferJob = TransferJob(),
        onProgress: (TransferProgress) -> Unit = {},
        retained: File? = null,
    ): TransferResult {
        if (!valid(request)) return TransferResult.Failure(TransferFailure.INVALID_INPUT)
        if (!active.compareAndSet(false, true)) return TransferResult.Failure(TransferFailure.BUSY)
        val start = System.nanoTime()
        val budget = TimeUnit.MILLISECONDS.toNanos(request.timeoutMillis)
        fun checkpoint(progress: TransferProgress?) {
            job.stopReason()?.let { throw TransferException(it) }
            if (System.nanoTime() - start >= budget) throw TransferException(TransferFailure.DEADLINE)
            if (progress != null) {
                request.expectedBytes?.let { expected ->
                    if (progress.downloadedBytes > expected || progress.totalBytes?.let { it != expected } == true) {
                        throw TransferException(TransferFailure.ARTIFACT_MISMATCH)
                    }
                }
                onProgress(progress)
            }
        }
        var directory: MediaStaging? = null
        try {
            checkpoint(null)
            val staging = if (retained == null) MediaStaging.create(privateCache, "transfer-") else {
                if (!retained.isDirectory && !retained.mkdirs()) throw IOException("Could not create retained staging")
                MediaStaging.borrow(retained)
            }
            directory = staging
            val file = staging.file("media.mp4")
            val media = transferAndInspect(request, file, ::checkpoint)
            if (!file.isFile || file.length() != media.bytes || media.bytes !in 1..request.maxBytes) {
                throw TransferException(TransferFailure.INVALID_MEDIA)
            }
            if (request.expectedBytes?.let { it != media.bytes } == true) {
                throw TransferException(TransferFailure.ARTIFACT_MISMATCH)
            }
            if (!request.role.accepts(media.codecs)) throw TransferException(TransferFailure.INVALID_MEDIA)
            checkpoint(null)
            directory = null
            return TransferResult.Staged(file, media, staging)
        } catch (error: Exception) {
            val reason = when (error) {
                is TransferException -> error.failure
                is IOException, is SecurityException -> TransferFailure.STORAGE
                else -> TransferFailure.ENGINE
            }
            val cleaned = directory?.discard() ?: true
            return TransferResult.Failure(if (cleaned) reason else TransferFailure.CLEANUP)
        } finally {
            active.set(false)
        }
    }

    private fun valid(request: TransferRequest): Boolean {
        if (request.maxBytes !in 1..maxBytes ||
            request.timeoutMillis !in 1..minOf(maxTimeoutMillis, TransferRequest.MAX_TIMEOUT_MILLIS)) return false
        if (request.timeoutMillis > 30_000 && request.expectedBytes == null) return false
        if (request.expectedBytes?.let { it !in 1..request.maxBytes } == true) return false
        if (request.url.length !in 1..2048 || request.url.any { it.code !in 33..126 }) return false
        val url = runCatching { URI(request.url) }.getOrNull() ?: return false
        return url.scheme == "https" && url.host != null && url.userInfo == null && url.fragment == null &&
            (url.port == -1 || url.port == 443) && !url.rawPath.isNullOrEmpty()
    }
}
