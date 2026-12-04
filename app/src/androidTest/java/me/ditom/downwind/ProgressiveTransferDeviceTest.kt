package me.ditom.downwind

import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import me.ditom.downwind.probe.OfflineTransferCase
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferJob
import me.ditom.downwind.transfer.TransferProgress
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferResult
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProgressiveTransferDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val fixture = TransferRequest("https://transfer.invalid/fixture.mp4", 32_768, 15_000)

    @Test
    fun stagingFailuresCancellationAndRecovery() = ActivityScenario.launch(MainActivity::class.java).use {
        val initial = directories()
        success(initial, OfflineTransferCase.VALID)
        failure(initial, null, TransferFailure.INVALID_INPUT, request = fixture.copy(url = "http://transfer.invalid/fixture.mp4"))
        failure(initial, null, TransferFailure.POLICY_DENIED, request = fixture.copy(url = "https://other.invalid/fixture.mp4"))
        failure(initial, OfflineTransferCase.INTERRUPTED, TransferFailure.INTERRUPTED, writes = true)
        failure(initial, OfflineTransferCase.VALID, TransferFailure.CANCELLED, writes = true) { job -> job.cancel() }
        failure(initial, OfflineTransferCase.VALID, TransferFailure.SIZE_LIMIT, request = fixture.copy(maxBytes = 6000))
        failure(initial, OfflineTransferCase.UNKNOWN_LENGTH, TransferFailure.SIZE_LIMIT, writes = true,
            request = fixture.copy(maxBytes = 6000))
        failure(initial, OfflineTransferCase.STORAGE, TransferFailure.STORAGE)
        failure(initial, OfflineTransferCase.INVALID_MEDIA, TransferFailure.INVALID_MEDIA, writes = true)
        failure(initial, OfflineTransferCase.INCOMPLETE_MEDIA, TransferFailure.INVALID_MEDIA, writes = true)
        failure(initial, OfflineTransferCase.VALID, TransferFailure.DEADLINE, writes = true,
            request = fixture.copy(timeoutMillis = 1000)) { Thread.sleep(1100) }
        success(initial, OfflineTransferCase.UNKNOWN_LENGTH)
    }

    private fun success(initial: Set<String>, scenario: OfflineTransferCase) {
        val (result, events) = stage(fixture, scenario)
        assertTrue("$scenario gave $result", result is TransferResult.Staged)
        (result as TransferResult.Staged).use { staged ->
            assertTrue(staged.file.canonicalFile.toPath().startsWith(context.cacheDir.canonicalFile.toPath()))
            assertEquals(setOf("media.mp4"), staged.file.parentFile!!.list()!!.toSet())
            val original = context.assets.open("python-probe/media-fixtures/h264.mp4").use { it.readBytes() }
            assertArrayEquals(original, staged.file.readBytes())
            assertEquals(original.size.toLong(), staged.media.bytes)
            assertEquals(1000L, staged.media.durationMs)
            assertEquals(setOf("h264"), staged.media.codecs)
            assertEquals(original.size.toLong(), events.last().downloadedBytes)
            assertTrue(events.zipWithNext().all { (a, b) -> a.downloadedBytes < b.downloadedBytes })
            assertTrue(events.all { it.totalBytes == original.size.toLong().takeUnless { scenario == OfflineTransferCase.UNKNOWN_LENGTH } })
        }
        assertEquals(initial, directories())
        Log.i(TAG, "$scenario PASS | ${events.size} progress events, bytes=${events.last().downloadedBytes}, H.264 1000ms, cleanup")
    }

    private fun failure(
        initial: Set<String>, scenario: OfflineTransferCase?, expected: TransferFailure,
        request: TransferRequest = fixture, writes: Boolean = false, afterProgress: (TransferJob) -> Unit = {},
    ) {
        val (result, events) = stage(request, scenario ?: OfflineTransferCase.VALID, afterProgress)
        assertEquals(TransferResult.Failure(expected), result)
        assertEquals(writes, events.isNotEmpty())
        assertEquals(initial, directories())
        Log.i(TAG, "$expected PASS | scenario=${scenario ?: "input"}, bytes=${events.lastOrNull()?.downloadedBytes ?: 0}, cleanup")
    }

    private fun stage(request: TransferRequest, scenario: OfflineTransferCase, afterProgress: (TransferJob) -> Unit = {}):
        Pair<TransferResult, List<TransferProgress>> {
        val done = CountDownLatch(1)
        val job = TransferJob()
        val events = mutableListOf<TransferProgress>()
        var result: TransferResult? = null
        PythonProbe.runOfflineTransfer(context, request, scenario, job, {
            events.add(it)
            afterProgress(job)
        }) {
            result = it
            done.countDown()
        }
        if (!done.await(20, TimeUnit.SECONDS)) {
            job.cancel()
            throw AssertionError("Transfer test did not complete")
        }
        return checkNotNull(result) to events
    }

    private fun directories() = context.cacheDir.list().orEmpty().filter { it.startsWith("transfer-") }.toSet()

    private companion object { const val TAG = "DownwindTransferTest" }
}
