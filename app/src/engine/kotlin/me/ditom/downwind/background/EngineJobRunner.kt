package me.ditom.downwind.background

import android.content.Context
import android.os.CancellationSignal
import android.os.SystemClock
import me.ditom.downwind.download.DownloadJob
import me.ditom.downwind.download.DownloadRecord
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.download.JobControl
import me.ditom.downwind.download.JobEnd
import me.ditom.downwind.download.JobHandle
import me.ditom.downwind.download.JobRunner
import me.ditom.downwind.download.StopKind
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.engine.ListingResult
import me.ditom.downwind.engine.YouTubeEngine
import me.ditom.downwind.engine.YouTubeListing
import me.ditom.downwind.engine.YouTubeUrl
import me.ditom.downwind.engine.named

/**
 * Runs a queued job with the YouTube engine: list the video again for signed addresses, then download. A job
 * whose streams are all complete is merged or saved without the network. Called on the main thread.
 */
internal class EngineJobRunner(
    private val context: Context,
    private val engine: YouTubeEngine,
    private val post: (() -> Unit) -> Unit,
) : JobRunner {
    // The listing a job was added from, so a job that starts at once is not looked up twice.
    private val listings = HashMap<String, Pair<YouTubeListing, Long>>()

    fun offer(id: String, listing: YouTubeListing) {
        listings[id] = listing to SystemClock.elapsedRealtime()
    }

    /** A listing belongs to the engine that produced it. */
    fun forgetListings() = listings.clear()

    override fun run(record: DownloadRecord, onUpdate: (DownloadUpdate) -> Unit, onEnd: (JobEnd) -> Unit) =
        Run(record, onUpdate, onEnd).also { it.begin() }

    internal inner class Run(
        private val record: DownloadRecord,
        private val onUpdate: (DownloadUpdate) -> Unit,
        private val onEnd: (JobEnd) -> Unit,
    ) : JobControl {
        private val cancellation = CancellationSignal()
        private var job: DownloadJob? = null
        private var stopped: StopKind? = null

        fun begin() {
            val offered = listings.remove(record.id)
                ?.takeIf { SystemClock.elapsedRealtime() - it.second < LISTING_AGE_MILLIS }?.first
            when {
                record.complete -> launch { engine.resumeOffline(record, onUpdate, ::finished) }
                offered != null -> download(offered)
                else -> {
                    onUpdate(DownloadUpdate(DownloadStage.PREPARING))
                    engine.fetch(YouTubeUrl.canonical(record.source), cancellation, onEngineFallback = {}) { result ->
                        post { listed(result) }
                    }
                }
            }
        }

        override fun stop(kind: StopKind) {
            stopped = kind
            val running = job
            if (running == null) cancellation.cancel() else when (kind) {
                StopKind.PAUSE -> running.pause()
                StopKind.CANCEL -> running.cancel()
                StopKind.INTERRUPT -> running.interrupt()
            }
        }

        private fun listed(result: ListingResult) {
            // The manager knows why it asked to stop; the reason here only matters without a request.
            if (stopped != null) return onEnd(JobEnd.NotStarted("STOPPED", jobSpecific = false))
            when (result) {
                is ListingResult.Found -> download(result.listing)
                is ListingResult.Failed -> onEnd(JobEnd.NotStarted("LISTING_${result.reason.name}",
                    // These two are about the video; the rest would stop the next job too.
                    jobSpecific = result.reason == ListingFailure.ACCESS ||
                        result.reason == ListingFailure.UNSUPPORTED_URL))
                ListingResult.Cancelled -> onEnd(JobEnd.NotStarted("STOPPED", jobSpecific = false))
            }
        }

        private fun download(listing: YouTubeListing) {
            val format = listing.metadata.formats.named(record.format)
            if (format == null) {
                onEnd(JobEnd.NotStarted("FORMAT_UNAVAILABLE", jobSpecific = true))
                return
            }
            launch { engine.download(listing, format, record, onUpdate, ::finished) }
        }

        private fun launch(start: () -> Pair<DownloadStart, JobHandle?>) {
            val (outcome, _) = start()
            if (outcome is DownloadStart.Accepted) job = outcome.job
            else onEnd(JobEnd.NotStarted("ENGINE_UNAVAILABLE", jobSpecific = false))
        }

        /** Called on the job thread after the job's final record or history entry was written. */
        private fun finished(result: DownloadResult) = post {
            val paused = stopped == StopKind.PAUSE && result.retainedForResume
            val message = if (paused) "Download paused. The downloaded data is kept."
            else result.describe(record.mimeType)
            onEnd(JobEnd.Finished(
                // A failure that keeps data, such as a lost connection or full storage, would stop the next job too.
                continueQueue = !result.retainedForResume,
                message = message,
                saved = engine.history.load(record.id),
            ))
        }
    }

    private companion object {
        const val LISTING_AGE_MILLIS = 5 * 60 * 1000L
    }
}
