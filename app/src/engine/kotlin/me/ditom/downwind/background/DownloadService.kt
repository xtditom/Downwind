package me.ditom.downwind.background

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.LaunchRequests
import me.ditom.downwind.MainActivity
import me.ditom.downwind.download.ActiveDownload
import me.ditom.downwind.download.DownloadManager
import me.ditom.downwind.download.HistoryEntry
import me.ditom.downwind.download.JobReport
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.download.StopKind
import me.ditom.downwind.presentation.announcesResult
import me.ditom.downwind.presentation.showsTransferDetail

/**
 * Keeps the queue running while the app is not visible: a data-sync foreground service with the active
 * job's progress, Pause and Cancel, plus a partial wake lock so the CPU keeps working with the screen off.
 * It starts when the queue starts and stops itself when the queue stops. It is not sticky.
 */
class DownloadService : Service() {
    private lateinit var manager: DownloadManager
    private var stopObserving: (() -> Unit)? = null
    private var stopReports: (() -> Unit)? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastPostedAt = 0L
    private var lastPosted: ActiveDownload? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(PROGRESS_CHANNEL, "Active download", NotificationManager.IMPORTANCE_LOW),
        )
        notifications.createNotificationChannel(
            NotificationChannel(RESULT_CHANNEL, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT),
        )
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Downwind:download")
            .apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_MILLIS)
            }
        manager = Downloads.manager(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> manager.state.active?.let { manager.pause(it.id) }
            ACTION_CANCEL -> manager.state.active?.let { manager.cancel(it.id) }
        }
        // Enter the foreground before anything else; Android requires it after startForegroundService.
        try {
            startForeground(
                PROGRESS_ID, progressNotification(manager.state.active),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } catch (error: RuntimeException) {
            // For example ForegroundServiceStartNotAllowedException. The job continues while the app is visible.
            Log.w(TAG, "foreground start refused: ${error.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        if (stopObserving == null) {
            stopReports = manager.observeReports(::report)
            stopObserving = manager.observe(::render)
        } else {
            render(manager.state)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ limits data-sync services. Stop cleanly instead of being stopped with an error.
        Log.w(TAG, "foreground time limit reached")
        // Not the user's choice: keep the downloaded data so the job can be resumed.
        manager.interrupt()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopObserving?.invoke()
        stopReports?.invoke()
        stopObserving = null
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private fun render(state: QueueState) {
        val active = state.active
        if (active == null) {
            // Not ready yet: the queue has not started, so there is nothing to stop for.
            if (state.ready) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return
        }
        val now = SystemClock.elapsedRealtime()
        val previous = lastPosted
        // Android drops bursts of updates. Post stage changes at once and progress at most once a second.
        if (previous == null || previous.id != active.id || previous.update?.stage != active.update?.stage ||
            previous.stopping != active.stopping || now - lastPostedAt >= 1_000
        ) {
            // Each job gets the full allowance; the queue as a whole can outlast one.
            if (previous?.id != active.id) wakeLock?.acquire(WAKE_LOCK_MILLIS)
            lastPosted = active
            lastPostedAt = now
            post(null, PROGRESS_ID, progressNotification(active))
        }
    }

    private fun report(report: JobReport) {
        if (announcesResult(report.saved != null, AppPreferences.get(this).notifyCompleted)) {
            post(report.id, RESULT_ID, resultNotification(report))
        } else {
            // A failure shown for an earlier attempt at this job would otherwise stay after it was saved.
            getSystemService(NotificationManager::class.java).cancel(report.id, RESULT_ID)
        }
    }

    private fun progressNotification(active: ActiveDownload?): Notification {
        val builder = NotificationCompat.Builder(this, PROGRESS_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(active?.title ?: "Downwind")
            .setContentIntent(openApp(LaunchRequests.SHOW_QUEUE))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        when {
            active == null -> builder.setContentText("Preparing download…").setProgress(0, 0, true)
            active.stopping != null -> builder
                .setContentText(if (active.stopping == StopKind.PAUSE) "Pausing…" else "Cancelling…")
                .setProgress(0, 0, true)
            else -> {
                val profile = AppPreferences.get(this).profile ?: ExperienceProfile.SIMPLE
                val progress = active.describe(this, showsTransferDetail(profile))
                builder.setContentText(progress.text)
                    .setProgress(PROGRESS_MAX, ((progress.fraction ?: 0f) * PROGRESS_MAX).toInt(), progress.fraction == null)
                    .addAction(0, "Pause", action(ACTION_PAUSE))
                    .addAction(0, "Cancel", action(ACTION_CANCEL))
            }
        }
        return builder.build()
    }

    private fun action(name: String) = PendingIntent.getService(
        this, 0, Intent(this, DownloadService::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun resultNotification(report: JobReport): Notification {
        val saved: HistoryEntry? = report.saved
        val builder = NotificationCompat.Builder(this, RESULT_CHANNEL)
        if (saved != null) {
            val view = PendingIntent.getActivity(
                this, report.id.hashCode(),
                Intent(Intent.ACTION_VIEW).setDataAndType(saved.uri.toUri(), saved.mimeType).addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK,
                ),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, "Open", view)
        }
        return builder
            .setSmallIcon(if (saved != null) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
            .setContentTitle(report.title)
            .setContentText(report.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(report.message))
            .setContentIntent(openApp(if (saved != null) LaunchRequests.SHOW_HISTORY else LaunchRequests.SHOW_QUEUE))
            .setAutoCancel(true)
            .build()
    }

    /** Opens the app on one of its screens. The action is what tells these intents apart. */
    private fun openApp(action: String) = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun post(tag: String?, id: Int, notification: Notification) {
        val notifications = getSystemService(NotificationManager::class.java)
        // Without the notification permission Android hides these; the download itself is unaffected.
        if (!notifications.areNotificationsEnabled()) return
        try {
            notifications.notify(tag, id, notification)
        } catch (_: SecurityException) {
        }
    }

    internal companion object {
        private const val TAG = "DownwindDownloads"
        private const val ACTION_PAUSE = "me.ditom.downwind.action.PAUSE_DOWNLOAD"
        private const val ACTION_CANCEL = "me.ditom.downwind.action.CANCEL_DOWNLOAD"
        const val PROGRESS_CHANNEL = "download_progress"
        const val RESULT_CHANNEL = "download_results"
        const val PROGRESS_ID = 1
        const val RESULT_ID = 2
        private const val PROGRESS_MAX = 1000
        // Longer than the largest job deadline the engine accepts; released as soon as the service stops.
        private const val WAKE_LOCK_MILLIS = 5 * 60 * 60 * 1000L

        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, DownloadService::class.java))
            } catch (error: RuntimeException) {
                // The job still runs; it may pause if Android freezes the app in the background.
                Log.w(TAG, "foreground service unavailable: ${error.javaClass.simpleName}")
            }
        }
    }
}
