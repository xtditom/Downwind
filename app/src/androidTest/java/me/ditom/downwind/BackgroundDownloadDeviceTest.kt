package me.ditom.downwind

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.Collections
import me.ditom.downwind.background.DownloadService
import me.ditom.downwind.background.Downloads
import me.ditom.downwind.download.DownloadManager
import me.ditom.downwind.download.DownloadRecord
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.QueueState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the foreground service over the queue with paced offline fixtures (about 12 s of transfer per job) so
 * the test can leave the app and turn the screen off mid-transfer. No network is used.
 */
@RunWith(AndroidJUnit4::class)
class BackgroundDownloadDeviceTest {
    // A visible activity before anything runs: the Infinix freezer stops an instrumented process without one.
    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val queue = FixtureQueue(context, "queue-service-test")
    private val states = Collections.synchronizedList(mutableListOf<Timed>())
    private var stopObserving: (() -> Unit)? = null
    private var notificationsGranted = false
    private lateinit var manager: DownloadManager
    private lateinit var initial: Set<File>

    private data class Timed(val state: QueueState, val interactive: Boolean, val at: Long)

    @Before
    fun setUp() {
        notificationsGranted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        queue.directory.deleteRecursively()
        initial = staging()
        manager = queue.open(onActive = { DownloadService.start(context) })
        queue.onMain {
            Downloads.replace(manager)
            stopObserving = manager.observe { states += Timed(it, power.isInteractive, SystemClock.elapsedRealtime()) }
        }
    }

    @After
    fun tearDown() {
        queue.onMain {
            manager.state.active?.let { manager.cancel(it.id) }
            stopObserving?.invoke()
        }
        shell("input keyevent KEYCODE_WAKEUP")
        queue.await("idle") { manager.state.active == null }
        queue.onMain { Downloads.replace(null) }
        queue.delete()
        notifications.cancelAll()
        // Not revoked here: Android kills the app process when a runtime permission is revoked.
        // Restore it after the run with `pm revoke` if it was not granted before.
        Log.i(TAG, "notifications granted before the test=$notificationsGranted")
    }

    /**
     * Opt in with `-e backgroundScreenOff true`. On the Infinix X6837 the vendor freezer (`Hiber`) froze the
     * instrumented process about 4 s after the screen went off, despite the foreground service, so the run
     * hangs there. The non-instrumented internal build kept downloading with the screen off.
     */
    @Test
    fun continuesWithAppHiddenAndScreenOffAndReportsProgress() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("backgroundScreenOff") == "true")
        start("a")
        // Leave the app, then turn the screen off, as a user would mid-download.
        shell("input keyevent KEYCODE_HOME")
        SystemClock.sleep(1_000)
        shell("input keyevent KEYCODE_SLEEP")
        val offAt = SystemClock.elapsedRealtime()
        queue.await("result", 90_000) { manager.state.history.size == 1 }
        val dark = states.filter { it.at > offAt && !it.interactive }
        shell("input keyevent KEYCODE_WAKEUP")
        assertTrue("no transfer progress with the screen off", dark.any {
            it.state.active?.update?.stage == DownloadStage.TRANSFERRING
        })
        assertTrue(dark.any { it.state.active?.update?.stage == DownloadStage.PROCESSING })
        awaitServiceStopped()
        assertEquals(initial, staging())
    }

    @Test
    fun serviceStaysForTheWholeQueueAndPauseAndCancelWorkFromTheNotification() {
        val first = start("a")
        val second = queue.record("RESUMABLE_PACED", "b")
        queue.onMain { manager.add(second) }
        assertTrue(foreground())
        val progress = awaitProgressNotification()
        assertEquals(1000, progress.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertTrue(progress.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(listOf("Pause", "Cancel"), progress.actions.map { it.title.toString() })

        // The next job starts under the same service. The app stays visible: the Infinix freezer stops an
        // instrumented process once it is hidden, so hidden-app behavior is checked with the internal build.
        queue.await("the second job", 90_000) {
            manager.state.active?.id == second.id && manager.state.active?.update?.progress != null
        }
        assertTrue(foreground())
        assertTrue(notifications.activeNotifications.any { it.id == DownloadService.RESULT_ID && it.tag == first.id })

        awaitProgressNotification().actions.single { it.title.toString() == "Pause" }.actionIntent.send()
        queue.await("paused") { manager.state.active == null }
        assertEquals(JobPhase.PAUSED, queue.phase(second))
        awaitServiceStopped()
        assertTrue(notifications.activeNotifications.none { it.id == DownloadService.PROGRESS_ID })

        // Resume, then cancel from the notification.
        queue.onMain { manager.resume(second.id) }
        queue.await("running again") { manager.state.active?.update?.progress != null }
        awaitProgressNotification().actions.single { it.title.toString() == "Cancel" }.actionIntent.send()
        queue.await("cancelled") { manager.state.active == null }
        assertEquals(JobPhase.CANCELLED, queue.phase(second))
        awaitServiceStopped()
        assertEquals(1, queue.history.list().size)
        assertTrue(queue.rows.all { pending(it) != 1 })
        assertEquals(initial, staging())
    }

    /** Queues one paced job and waits until it transfers. */
    private fun start(label: String): DownloadRecord {
        val record = queue.record("RESUMABLE_PACED", label)
        queue.onMain { manager.add(record) }
        queue.await("first progress") { manager.state.active?.update?.progress != null }
        return record
    }

    /** The notification refreshes at most once a second; wait for one that offers the actions. */
    private fun awaitProgressNotification(): Notification {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < deadline) {
            notifications.activeNotifications.firstOrNull { it.id == DownloadService.PROGRESS_ID }?.notification
                ?.takeIf { (it.actions?.size ?: 0) == 2 && it.extras.getInt(Notification.EXTRA_PROGRESS) > 0 }
                ?.let { return it }
            SystemClock.sleep(100)
        }
        throw AssertionError("No progress notification")
    }

    /** The service enters the foreground asynchronously, shortly after the job starts. */
    private fun foreground(): Boolean {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        @Suppress("DEPRECATION")
        fun check() = context.getSystemService(ActivityManager::class.java).getRunningServices(20)
            .any { it.service.className == DownloadService::class.java.name && it.foreground }
        while (!check()) {
            if (SystemClock.elapsedRealtime() > deadline) return false
            SystemClock.sleep(100)
        }
        return true
    }

    private fun awaitServiceStopped() {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        @Suppress("DEPRECATION")
        fun running() = context.getSystemService(ActivityManager::class.java).getRunningServices(20)
            .any { it.service.className == DownloadService::class.java.name }
        while (running() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
        assertFalse("download service still running", running())
    }

    private fun shell(command: String) {
        instrumentation.uiAutomation.executeShellCommand(command).close()
        SystemClock.sleep(300)
    }

    private fun pending(uri: Uri): Int? =
        resolver.query(uri, arrayOf(android.provider.MediaStore.MediaColumns.IS_PENDING), null, null, null)
            ?.use { if (it.moveToFirst()) it.getInt(0) else null }

    private fun staging(): Set<File> = context.cacheDir.listFiles().orEmpty().filter {
        it.name.startsWith("transfer-") || it.name.startsWith("postprocess-")
    }.toSet()

    companion object { private const val TAG = "DownwindBackground" }
}
