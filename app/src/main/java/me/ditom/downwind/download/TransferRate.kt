package me.ditom.downwind.download

import me.ditom.downwind.transfer.TransferRole

internal data class Rate(val bytesPerSecond: Long?, val remainingSeconds: Long?)

/**
 * Smoothed transfer speed and time left for one job's downloading stage. Bytes that were already on the
 * device are not speed: each stream is measured from its first non-empty report.
 */
internal class TransferRate(private val nanoTime: () -> Long = System::nanoTime) {
    private var stream: TransferRole? = null
    private var markBytes = -1L
    private var markAt = 0L
    private var speed: Double? = null

    fun sample(update: DownloadUpdate): Rate {
        val progress = update.progress
        val received = update.streamProgress?.downloadedBytes ?: progress?.downloadedBytes ?: 0
        if (update.stage != DownloadStage.TRANSFERRING || progress == null) {
            markBytes = -1
            speed = null
            return NONE
        }
        val now = nanoTime()
        if (update.stream != stream) {
            stream = update.stream
            markBytes = -1
        }
        if (received > 0) {
            if (markBytes < 0 || progress.downloadedBytes < markBytes) {
                markBytes = progress.downloadedBytes
                markAt = now
            } else if (now - markAt >= INTERVAL_NANOS) {
                val current = (progress.downloadedBytes - markBytes) * 1e9 / (now - markAt)
                speed = speed?.let { it + SMOOTHING * (current - it) } ?: current
                markBytes = progress.downloadedBytes
                markAt = now
            }
        }
        val rate = speed?.takeIf { it >= 1 } ?: return NONE
        val left = progress.totalBytes?.let { ((it - progress.downloadedBytes) / rate).toLong().coerceAtLeast(0) }
        return Rate(rate.toLong(), left)
    }

    private companion object {
        val NONE = Rate(null, null)
        const val INTERVAL_NANOS = 1_000_000_000L
        const val SMOOTHING = 0.3
    }
}
