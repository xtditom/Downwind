package me.ditom.downwind.background

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.appupdate.installHoldAtStart
import me.ditom.downwind.download.DownloadManager
import me.ditom.downwind.download.DownloadQueue
import me.ditom.downwind.engine.YouTubeEngine

/** The process's download manager, so jobs outlive the activity that queued them. Main thread only. */
@SuppressLint("StaticFieldLeak") // Everything held here is built on the application context.
internal object Downloads {
    private var manager: DownloadManager? = null
    private var runner: EngineJobRunner? = null

    fun manager(context: Context): DownloadManager {
        checkMain()
        manager?.let { return it }
        val application = context.applicationContext
        val engine = YouTubeEngine.get(application)
        val main = Handler(Looper.getMainLooper())
        val post: (() -> Unit) -> Unit = { action -> main.post(action) }
        val engineRunner = EngineJobRunner(application, engine, post)
        val created = DownloadManager(
            DownloadQueue(engine.journal, engine.publications), engine.history, engineRunner, post,
            onActive = { DownloadService.start(application) },
            limit = AppPreferences.get(application).concurrentDownloads,
            installingUpdate = installHoldAtStart(application),
        )
        runner = engineRunner
        manager = created
        created.load(engine.recoveryExecutor, engine::recover)
        return created
    }

    fun runner(context: Context): EngineJobRunner {
        manager(context)
        return checkNotNull(runner) { "The download manager was replaced" }
    }

    /** Device tests drive the service with their own journal and fixtures. Null restores the real manager. */
    @VisibleForTesting
    fun replace(replacement: DownloadManager?) {
        checkMain()
        manager = replacement
        runner = null
    }

    private fun checkMain() = check(Looper.myLooper() == Looper.getMainLooper()) { "Main thread only" }
}
