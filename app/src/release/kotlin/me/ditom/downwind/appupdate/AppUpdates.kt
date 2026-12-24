package me.ditom.downwind.appupdate

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.URL
import java.util.concurrent.Executors
import me.ditom.downwind.background.Downloads
import me.ditom.downwind.presentation.NetworkSnapshot
import me.ditom.downwind.presentation.NetworkState
import me.ditom.downwind.presentation.dailyCheckDue
import me.ditom.downwind.transfer.fetchRelease

/** Where a found update stands. Downloading and installing each start only when the user asks. */
internal enum class UpdateStep { IDLE, DOWNLOADING, VERIFYING, READY, INSTALLING, CONFIRMING }

/** Why the last thing the user asked for did not happen. */
internal enum class UpdateProblem {
    OFFLINE, DOWNLOAD, STORAGE, REJECTED, BUSY, DECLINED, BLOCKED, CONFLICT, INCOMPATIBLE, INSTALL,
    /** The session was abandoned and Android still lists it. */
    NOT_ENDED,
}

private const val CHECK_NANOS = 45_000_000_000L
private const val DOWNLOAD_NANOS = 30 * 60 * 1_000_000_000L
private const val SPACE_MARGIN = 50L * 1024 * 1024
private const val GONE_CHECKS = 20
private const val GONE_WAIT_MILLIS = 250L

/**
 * The app's own updates, one for the process so that a download outlives the screen that started it. Nothing here runs
 * in the background by itself: no service and no scheduled work. Use from the main thread.
 */
