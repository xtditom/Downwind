package me.ditom.downwind

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import me.ditom.downwind.transfer.MediaInspection
import me.ditom.downwind.transfer.ProgressiveTransfer
import me.ditom.downwind.transfer.TransferException
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferJob
import me.ditom.downwind.transfer.TransferProgress
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferResult
import me.ditom.downwind.transfer.TransferRole
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProgressiveTransferTest {
    @get:Rule val cache = TemporaryFolder()
    private val valid = TransferRequest("https://transfer.invalid/video.mp4", 10, 10_000)

    @Test
    fun streamLimitIsRaisedOnlyForTheCallerThatAsksForIt() {
        val bytes = 40L * 1024 * 1024
        val request = TransferRequest("https://media.invalid/video.mp4", bytes, 30_000, bytes)
        val ordinary = ProgressiveTransfer(cache.root) { _, _, _ -> error("Unexpected engine call") }
        assertEquals(TransferResult.Failure(TransferFailure.INVALID_INPUT), ordinary.stage(request))
        var reached = false
        ProgressiveTransfer(cache.root, 30_000, 96L * 1024 * 1024) { _, _, _ ->
            reached = true
            throw TransferException(TransferFailure.INTERRUPTED)
        }.stage(request)
        assertTrue(reached)
    }

    @Test fun rejectsInvalidRequestsBeforeStagingOrCallingEngine() {
        val transfer = ProgressiveTransfer(cache.root) { _, _, _ -> error("Unexpected engine call") }
        val requests = listOf("http://a.invalid/b", "https://user@a.invalid/b", "https://a.invalid/b#fragment",
            "https://a.invalid:8080/b", "https://a.invalid", "https://a.invalid/a b", "https://a.invalid/" + "x".repeat(2048))
            .map { valid.copy(url = it) } + listOf(valid.copy(maxBytes = 0), valid.copy(timeoutMillis = 30_001))
        requests.forEach { assertEquals(TransferResult.Failure(TransferFailure.INVALID_INPUT), transfer.stage(it)) }
        assertTrue(cache.root.list().orEmpty().isEmpty())
    }

    @Test fun extendedBudgetRequiresOptInAndAnExactLength() {
        val request = valid.copy(timeoutMillis = 100_000, expectedBytes = 1)
        val ordinary = ProgressiveTransfer(cache.root) { _, _, _ -> error("Unexpected engine call") }
        assertEquals(TransferResult.Failure(TransferFailure.INVALID_INPUT), ordinary.stage(request))
        val extended = ProgressiveTransfer(cache.root, TransferRequest.MAX_TIMEOUT_MILLIS) { _, file, poll ->
            poll(TransferProgress(1, 1))
            file.writeBytes(byteArrayOf(1))
            MediaInspection(1, 1, setOf("h264"))
        }
        assertEquals(TransferResult.Failure(TransferFailure.INVALID_INPUT), extended.stage(request.copy(expectedBytes = null)))
        assertEquals(TransferResult.Failure(TransferFailure.INVALID_INPUT), extended.stage(
            request.copy(timeoutMillis = TransferRequest.MAX_TIMEOUT_MILLIS + 1)))
        (extended.stage(request) as TransferResult.Staged).close()
        assertTrue(cache.root.list().orEmpty().isEmpty())
    }

    @Test fun deniesASecondActiveJobAndRecoversAfterCancellation() {
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val engine = ProgressiveTransfer(cache.root) { _, output, poll ->
            output.writeBytes(byteArrayOf(1))
            started.countDown()
            check(resume.await(5, TimeUnit.SECONDS))
            poll(TransferProgress(1, null))
            MediaInspection(1, 1000, setOf("h264"))
        }
        val worker = Executors.newSingleThreadExecutor()
        val job = TransferJob()
        try {
            val first = worker.submit<TransferResult> { engine.stage(valid, job) }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertEquals(TransferResult.Failure(TransferFailure.BUSY), engine.stage(valid))
            job.cancel()
            resume.countDown()
            assertEquals(TransferResult.Failure(TransferFailure.CANCELLED), first.get(5, TimeUnit.SECONDS))
            assertTrue(cache.root.list().orEmpty().isEmpty())
            (engine.stage(valid) as TransferResult.Staged).use { assertTrue(it.file.exists()) }
            assertTrue(cache.root.list().orEmpty().isEmpty())
        } finally {
            resume.countDown()
            worker.shutdownNow()
        }
    }

    @Test fun surfacesStagingFailureAndRejectsMismatchedOutput() {
        val file = cache.newFile()
        val missingCache = ProgressiveTransfer(file) { _, _, _ -> error("Unexpected engine call") }
        assertEquals(TransferResult.Failure(TransferFailure.STORAGE), missingCache.stage(valid))
        val transfer = ProgressiveTransfer(cache.root) { _, output, _ ->
            output.writeBytes(byteArrayOf(1))
            MediaInspection(2, 1000, setOf("h264"))
        }
        assertEquals(TransferResult.Failure(TransferFailure.INVALID_MEDIA), transfer.stage(valid))
        assertEquals(listOf(file.name), cache.root.list().orEmpty().toList())
    }

    @Test fun validatesTheRequestedRoleAndExpectedLengthBeforeReturningStaging() {
        val transfer = ProgressiveTransfer(cache.root) { _, output, poll ->
            poll(TransferProgress(1, 2))
            output.writeBytes(byteArrayOf(1, 2))
            MediaInspection(2, 1000, setOf("aac"), m4a = true)
        }
        assertEquals(TransferResult.Failure(TransferFailure.INVALID_MEDIA),
            transfer.stage(valid.copy(role = TransferRole.VIDEO_ONLY)))
        assertEquals(TransferResult.Failure(TransferFailure.ARTIFACT_MISMATCH),
            transfer.stage(valid.copy(role = TransferRole.AUDIO_ONLY, expectedBytes = 1)))
        assertTrue(cache.root.list().orEmpty().isEmpty())
        (transfer.stage(valid.copy(role = TransferRole.AUDIO_ONLY, expectedBytes = 2)) as TransferResult.Staged).use {
            assertTrue(it.media.m4a)
        }
        assertTrue(cache.root.list().orEmpty().isEmpty())
    }
}
