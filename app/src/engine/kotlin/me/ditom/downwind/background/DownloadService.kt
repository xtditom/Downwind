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
import me.ditom.downwind.MainActivity

/**
 * Keeps an active download running while the app is not visible: a data-sync foreground service with a
 * progress notification and a Cancel action, plus a partial wake lock so the CPU keeps working with the
 * screen off. It starts with a job and stops itself when the job finishes. It is not sticky.
 */
class DownloadService : Service() {
    private var stopObserving: (() -> Unit)? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var sawRunning = false
    private var lastPostedAt = 0L
    private var lastPosted: DownloadState.Running? = null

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
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) BackgroundDownloads.cancel()
        // Enter the foreground before anything else; Android requires it after startForegroundService.
        try {
            startForeground(
                PROGRESS_ID, progressNotification(BackgroundDownloads.state as? DownloadState.Running),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } catch (error: RuntimeException) {
            // For example ForegroundServiceStartNotAllowedException. The job continues while the app is visible.
            Log.w(TAG, "foreground start refused: ${error.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        if (stopObserving == null) stopObserving = BackgroundDownloads.observe(::render)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ limits data-sync services. Stop cleanly instead of being stopped with an error.
        Log.w(TAG, "foreground time limit reached")
        // Not the user's choice: keep the downloaded data so the job can be resumed.
        BackgroundDownloads.interrupt()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopObserving?.invoke()
        stopObserving = null
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private fun render(state: DownloadState) {
        when (state) {
            is DownloadState.Running -> {
                sawRunning = true
                val now = SystemClock.elapsedRealtime()
                val previous = lastPosted
                // Android drops bursts of updates. Post stage changes at once and progress at most once a second.
                if (previous == null || previous.update?.stage != state.update?.stage ||
                    previous.cancelling != state.cancelling || now - lastPostedAt >= 1_000
                ) {
                    lastPosted = state
                    lastPostedAt = now
                    post(PROGRESS_ID, progressNotification(state))
                }
            }
            is DownloadState.Finished -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                if (sawRunning) post(RESULT_ID, resultNotification(state.title, state.message, state.saved))
                stopSelf()
            }
            is DownloadState.Interrupted -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                if (sawRunning) post(RESULT_ID, resultNotification(state.title, state.message, null))
                stopSelf()
            }
            DownloadState.Idle -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun progressNotification(state: DownloadState.Running?): Notification {
        val builder = NotificationCompat.Builder(this, PROGRESS_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(state?.title ?: "Downwind")
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        when {
            state == null -> builder.setContentText("Preparing download…").setProgress(0, 0, true)
            state.cancelling -> builder.setContentText("Cancelling…").setProgress(0, 0, true)
            else -> {
                val progress = state.update?.describe(this) ?: ProgressText("Preparing download…", null)
                builder.setContentText(progress.text)
                    .setProgress(PROGRESS_MAX, ((progress.fraction ?: 0f) * PROGRESS_MAX).toInt(), progress.fraction == null)
                    .addAction(0, "Cancel", PendingIntent.getService(
                        this, 0, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ))
            }
        }
        return builder.build()
    }

    private fun resultNotification(title: String, message: String, saved: SavedDownload?): Notification {
        val open = if (saved == null) openApp() else PendingIntent.getActivity(
            this, 1,
            Intent(Intent.ACTION_VIEW).setDataAndType(saved.uri, saved.mimeType).addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK,
            ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, RESULT_CHANNEL)
            .setSmallIcon(if (saved != null) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
    }

    private fun openApp() = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun post(id: Int, notification: Notification) {
        val notifications = getSystemService(NotificationManager::class.java)
        // Without the notification permission Android hides these; the download itself is unaffected.
        if (!notifications.areNotificationsEnabled()) return
        try {
            notifications.notify(id, notification)
        } catch (_: SecurityException) {
        }
    }

    internal companion object {
        private const val TAG = "DownwindDownloads"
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
