package me.ditom.downwind.transfer

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal data class TransferRequest(val url: String, val maxBytes: Long, val timeoutMillis: Long) {
    override fun toString() = "TransferRequest(maxBytes=$maxBytes, timeoutMillis=$timeoutMillis)"
}
internal data class TransferProgress(val downloadedBytes: Long, val totalBytes: Long?)
internal data class MediaInspection(val bytes: Long, val durationMs: Long, val codecs: Set<String>)

internal enum class TransferFailure {
    INVALID_INPUT, BUSY, POLICY_DENIED, INTERRUPTED, CANCELLED, DEADLINE, SIZE_LIMIT,
    TLS, UNEXPECTED_RESPONSE, ARTIFACT_MISMATCH, STORAGE, INVALID_MEDIA, ENGINE, CLEANUP,
}

internal sealed interface TransferResult {
    data class Failure(val reason: TransferFailure) : TransferResult

    // The caller owns this private artifact until it closes it or publishes a copy.
    class Staged internal constructor(
        val file: File,
        val media: MediaInspection,
    ) : TransferResult, Closeable {
        override fun close() {
            if (!file.parentFile!!.deleteRecursively()) throw IOException("Could not remove transfer staging")
        }
    }
}

internal class TransferJob {
    private val cancelled = AtomicBoolean()
    fun cancel() = cancelled.set(true)
    internal fun isCancelled() = cancelled.get()
}

internal class TransferException(val failure: TransferFailure) : Exception()

// Call on a background thread. A staged result is ready for publication by a later milestone.
internal class ProgressiveTransfer(
    private val privateCache: File,
    private val transferAndInspect: (
        TransferRequest, File, (TransferProgress?) -> Unit,
    ) -> MediaInspection,
) {
    private val active = AtomicBoolean()

    fun stage(
        request: TransferRequest,
        job: TransferJob = TransferJob(),
        onProgress: (TransferProgress) -> Unit = {},
    ): TransferResult {
        if (!valid(request)) return TransferResult.Failure(TransferFailure.INVALID_INPUT)
        if (!active.compareAndSet(false, true)) return TransferResult.Failure(TransferFailure.BUSY)
        val start = System.nanoTime()
        val budget = TimeUnit.MILLISECONDS.toNanos(request.timeoutMillis)
        fun checkpoint(progress: TransferProgress?) {
            if (job.isCancelled()) throw TransferException(TransferFailure.CANCELLED)
            if (System.nanoTime() - start >= budget) throw TransferException(TransferFailure.DEADLINE)
            progress?.let(onProgress)
        }
        var directory: File? = null
        try {
            checkpoint(null)
            val staging = Files.createTempDirectory(privateCache.toPath(), "transfer-").toFile()
            directory = staging
            val file = File(staging, "media.mp4")
            val media = transferAndInspect(request, file, ::checkpoint)
            if (!file.isFile || file.length() != media.bytes || media.bytes !in 1..request.maxBytes) {
                throw TransferException(TransferFailure.INVALID_MEDIA)
            }
            checkpoint(null)
            directory = null
            return TransferResult.Staged(file, media)
        } catch (error: Exception) {
            val reason = when (error) {
                is TransferException -> error.failure
                is IOException, is SecurityException -> TransferFailure.STORAGE
                else -> TransferFailure.ENGINE
            }
            val cleaned = try {
                directory?.deleteRecursively() ?: true
            } catch (_: SecurityException) {
                false
            }
            return TransferResult.Failure(if (cleaned) reason else TransferFailure.CLEANUP)
        } finally {
            active.set(false)
        }
    }

    private fun valid(request: TransferRequest): Boolean {
        if (request.maxBytes !in 1..32L * 1024 * 1024 || request.timeoutMillis !in 1..30_000) return false
        if (request.url.length !in 1..2048 || request.url.any { it.code !in 33..126 }) return false
        val url = runCatching { URI(request.url) }.getOrNull() ?: return false
        return url.scheme == "https" && url.host != null && url.userInfo == null && url.fragment == null &&
            (url.port == -1 || url.port == 443) && !url.rawPath.isNullOrEmpty()
    }
}