internal class AppUpdates private constructor(private val app: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newCachedThreadPool()
    private val stored = app.getSharedPreferences("appupdate", Context.MODE_PRIVATE)
    private val sessions = InstallSessionStore(app)
    private val directory = File(app.noBackupFilesDir, "app-update")
    private val apk = File(directory, "update.apk")
    // Creating the download manager settles a session left by an earlier process, so it comes first.
    private val downloads = Downloads.manager(app)
    val installed: InstalledApp = installedApp(app)

    var knowledge by mutableStateOf(load())
        private set
    var checking by mutableStateOf(false)
        private set
    var step by mutableStateOf(UpdateStep.IDLE)
        private set
    var downloadedBytes by mutableLongStateOf(0L)
        private set
    var problem by mutableStateOf<UpdateProblem?>(null)
        private set
    /** Set with [UpdateProblem.REJECTED]. */
    var rejection by mutableStateOf<ApkProblem?>(null)
        private set
    var permissionNeeded by mutableStateOf(false)
        private set
    /** Android's question is here to be shown again. After a restart it is not, and only cancelling is left. */
    var canShowQuestion by mutableStateOf(false)
        private set

    // Counts download attempts; a worker whose number is no longer current stops and changes nothing.
    @Volatile
    private var attempt = 0
    private var question: Intent? = null
    private var questionShown = false
    private var screen: WeakReference<Activity>? = null

    private val installing get() = step == UpdateStep.INSTALLING || step == UpdateStep.CONFIRMING

    init {
        val session = sessions.read()
        abandonStraySessions(app, session?.id)
        if (session == null) {
            restoreDownload()
        } else {
            step = UpdateStep.CONFIRMING
            // One never handed to Android was abandoned as the app started, and takes a moment to go.
            if (!session.committed) main.post {
                whenGone(session.id) {
                    sessions.clear()
                    downloads.releaseUpdateHold()
                    restoreDownload()
                }
            }
        }
    }

    /**
     * Android removes an abandoned session a moment later and may send no result for it, so it is asked again until
     * the session is no longer listed. Only then does [ended] run; one that stays listed keeps the queue held.
     * Android can keep one while it checks the app: up to Android 12 it then ignores the abandon and may still install,
     * later it cleans up only once the check reports back. Restarting the phone stops the check.
     */
    private fun whenGone(id: Int, checks: Int = GONE_CHECKS, ended: () -> Unit) {
        // A result has ended it already, or another installation has begun.
        if (!installing && sessions.read() == null) return
        if (sessions.read().let { it != null && it.id != id }) return
        when {
            !sessionListed(app, id) -> ended()
            checks > 0 -> main.postDelayed({ whenGone(id, checks - 1, ended) }, GONE_WAIT_MILLIS)
            else -> {
                step = UpdateStep.CONFIRMING
                // Its question has been answered, or the abandon would have ended it.
                forgetQuestion()
                problem = UpdateProblem.NOT_ENDED
            }
        }
    }

    /** A file from an earlier process is verified again before it is called ready. */
    private fun restoreDownload() {
        val release = knowledge.release
        if (release == null || !apk.exists()) {
            directory.deleteRecursively()
            return
        }
        directory.listFiles()?.filter { it != apk }?.forEach { it.delete() }
        val mine = ++attempt
        step = UpdateStep.VERIFYING
        work.execute {
            val refused = verifyApk(app, apk, release, installed)
            main.post {
                if (mine != attempt) return@post
                if (refused == null) step = UpdateStep.READY else reject(refused)
            }
        }
    }

    /** The check the user asked for. */
    fun check(network: NetworkSnapshot) {
        if (checking || installing) return
        problem = null
        if (network.state == NetworkState.NONE) problem = UpdateProblem.OFFLINE else runCheck()
    }

    /**
     * The check made on opening the app: only on a validated network and at most once a day. Without a connection
     * nothing is recorded, so it is tried again next time. It downloads and installs nothing.
     */
    fun checkOnOpen(enabled: Boolean, network: NetworkSnapshot) {
        if (!enabled || network.state != NetworkState.VALIDATED || checking || installing) return
        val last = if (stored.contains(ATTEMPT)) stored.getLong(ATTEMPT, 0) else null
        if (dailyCheckDue(last, System.currentTimeMillis())) runCheck()
    }

    private fun runCheck() {
        checking = true
        stored.edit { putLong(ATTEMPT, System.currentTimeMillis()) }
        work.execute {
            val deadline = System.nanoTime() + CHECK_NANOS
            val found = try {
                discover(
                    installed,
                    feed = { read(RELEASE_FEED_URL, MAX_FEED_BYTES, deadline) },
                    manifest = { tag ->
                        read("$REPOSITORY/releases/download/$tag/$MANIFEST_NAME", MAX_MANIFEST_BYTES, deadline)
                            ?.let { jsonFields(it.decodeToString()) }
                    },
                    expired = { System.nanoTime() - deadline >= 0 },
                )
            } catch (_: RuntimeException) {
                Discovery.Failed
            }
            main.post {
                checking = false
                // A check that started before the user pressed Install has nothing to add to it.
                if (!installing) learn(knowledge.after(found, System.currentTimeMillis()))
            }
        }
    }

    private fun read(address: String, limit: Long, deadline: Long): ByteArray? = try {
        val bytes = ByteArrayOutputStream()
        fetchRelease(URL(address), limit, deadline, cancelled = { false }) { bytes }
        bytes.toByteArray()
    } catch (_: IOException) {
        null
    }

    private fun learn(next: UpdateKnowledge) {
        val replaced = next.release?.apkSha256 != knowledge.release?.apkSha256
        knowledge = next
        save(next)
        if (replaced) discardDownload()
    }

    fun download() {
        val release = knowledge.release ?: return
        if (step != UpdateStep.IDLE) return
        problem = null
        directory.mkdirs()
        // The file, then a second copy in Android's install session.
        if (directory.usableSpace < release.apkBytes * 2 + SPACE_MARGIN) {
            problem = UpdateProblem.STORAGE
            return
        }
        val mine = ++attempt
        step = UpdateStep.DOWNLOADING
        downloadedBytes = 0
        work.execute {
            val part = File(directory, "download-$mine.part")
            var failed: UpdateProblem? = null
            var refused: ApkProblem? = null
            try {
                var shownAt = 0L
                fetchRelease(
                    URL(release.apkUrl), release.apkBytes, System.nanoTime() + DOWNLOAD_NANOS,
                    cancelled = { mine != attempt },
                    progress = { bytes ->
                        val now = System.nanoTime()
                        if (now - shownAt >= 100_000_000L || bytes == release.apkBytes) {
                            shownAt = now
                            main.post { if (mine == attempt) downloadedBytes = bytes }
                        }
                    },
                ) { part.outputStream() }
                if (part.length() < release.apkBytes) throw IOException("The download ended early")
                main.post { if (mine == attempt) step = UpdateStep.VERIFYING }
                refused = verifyApk(app, part, release, installed)
            } catch (_: IOException) {
                failed = if (directory.usableSpace < SPACE_MARGIN) UpdateProblem.STORAGE else UpdateProblem.DOWNLOAD
            }
            main.post {
                if (mine != attempt) {
                    part.delete()
                    return@post
                }
                when {
                    refused != null -> {
                        part.delete()
                        reject(refused)
                    }
                    failed != null || !part.renameTo(apk) -> {
                        part.delete()
                        step = UpdateStep.IDLE
                        problem = failed ?: UpdateProblem.DOWNLOAD
                    }
                    else -> step = UpdateStep.READY
                }
            }
        }
    }

    private fun reject(why: ApkProblem) {
        discardDownload()
        rejection = why
        problem = UpdateProblem.REJECTED
    }

    /** Cancels a download in progress, or removes a finished one. */
    fun discardDownload() {
        if (installing) return
        attempt++
        apk.delete()
        step = UpdateStep.IDLE
        downloadedBytes = 0
        problem = null
    }

    /** The user's approval to install. Android asks once more before anything changes. */
    fun install() {
        val release = knowledge.release ?: return
        if (step != UpdateStep.READY) return
        problem = null
        permissionNeeded = !app.packageManager.canRequestPackageInstalls()
        if (permissionNeeded) return
        if (!downloads.holdForUpdate()) {
            problem = UpdateProblem.BUSY
            return
        }
        step = UpdateStep.INSTALLING
        forgetQuestion()
        work.execute {
            var session: Int? = null
            var refused: ApkProblem? = null
            var failed = false
            try {
                refused = verifyApk(app, apk, release, installed)
                if (refused == null) {
                    val id = createSession(app, release)
                    session = id
                    sessions.write(InstallSession(id, release.versionCode, committed = false))
                    if (!writeSession(app, id, apk, release.apkSha256)) {
                        refused = ApkProblem.DIGEST
                    } else {
                        sessions.write(InstallSession(id, release.versionCode, committed = true))
                        commitSession(app, id)
                    }
                }
            } catch (_: IOException) {
                failed = true
            } catch (_: RuntimeException) {
                failed = true
            }
            if (refused == null && !failed) return@execute
            session?.let { abandonSession(app, it) }
            main.post { settleFailedInstall(session, refused) }
        }
    }

    /** The hold ends only once the session is really gone; otherwise the user can still cancel it. */
    private fun settleFailedInstall(session: Int?, refused: ApkProblem?) {
        val ended = {
            endSession(UpdateProblem.INSTALL)
            if (refused != null) reject(refused)
        }
        if (session == null) ended() else whenGone(session, ended = ended)
    }

    /** Call only with evidence that the session is over. */
    private fun endSession(why: UpdateProblem?) {
        sessions.clear()
        forgetQuestion()
        downloads.releaseUpdateHold()
        step = if (knowledge.release != null && apk.exists()) UpdateStep.READY else UpdateStep.IDLE
        problem = why
    }

    private fun forgetQuestion() {
        question = null
        questionShown = false
        canShowQuestion = false
    }

    fun cancelInstall() {
        val session = sessions.read() ?: return endSession(null)
        problem = null
        abandonSession(app, session.id)
        whenGone(session.id) { endSession(null) }
    }

    /** A result from Android. One for a session that is not the recorded one is ignored. */
    fun onInstallStatus(result: Intent) {
        val id = result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (sessions.read()?.id != id) return
        when (result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                question = IntentCompat.getParcelableExtra(result, Intent.EXTRA_INTENT, Intent::class.java)
                canShowQuestion = question != null
                questionShown = false
                step = UpdateStep.CONFIRMING
                if (screen?.get() != null) showQuestion()
            }
            PackageInstaller.STATUS_SUCCESS -> {
                endSession(null)
                discardDownload()
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> endSession(UpdateProblem.DECLINED)
            PackageInstaller.STATUS_FAILURE_BLOCKED -> endSession(UpdateProblem.BLOCKED)
            PackageInstaller.STATUS_FAILURE_CONFLICT -> endSession(UpdateProblem.CONFLICT)
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> endSession(UpdateProblem.INCOMPATIBLE)
            PackageInstaller.STATUS_FAILURE_STORAGE -> endSession(UpdateProblem.STORAGE)
            else -> endSession(UpdateProblem.INSTALL)
        }
    }

    fun showQuestion() {
        val host = screen?.get() ?: return
        val intent = question ?: return
        questionShown = true
        try {
            host.startActivity(Intent(intent))
        } catch (_: ActivityNotFoundException) {
            problem = UpdateProblem.INSTALL
        } catch (_: SecurityException) {
            problem = UpdateProblem.INSTALL
        }
    }

    /**
     * Coming back to the app releases nothing by itself. Only a session Android no longer lists is over; one still
     * listed keeps the queue held, whether or not its question was answered.
     */
    fun onResume(activity: Activity) {
        screen = WeakReference(activity)
        if (permissionNeeded && app.packageManager.canRequestPackageInstalls()) permissionNeeded = false
        if (!installing) return
        val session = sessions.read()
        when {
            session == null -> Unit
            session.committed && !sessionListed(app, session.id) -> endSession(null)
            !questionShown && question != null -> showQuestion()
        }
    }

    fun onPause(activity: Activity) {
        if (screen?.get() === activity) screen = null
    }

    /** Android's page where the user allows Downwind to install apps. */
    fun openPermissionSettings(activity: Activity): Boolean = try {
        activity.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${app.packageName}".toUri()),
        )
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    private fun save(known: UpdateKnowledge) = stored.edit {
        putString(RESULT, known.result?.name)
        putLong(AT, known.atMillis)
        putBoolean(COMPLETE, known.complete)
        putString(PAGE, known.page?.name)
        putString(RELEASE, known.release?.let { jsonText(it.toMap()) })
    }

    /** What was kept is read with the same rules as a fresh manifest. */
    private fun load(): UpdateKnowledge {
        val result = CheckResult.entries.firstOrNull { it.name == stored.getString(RESULT, null) }
            ?: return UpdateKnowledge()
        val release = stored.getString(RELEASE, null)?.let(::jsonFields)?.let { fields ->
            (candidate("v${fields["versionName"]}", fields, installed) as? Candidate.Installable)?.release
        }
        // A found release that no longer reads as newer has been installed, or never applied here.
        if (result == CheckResult.NEWER && release == null) return UpdateKnowledge()
        return UpdateKnowledge(
            result, stored.getLong(AT, 0), release, stored.getBoolean(COMPLETE, false),
            PageReason.entries.firstOrNull { it.name == stored.getString(PAGE, null) },
        ).forInstalled(installed.versionCode)
    }

    companion object {
        private const val ATTEMPT = "attemptedAt"
        private const val RESULT = "result"
        private const val AT = "at"
        private const val COMPLETE = "complete"
        private const val PAGE = "page"
        private const val RELEASE = "release"

        @SuppressLint("StaticFieldLeak") // Holds the application context only.
        private var instance: AppUpdates? = null

        fun get(context: Context): AppUpdates {
            check(Looper.myLooper() == Looper.getMainLooper()) { "Main thread only" }
            return instance ?: AppUpdates(context.applicationContext).also { instance = it }
        }
    }
}
