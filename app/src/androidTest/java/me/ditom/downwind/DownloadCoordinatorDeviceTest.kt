package me.ditom.downwind

import android.net.Uri
import android.provider.MediaStore.MediaColumns.IS_PENDING
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import me.ditom.downwind.download.DownloadCoordinator
import me.ditom.downwind.download.DownloadJob
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadStager
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.probe.OfflineTransferCase
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.storage.PublicationResult
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferRequest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadCoordinatorDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val requestedName = "Downwind-Job-${UUID.randomUUID()}.mp4"
    private val request = TransferRequest("https://transfer.invalid/fixture.mp4", 32_768, 15_000)

    @Test
    fun offlineJobsKeepOneTerminalResultAndCleanUp(): Unit = ActivityScenario.launch(MainActivity::class.java).use {
        val initialStaging = directories()
        val owned = mutableListOf<Uri>()
        var failWrite = false
        val coordinator = PythonProbe.downloadCoordinator(MediaPublisher(resolver) { uri ->
            owned += uri
            if (failWrite) throw IOException("Simulated write open failure")
            resolver.openOutputStream(uri, "wt")
        })
        val valid = PythonProbe.offlineDownload(context, request, OfflineTransferCase.VALID)
        try {
            val short = runJob(coordinator, PythonProbe.offlineDownload(context, request, OfflineTransferCase.INTERRUPTED))
            assertEquals(DownloadOutcome.TransferFailed(TransferFailure.INTERRUPTED), short.outcome)
            assertTrue(owned.isEmpty())
            assertEquals(initialStaging, directories())

            var duplicate: DownloadStart? = null
            val duplicateCallbacks = AtomicInteger()
            val cancelledTransfer = runJob(coordinator, valid) { job, update ->
                if (update.stage == DownloadStage.TRANSFERRING && update.progress != null) {
                    duplicate = coordinator.start(requestedName, valid, { duplicateCallbacks.incrementAndGet() },
                        { duplicateCallbacks.incrementAndGet() })
                    job.cancel()
                }
            }
            assertEquals(DownloadStart.Busy, duplicate)
            assertEquals(0, duplicateCallbacks.get())
            assertEquals(DownloadOutcome.Cancelled(), cancelledTransfer.outcome)
            assertTrue(owned.isEmpty())
            assertEquals(initialStaging, directories())

            var partialCopy = 0L
            val cancelledPublication = runJob(coordinator, valid) { job, update ->
                if (update.stage == DownloadStage.PUBLISHING && (update.progress?.downloadedBytes ?: 0) > 0) {
                    partialCopy = checkNotNull(update.progress).downloadedBytes
                    job.cancel()
                }
            }
            assertTrue(partialCopy in 1 until 15_063L)
            assertEquals(DownloadOutcome.Cancelled(), cancelledPublication.outcome)
            assertEquals(1, owned.size)
            assertFalse(exists(owned.last()))
            assertEquals(initialStaging, directories())

            failWrite = true
            val failedPublication = runJob(coordinator, valid)
            assertEquals(DownloadOutcome.PublicationFailed(PublicationResult.Failure(PublicationFailure.COPY_FAILED)),
                failedPublication.outcome)
            assertEquals(2, owned.size)
            assertFalse(exists(owned.last()))
            assertEquals(initialStaging, directories())

            failWrite = false
            val updates = mutableListOf<DownloadUpdate>()
            val success = runJob(coordinator, valid, afterCompletion = DownloadJob::cancel) { _, update -> updates += update }
            assertEquals(listOf(DownloadStage.PREPARING, DownloadStage.TRANSFERRING, DownloadStage.VALIDATING,
                DownloadStage.PUBLISHING), updates.map { it.stage }.distinct())
            val bytes = updates.filter { it.stage == DownloadStage.TRANSFERRING }.mapNotNull { it.progress?.downloadedBytes }
            assertTrue(bytes.zipWithNext().all { (a, b) -> a < b })
            assertEquals(15_063L, bytes.last())
            assertEquals(15_063L, updates.last().progress?.downloadedBytes)
            assertTrue(success.outcome is DownloadOutcome.Saved)
            val publication = (success.outcome as DownloadOutcome.Saved).publication
            assertEquals(owned.last(), publication.uri)
            assertEquals(initialStaging, directories())
            val fixture = context.assets.open("python-probe/media-fixtures/h264.mp4").use { it.readBytes() }
            assertArrayEquals(fixture, checkNotNull(resolver.openInputStream(publication.uri)).use { it.readBytes() })
            checkNotNull(resolver.query(publication.uri, arrayOf(IS_PENDING), null, null, null)).use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
            assertEquals(0, duplicateCallbacks.get())
            Log.i(TAG, "Offline end-to-end PASS: transfer failure, transfer cancel, duplicate rejection, " +
                "publication cancel at $partialCopy bytes, publication failure, recovery and readable committed copy")
        } finally {
            owned.forEach { uri -> if (exists(uri)) resolver.delete(uri, null, null) }
            assertTrue(owned.none(::exists))
        }
    }

    private fun runJob(
        coordinator: DownloadCoordinator,
        stager: DownloadStager,
        afterCompletion: (DownloadJob) -> Unit = {},
        onUpdate: (DownloadJob, DownloadUpdate) -> Unit = { _, _ -> },
    ): DownloadResult {
        val ready = CountDownLatch(1)
        val done = CountDownLatch(1)
        val results = AtomicInteger()
        lateinit var job: DownloadJob
        var result: DownloadResult? = null
        val started = coordinator.start(requestedName, stager, { update ->
            if (ready.await(5, TimeUnit.SECONDS)) onUpdate(job, update)
        }) {
            result = it
            results.incrementAndGet()
            done.countDown()
        }
        assertTrue(started is DownloadStart.Accepted)
        job = (started as DownloadStart.Accepted).job
        ready.countDown()
        if (!done.await(25, TimeUnit.SECONDS)) {
            job.cancel()
            throw AssertionError("Coordinator timed out")
        }
        afterCompletion(job)
        assertEquals(1, results.get())
        return checkNotNull(result).also { assertFalse(it.stagingCleanupFailed) }
    }

    private fun exists(uri: Uri): Boolean =
        checkNotNull(resolver.query(uri, arrayOf(IS_PENDING), null, null, null)).use { it.moveToFirst() }

    private fun directories() = context.cacheDir.list().orEmpty().filter { it.startsWith("transfer-") }.toSet()

    private companion object { const val TAG = "DownwindDownloadTest" }
}
