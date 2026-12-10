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
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.Collections
import java.util.UUID
import me.ditom.downwind.background.BackgroundDownloads
import me.ditom.downwind.background.DownloadService
import me.ditom.downwind.background.DownloadState
import me.ditom.downwind.download.DownloadPlan
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.NativeMediaTools
import me.ditom.downwind.probe.OfflineTransferCase
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.transfer.TransferRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the background download path with paced offline fixtures (about 12 s of transfer) so the test can
 * leave the app and turn the screen off mid-transfer. No network is used.
 */
@RunWith(AndroidJUnit4::class)
class BackgroundDownloadDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val rows = Collections.synchronizedSet(mutableSetOf<Uri>())
    private val states = Collections.synchronizedList(mutableListOf<Timed>())
    private var stopObserving: (() -> Unit)? = null
    private var notificationsGranted = false
    private lateinit var initial: Set<File>

    private data class Timed(val state: DownloadState, val interactive: Boolean, val at: Long)

    @Before
    fun setUp() {
        notificationsGranted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        initial = staging()
        instrumentation.runOnMainSync {
            stopObserving = BackgroundDownloads.observe {
                states += Timed(it, power.isInteractive, SystemClock.elapsedRealtime())
            }
        }
    }

    @After
    fun tearDown() {
        instrumentation.runOnMainSync {
            BackgroundDownloads.cancel()
            stopObserving?.invoke()
        }
        shell("input keyevent KEYCODE_WAKEUP")
        rows.forEach { resolver.delete(it, null, null) }
        notifications.cancel(DownloadService.RESULT_ID)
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
    fun continuesWithAppHiddenAndScreenOffAndReportsProgress() = ActivityScenario.launch(MainActivity::class.java).use {
        assumeTrue(InstrumentationRegistry.getArguments().getString("backgroundScreenOff") == "true")
        start()
        val running = awaitState("first progress") { it is DownloadState.Running && it.update?.progress != null }
        assertTrue(foreground())
        val progress = progressNotification()
        assertEquals(1000, progress.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertTrue(progress.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(listOf("Cancel"), progress.actions.map { it.title.toString() })
        Log.i(TAG, "first progress ${(running as DownloadState.Running).update}")

        // Leave the app, then turn the screen off, as a user would mid-download.
        shell("input keyevent KEYCODE_HOME")
        SystemClock.sleep(1_000)
        shell("input keyevent KEYCODE_SLEEP")
        val offAt = SystemClock.elapsedRealtime()
        val finished = awaitState("result", 90_000) { it is DownloadState.Finished } as DownloadState.Finished
        val dark = states.filter { it.at > offAt && !it.interactive }
        Log.i(TAG, "updates with screen off=${dark.size} result=${finished.message}")
        shell("input keyevent KEYCODE_WAKEUP")

        // Progress kept arriving with the screen off, through the merge, until the file was saved.
        assertTrue("no transfer progress with the screen off", dark.any {
            (it.state as? DownloadState.Running)?.update?.stage == DownloadStage.TRANSFERRING
        })
        assertTrue(dark.any { (it.state as? DownloadState.Running)?.update?.stage == DownloadStage.PROCESSING })
        val saved = checkNotNull(finished.saved) { finished.message }
        val data = checkNotNull(resolver.openInputStream(saved.uri)).use { it.readBytes() }
        assertEquals("ftyp", data.decodeToString(4, 8))
        assertEquals("video/mp4", saved.mimeType)
        awaitServiceStopped()
        assertTrue(notifications.activeNotifications.none { it.id == DownloadService.PROGRESS_ID })
        assertTrue(notifications.activeNotifications.any { it.id == DownloadService.RESULT_ID })
        assertEquals(initial, staging())
    }

    @Test
    fun notificationCancelStopsTheJobAndCleansUp() = ActivityScenario.launch(MainActivity::class.java).use {
        start()
        awaitState("first progress") { it is DownloadState.Running && it.update?.progress != null }
        // The notification refreshes at most once a second; wait for one that shows determinate progress.
        val deadline = SystemClock.elapsedRealtime() + 10_000
        var notification = progressNotification()
        while (notification.extras.getInt(Notification.EXTRA_PROGRESS) == 0 && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(200)
            notification = progressNotification()
        }
        assertTrue(notification.extras.getInt(Notification.EXTRA_PROGRESS) > 0)
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        notification.actions.single { it.title.toString() == "Cancel" }.actionIntent.send()

        val finished = awaitState("cancellation", 30_000) { it is DownloadState.Finished } as DownloadState.Finished
        assertEquals("Download cancelled.", finished.message)
        assertEquals(null, finished.saved)
        awaitServiceStopped()
        assertTrue(rows.all { pending(it) == null })
        assertEquals(initial, staging())
    }

    private fun start() {
        val publisher = MediaPublisher(resolver) { uri ->
            rows += uri
            resolver.openOutputStream(uri, "wt")
        }
        val coordinator = PythonProbe.referenceDownloadCoordinator(publisher)
        val processor = MediaPostprocessor(context.cacheDir, NativeMediaTools(File(context.applicationInfo.nativeLibraryDir)))
        val transfer = PythonProbe.offlinePlanTransfer(context) { OfflineTransferCase.PACED }
        val plan = DownloadPlan.Merge(source("video.mp4", 15_063), source("audio.m4a", 9_334))
        var start: DownloadStart? = null
        instrumentation.runOnMainSync {
            // Observation replays the previous job's final state; consider only this job's states.
            states.clear()
            start = BackgroundDownloads.start(context, "Background test", "video/mp4") { onUpdate, onResult ->
                coordinator.start("Downwind-Background-${UUID.randomUUID()}.mp4", plan, transfer, processor,
                    90_000, onUpdate, onResult)
            }
        }
        assertTrue(start is DownloadStart.Accepted)
    }

    private fun awaitState(what: String, millis: Long = 20_000, match: (DownloadState) -> Boolean): DownloadState {
        val deadline = SystemClock.elapsedRealtime() + millis
        while (SystemClock.elapsedRealtime() < deadline) {
            synchronized(states) { states.lastOrNull { match(it.state) } }?.let { return it.state }
            SystemClock.sleep(100)
        }
        throw AssertionError("Timed out waiting for $what; last=${states.lastOrNull()}")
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

    private fun progressNotification(): Notification {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (SystemClock.elapsedRealtime() < deadline) {
            notifications.activeNotifications.firstOrNull { it.id == DownloadService.PROGRESS_ID }?.let { return it.notification }
            SystemClock.sleep(100)
        }
        throw AssertionError("No progress notification")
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

    private fun source(name: String, size: Long) = TransferRequest("https://transfer.invalid/$name", 32_768, 30_000, size)

    companion object { private const val TAG = "DownwindBackground" }
}
