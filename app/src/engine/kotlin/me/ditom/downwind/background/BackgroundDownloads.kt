package me.ditom.downwind.background

import android.content.Context
import android.os.Handler
import android.os.Looper
import me.ditom.downwind.download.DownloadJob
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadUpdate

internal sealed interface DownloadState {
    data object Idle : DownloadState
    data class Running(val title: String, val update: DownloadUpdate?, val cancelling: Boolean) : DownloadState
    data class Finished(val title: String, val message: String, val saved: SavedDownload?) : DownloadState

    /** Stopped before saving; the downloaded data is kept until the user resumes or discards it. */
    data class Interrupted(val title: String, val message: String) : DownloadState
}

/**
 * Process-wide owner of the single active download, so the job outlives the activity that started it.
 * [DownloadService] keeps the process in the foreground while a job runs. Use from the main thread only.
 * A job does not survive process death; a retained one is offered again as [DownloadState.Interrupted].
 */
internal object BackgroundDownloads {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<(DownloadState) -> Unit>()
    private var job: DownloadJob? = null
    private var generation = 0

    var state: DownloadState = DownloadState.Idle
        private set

    /** Calls [listener] now and on every change. Invoke the returned function to stop. */
    fun observe(listener: (DownloadState) -> Unit): () -> Unit {
        checkMain()
        listeners += listener
        listener(state)
        return { listeners -= listener }
    }

    /**
     * [launch] starts the engine job. Its callbacks may arrive on any thread; they are applied on the main
     * thread after this call returns, so an accepted job is always Running before its first update.
     */
    fun start(
        context: Context,
        title: String,
        mimeType: String,
        launch: (onUpdate: (DownloadUpdate) -> Unit, onResult: (DownloadResult) -> Unit) -> DownloadStart,
    ): DownloadStart {
        checkMain()
        if (state is DownloadState.Running) return DownloadStart.Busy
        val id = ++generation
        val start = launch(
            { update -> main.post { if (id == generation) progress(update) } },
            { result -> main.post { if (id == generation) finish(title, mimeType, result) } },
        )
        if (start is DownloadStart.Accepted) {
            job = start.job
            publish(DownloadState.Running(title, null, cancelling = false))
            DownloadService.start(context.applicationContext)
        }
        return start
    }

    fun cancel() {
        checkMain()
        val running = state as? DownloadState.Running ?: return
        if (running.cancelling) return
        publish(running.copy(update = null, cancelling = true))
        job?.cancel()
    }

    /** Stops the job without the user's request, for example at Android's time limit. Kept data stays. */
    fun interrupt() {
        checkMain()
        if (state !is DownloadState.Running) return
        job?.interrupt()
    }

    /** Shows a state found on reopening, unless a job of this process is already running or reported. */
    fun showRecovered(recovered: DownloadState) {
        checkMain()
        if (state is DownloadState.Idle) publish(recovered)
    }

    /** The kept job was resolved elsewhere, for example discarded. */
    fun clearInterrupted() {
        checkMain()
        if (state is DownloadState.Interrupted) publish(DownloadState.Idle)
    }

    private fun progress(update: DownloadUpdate) {
        val running = state as? DownloadState.Running ?: return
        if (!running.cancelling) publish(running.copy(update = update))
    }

    private fun finish(title: String, mimeType: String, result: DownloadResult) {
        job = null
        val (message, saved) = result.describe(mimeType)
        publish(if (result.retainedForResume) DownloadState.Interrupted(title, message)
        else DownloadState.Finished(title, message, saved))
    }

    private fun publish(next: DownloadState) {
        state = next
        listeners.toList().forEach { it(next) }
    }

    private fun checkMain() = check(Looper.myLooper() == Looper.getMainLooper()) { "Main thread only" }
}
