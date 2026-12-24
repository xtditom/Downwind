package me.ditom.downwind

import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.CancellationSignal
import android.os.SystemClock
import android.provider.MediaStore.MediaColumns.IS_PENDING
import android.provider.MediaStore.MediaColumns.RELATIVE_PATH
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import me.ditom.downwind.download.DownloadCoordinator
import me.ditom.downwind.download.DownloadJob
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadPlan
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadTransfer
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.media.MediaPostprocessFailure
import me.ditom.downwind.media.MediaPostprocessResult
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.NativeMediaTools
import me.ditom.downwind.probe.OfflineTransferCase
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.storage.PublicationResult
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferRole
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class MultistreamDownloadDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val nativeDir = File(context.applicationInfo.nativeLibraryDir)
    private val video = source("video.mp4", 15_063)
    private val audio = source("audio.m4a", 9_334)
    private val audioMp4 = source("audio.mp4", 9_354)
    private val combined = source("combined.mp4", 24_288)
    private val merge = DownloadPlan.Merge(video, audio)
    private val roles = listOf(TransferRole.VIDEO_ONLY, TransferRole.AUDIO_ONLY)

    @Test fun offlineListingSelectionTransfersAndPublishesVerifiedMedia() = onDevice { initial, rows ->
        val listing = JSONObject(replayListing("available"))
        assertEquals("ok", listing.getString("status"))
        assertEquals("DwFixture01", listing.getString("video_id"))
        assertEquals("Local metadata fixture [link omitted]", listing.getString("title"))
        assertEquals(42, listing.getInt("duration"))
        assertEquals(4, listing.getInt("format_count"))
        assertFalse(listing.toString().contains("media.invalid"))

        val formats = listing.getJSONArray("formats")
        fun selected(id: String, kind: String, file: String): TransferRequest {
            val row = (0 until formats.length()).map(formats::getJSONObject)
                .single { it.optString("format_id") == id }
            require(row.getString("kind") == kind && row.getString("protocol") == "https")
            require(row.getString("container") in setOf("mp4", "m4a"))
            require(if (kind == "audio_only") row.isNull("video_codec") else row.getString("video_codec").startsWith("avc1."))
            require(if (kind == "video_only") row.isNull("audio_codec") else row.getString("audio_codec") == "mp4a.40.2")
            require(row.getString("size_kind") == "exact")
            // Only the fixed fixture selection crosses into the offline transfer adapter.
            return source(file, row.getLong("size_bytes"))
        }
        assertThrows(IllegalArgumentException::class.java) { selected("251", "audio_only", "audio.m4a") }
        assertThrows(NoSuchElementException::class.java) { selected("999", "combined", "combined.mp4") }
        val combined = selected("18", "combined", "combined.mp4")
        val video = selected("136", "video_only", "video.mp4")
        val audio = selected("140", "audio_only", "audio.m4a")
        val plans = listOf(DownloadPlan.Progressive(combined), DownloadPlan.Merge(video, audio),
            DownloadPlan.SaveAudio(audio), DownloadPlan.ExtractAudio(combined))
        val coordinator = PythonProbe.downloadCoordinator(publisher(rows))
        val processor = MediaPostprocessor(context.cacheDir, NativeMediaTools(nativeDir))
        val local = PythonProbe.offlinePlanTransfer(context)
        val audioTracks = fixtureTracks("aac.m4a")
        val combinedTracks = fixtureTracks("h264.mp4") + audioTracks
        for (plan in plans) {
            val observed = execute(coordinator, processor, plan, local)
            val progress = observed.updates.filter { it.stream != null }.mapNotNull { it.progress }
            val bytes = plan.sources().sumOf { checkNotNull(it.expectedBytes) }
            assertEquals(bytes, progress.last().downloadedBytes)
            assertTrue(progress.zipWithNext().all { (a, b) -> a.downloadedBytes <= b.downloadedBytes })
            assertEquals(plan is DownloadPlan.Merge || plan is DownloadPlan.ExtractAudio,
                observed.updates.any { it.stage == DownloadStage.PROCESSING })
            val saved = if (plan.outputMime == "audio/mp4") assertPublished(observed, audioTracks, "M4A ", initial)
                else assertPublished(observed, combinedTracks, "isom", initial)
            if (plan is DownloadPlan.Progressive) assertArrayEquals(fixture("combined.mp4"), saved)
            if (plan is DownloadPlan.SaveAudio) assertArrayEquals(fixture("aac.m4a"), saved)
        }

        val savedRows = rows.toSet()
        val cancelled = execute(coordinator, processor, plans[1], local) { job, update ->
            if (update.stream == TransferRole.AUDIO_ONLY && update.stage == DownloadStage.TRANSFERRING) job.cancel()
        }
        assertEquals(DownloadOutcome.Cancelled(), cancelled.result.outcome)
        val denied = execute(coordinator, processor,
            DownloadPlan.Progressive(combined.copy(url = "https://other.invalid/combined.mp4")), local)
        assertEquals(DownloadOutcome.TransferFailed(TransferFailure.POLICY_DENIED, TransferRole.COMBINED), denied.result.outcome)
        val mismatch = execute(coordinator, processor, DownloadPlan.Merge(video, combined), local)
        assertEquals(DownloadOutcome.TransferFailed(TransferFailure.INVALID_MEDIA, TransferRole.AUDIO_ONLY), mismatch.result.outcome)
        assertEquals(savedRows, rows)
        assertEquals(initial, staging())
    }

    @Test fun offlineListingRejectsMalformedRestrictedAndDisallowedMetadata() = onDevice { _, rows ->
        val unavailable = JSONObject(replayListing("unavailable"))
        assertEquals(0, unavailable.getInt("format_count"))
        assertEquals(0, unavailable.getJSONArray("formats").length())
        val malformed = JSONObject(replayListing("malformed"))
        assertEquals(0, malformed.getInt("format_count"))
        assertEquals(0, malformed.getJSONArray("formats").length())
        assertEquals("Metadata preflight FAIL | player_request_refused", replayListing("restricted"))
        assertEquals("Metadata preflight FAIL | destination_denied", replayListing("disallowed"))
        assertTrue(rows.isEmpty())
    }

    private fun replayListing(fixture: String): String {
        val cancellation = CancellationSignal()
        val done = CountDownLatch(1)
        val result = AtomicReference<String>()
        PythonProbe.runOfflineListing(context, fixture, cancellation) {
            result.set(it)
            done.countDown()
        }
        if (!done.await(35, SECONDS)) {
            cancellation.cancel()
            throw AssertionError("Offline metadata replay timed out")
        }
        return checkNotNull(result.get())
    }

    @Test fun allPlansUseRealOfflineTransfersAndPublishVerifiedMedia() = onDevice { initial, rows ->
        val videoTracks = fixtureTracks("h264.mp4")
        val audioTracks = fixtureTracks("aac.m4a")
        var ffmpegStarts = 0
        val runner = NativeMediaTools(nativeDir) { builder ->
            if (builder.isFfmpeg()) ++ffmpegStarts
            builder.start()
        }
        val processor = MediaPostprocessor(context.cacheDir, runner)
        val coordinator = PythonProbe.downloadCoordinator(publisher(rows))
        val startedRoles = mutableListOf<TransferRole>()
        val local = PythonProbe.offlinePlanTransfer(context)
        val transfer = DownloadTransfer { request, job, update ->
            startedRoles += request.role
            local.stage(request, job, update)
        }

        val merged = execute(coordinator, processor, merge, transfer)
        assertEquals(roles, startedRoles)
        assertEquals(listOf(DownloadStage.PREPARING, DownloadStage.TRANSFERRING, DownloadStage.VALIDATING,
            DownloadStage.TRANSFERRING, DownloadStage.VALIDATING, DownloadStage.PROCESSING, DownloadStage.PUBLISHING),
            merged.updates.map { it.stage }.fold(mutableListOf<DownloadStage>()) { stages, stage ->
                stages.apply { if (lastOrNull() != stage) add(stage) }
            })
        val progress = merged.updates.filter { it.stream != null }
        assertTrue(progress.all { it.progress?.totalBytes == 24_397L })
        assertTrue(progress.zipWithNext().all { (a, b) -> a.progress!!.downloadedBytes <= b.progress!!.downloadedBytes })
        assertEquals(24_397L, progress.last().progress?.downloadedBytes)
        assertEquals(15_063L, progress.last { it.stream == TransferRole.VIDEO_ONLY }.streamProgress?.downloadedBytes)
        assertEquals(9_334L, progress.last().streamProgress?.downloadedBytes)
        assertPublished(merged, videoTracks + audioTracks, "isom", initial)

        val unknown = PythonProbe.offlinePlanTransfer(context) { request ->
            if (request.role == TransferRole.AUDIO_ONLY) OfflineTransferCase.UNKNOWN_LENGTH else OfflineTransferCase.VALID
        }
        val unknownMerge = execute(coordinator, processor, DownloadPlan.Merge(video, audio.copy(expectedBytes = null)), unknown)
        val unknownProgress = unknownMerge.updates.filter { it.stream != null }
        assertTrue(unknownProgress.dropLast(1).all { it.progress?.totalBytes == null })
        assertEquals(24_397L, unknownProgress.last().progress?.totalBytes)
        assertEquals(24_397L, unknownProgress.last().progress?.downloadedBytes)
        assertPublished(unknownMerge, videoTracks + audioTracks, "isom", initial)

        val original = execute(coordinator, processor, DownloadPlan.SaveAudio(audio), transfer)
        assertFalse(original.updates.any { it.stage == DownloadStage.PROCESSING })
        assertArrayEquals(fixture("aac.m4a"), assertPublished(original, audioTracks, "M4A ", initial))
        assertEquals(2, ffmpegStarts)

        val remuxed = execute(coordinator, processor, DownloadPlan.SaveAudio(audioMp4), transfer)
        assertTrue(remuxed.updates.any { it.stage == DownloadStage.PROCESSING })
        assertPublished(remuxed, audioTracks, "M4A ", initial)

        val extracted = execute(coordinator, processor, DownloadPlan.ExtractAudio(combined), transfer)
        assertTrue(extracted.updates.any { it.stage == DownloadStage.PROCESSING })
        assertPublished(extracted, audioTracks, "M4A ", initial)

        val progressive = execute(coordinator, processor, DownloadPlan.Progressive(combined), transfer,
            afterResult = DownloadJob::cancel)
        assertFalse(progressive.updates.any { it.stage == DownloadStage.PROCESSING })
        assertArrayEquals(fixture("combined.mp4"), assertPublished(progressive, videoTracks + audioTracks, "isom", initial))
        assertEquals(4, ffmpegStarts)
        assertEquals(6, rows.size)
        Log.i(TAG, "Progress PASS video=15063 audio=9334 aggregate=24397 unknown_until_validated=true " +
            "m4a_passthrough=true aac_mp4_remux=true native_ffmpeg_launches=$ffmpegStarts")
    }

    @Test fun transferFailuresCancellationAndSharedDeadlineCleanEveryInput() = onDevice { initial, rows ->
        val clock = AtomicLong()
        val coordinator = PythonProbe.downloadCoordinator(publisher(rows), clock::get)
        val processor = MediaPostprocessor(context.cacheDir, NativeMediaTools(nativeDir))
        val started = mutableListOf<TransferRole>()
        val secondInputCounts = mutableListOf<Int>()
        fun fault(role: TransferRole? = null): DownloadTransfer {
            val adapter = PythonProbe.offlinePlanTransfer(context) { request ->
                if (request.role == role) OfflineTransferCase.INTERRUPTED else OfflineTransferCase.VALID
            }
            return DownloadTransfer { request, job, update ->
                started += request.role
                if (request.role == TransferRole.AUDIO_ONLY) secondInputCounts += (staging() - initial).size
                adapter.stage(request, job, update)
            }
        }

        val first = execute(coordinator, processor, merge, fault(TransferRole.VIDEO_ONLY))
        assertEquals(DownloadOutcome.TransferFailed(TransferFailure.INTERRUPTED, TransferRole.VIDEO_ONLY), first.result.outcome)
        assertEquals(listOf(TransferRole.VIDEO_ONLY), started)
        assertEquals(initial, staging())

        started.clear()
        val second = execute(coordinator, processor, merge, fault(TransferRole.AUDIO_ONLY))
        assertEquals(DownloadOutcome.TransferFailed(TransferFailure.INTERRUPTED, TransferRole.AUDIO_ONLY), second.result.outcome)
        assertEquals(roles, started)
        assertEquals(listOf(1), secondInputCounts)
        assertEquals(initial, staging())

        started.clear()
        val between = execute(coordinator, processor, merge, fault()) { job, update ->
            if (update.stream == TransferRole.AUDIO_ONLY && update.stage == DownloadStage.TRANSFERRING) job.cancel()
        }
        assertEquals(DownloadOutcome.Cancelled(), between.result.outcome)
        assertEquals(listOf(TransferRole.VIDEO_ONLY), started)
        assertEquals(initial, staging())

        started.clear()
        val duplicate = AtomicReference<DownloadStart>()
        val during = execute(coordinator, processor, merge, fault()) { job, update ->
            if (update.stream == TransferRole.AUDIO_ONLY && update.stage == DownloadStage.TRANSFERRING &&
                (update.streamProgress?.downloadedBytes ?: 0) in 1 until 9_334L) {
                duplicate.set(coordinator.start(testName(merge), merge, fault(), processor, onUpdate = {}, onResult = {}))
                job.cancel()
            }
        }
        assertEquals(DownloadStart.Busy, duplicate.get())
        assertEquals(DownloadOutcome.Cancelled(), during.result.outcome)
        assertEquals(roles, started)
        assertEquals(initial, staging())

        started.clear()
        val expired = execute(coordinator, processor, merge, fault(), timeoutMillis = 5_000) { _, update ->
            if (update.stream == TransferRole.VIDEO_ONLY && update.stage == DownloadStage.VALIDATING) {
                clock.set(4_900_000_000L)
            }
            if (update.stream == TransferRole.AUDIO_ONLY && (update.streamProgress?.downloadedBytes ?: 0) > 0) {
                clock.set(5_000_000_000L)
            }
        }
        assertEquals(DownloadOutcome.TransferFailed(TransferFailure.DEADLINE, TransferRole.AUDIO_ONLY), expired.result.outcome)
        assertEquals(roles, started)
        assertTrue(secondInputCounts.all { it == 1 })
        assertEquals(initial, staging())
        assertTrue(rows.isEmpty())

        val mismatch = execute(coordinator, processor, DownloadPlan.SaveAudio(video), fault())
        assertEquals(DownloadOutcome.TransferFailed(TransferFailure.INVALID_MEDIA, TransferRole.AUDIO_ONLY), mismatch.result.outcome)
        assertEquals(initial, staging())
        assertTrue(rows.isEmpty())
        val recovered = execute(coordinator, processor, merge, fault())
        assertTrue(recovered.result.outcome is DownloadOutcome.Saved)
        assertEquals(initial, staging())
        Log.i(TAG, "Transfer lifecycle PASS first/second failure, cancel before/during second, busy, role mismatch, " +
            "second-stream deadline at 5000 ms with 4900 ms consumed by first (injected clock), cleanup and recovery")
    }

    @Test fun processingAndPublicationFailuresKeepCommitPoint() = onDevice { initial, rows ->
        val clock = AtomicLong()
        val normal = MediaPostprocessor(context.cacheDir, NativeMediaTools(nativeDir))
        val coordinator = PythonProbe.downloadCoordinator(publisher(rows), clock::get)
        val local = PythonProbe.offlinePlanTransfer(context)
        val child = AtomicReference<Process>()
        val slowed = MediaPostprocessor(context.cacheDir, NativeMediaTools(nativeDir) { builder ->
            if (!builder.isFfmpeg()) builder.start() else {
                builder.command().addAll(builder.command().indexOf("-i"), listOf("-readrate", "0.05"))
                builder.start().also(child::set)
            }
        })
        var liveOnCancel = false
        val cancelledProcessing = execute(coordinator, slowed, merge, local) { job, update ->
            if (update.processing != null) {
                liveOnCancel = child.get()?.isAlive == true
                job.cancel()
            }
        }
        assertEquals(DownloadOutcome.Cancelled(), cancelledProcessing.result.outcome)
        assertTrue(liveOnCancel)
        assertFalse(child.get().isAlive)
        assertEquals(initial, staging())
        assertTrue(rows.isEmpty())

        val blocked = MediaPostprocessor(context.cacheDir, NativeMediaTools(nativeDir) { builder ->
            if (builder.isFfmpeg()) check(File(builder.command().last()).mkdir())
            builder.start()
        })
        val failedProcessing = execute(coordinator, blocked, merge, local)
        val processFailure = failedProcessing.result.outcome as DownloadOutcome.PostprocessingFailed
        assertEquals(MediaPostprocessFailure.FFMPEG, processFailure.failure.reason)
        assertEquals(initial, staging())
        assertTrue(rows.isEmpty())

        val failedPublish = MediaPublisher(resolver) { uri ->
            rows += uri
            throw IOException("Simulated provider open failure")
        }
        val failed = execute(PythonProbe.downloadCoordinator(failedPublish), normal, merge, local)
        assertEquals(DownloadOutcome.PublicationFailed(PublicationResult.Failure(PublicationFailure.COPY_FAILED)),
            failed.result.outcome)
        assertNull(pending(rows.last()))
        assertEquals(initial, staging())

        var hiddenAtCancel = false
        val cancelled = execute(coordinator, normal, merge, local) { job, update ->
            if (update.stage == DownloadStage.PUBLISHING && (update.progress?.downloadedBytes ?: 0) > 0) {
                val uri = rows.last()
                hiddenAtCancel = pending(uri) == 1 && pending(uri, "$IS_PENDING = 0") == null
                job.cancel()
            }
        }
        assertEquals(DownloadOutcome.Cancelled(), cancelled.result.outcome)
        assertTrue(hiddenAtCancel)
        assertNull(pending(rows.last()))
        assertEquals(initial, staging())

        val expired = execute(coordinator, normal, merge, local, timeoutMillis = 5_000) { _, update ->
            if (update.stage == DownloadStage.PUBLISHING && (update.progress?.downloadedBytes ?: 0) > 0) {
                clock.set(5_000_000_000L)
            }
        }
        assertEquals(DownloadOutcome.PublicationFailed(PublicationResult.Failure(PublicationFailure.DEADLINE)),
            expired.result.outcome)
        assertNull(pending(rows.last()))
        assertEquals(initial, staging())

        val recovered = execute(coordinator, normal, merge, local, afterResult = DownloadJob::cancel)
        assertPublished(recovered, fixtureTracks("h264.mp4") + fixtureTracks("aac.m4a"), "isom", initial)
        Log.i(TAG, "Processing/publication lifecycle PASS actual FFmpeg cancel/exit=${child.get().exitValue()}, " +
            "output collision, simulated open failure, pending-only cancellation, shared deadline and late cancel after save")
    }

    @Test fun preservesInputsWhenChildExitIsUnconfirmed() = onDevice { initial, rows ->
        val processor = MediaPostprocessor(context.cacheDir, NativeMediaTools(nativeDir) { builder ->
            if (!builder.isFfmpeg()) builder.start() else object : Process() {
                override fun getOutputStream() = ByteArrayOutputStream()
                override fun getInputStream() = ByteArrayInputStream(ByteArray(0))
                override fun getErrorStream() = ByteArrayInputStream(ByteArray(8193))
                override fun waitFor(): Int = error("Unexpected unbounded wait")
                override fun waitFor(timeout: Long, unit: java.util.concurrent.TimeUnit) = false
                override fun exitValue(): Int = throw IllegalThreadStateException()
                override fun destroy() = throw UnsupportedOperationException()
                override fun isAlive() = true
            }
        })
        val coordinator = PythonProbe.downloadCoordinator(publisher(rows))
        val adapter = PythonProbe.offlinePlanTransfer(context)
        try {
            val result = execute(coordinator, processor, merge, adapter).result
            assertEquals(DownloadOutcome.PostprocessingFailed(MediaPostprocessResult.Failure(
                MediaPostprocessFailure.CLEANUP, inputReleaseUnconfirmed = true)), result.outcome)
            assertTrue(result.stagingCleanupFailed)
            val kept = staging() - initial
            assertEquals(2, kept.count { it.name.startsWith("transfer-") })
            assertEquals(1, kept.count { it.name.startsWith("postprocess-") })
            assertEquals(DownloadStart.Unavailable,
                coordinator.start(testName(merge), merge, adapter, processor, onUpdate = {}, onResult = {}))
            assertTrue(rows.isEmpty())
            Log.i(TAG, "Simulated unconfirmed child exit PASS both staged inputs and output work directory retained")
        } finally {
            // The only unconfirmed child in this test was a fake Process. Remove its owned test files.
            (staging() - initial).forEach { assertTrue(it.deleteRecursively()) }
        }
    }

    private data class Observed(val result: DownloadResult, val updates: List<DownloadUpdate>)

    private fun execute(
        coordinator: DownloadCoordinator,
        processor: MediaPostprocessor,
        plan: DownloadPlan,
        transfer: DownloadTransfer,
        timeoutMillis: Long = 30_000,
        afterResult: (DownloadJob) -> Unit = {},
        onUpdate: (DownloadJob, DownloadUpdate) -> Unit = { _, _ -> },
    ): Observed {
        val ready = CountDownLatch(1)
        val done = CountDownLatch(1)
        val updates = mutableListOf<DownloadUpdate>()
        val started = SystemClock.elapsedRealtime()
        lateinit var job: DownloadJob
        var result: DownloadResult? = null
        val accepted = coordinator.start(testName(plan), plan, transfer, processor, timeoutMillis, { update ->
            updates += update
            if (ready.await(5, SECONDS)) onUpdate(job, update)
        }) { terminal ->
            result = terminal
            done.countDown()
        } as DownloadStart.Accepted
        job = accepted.job
        ready.countDown()
        if (!done.await(36, SECONDS)) {
            job.cancel()
            throw AssertionError("Plan did not finish")
        }
        afterResult(job)
        val observed = Observed(checkNotNull(result), updates.toList())
        Log.i(TAG, "Plan ${plan.javaClass.simpleName} elapsed_ms=${SystemClock.elapsedRealtime() - started} " +
            "result=${observed.result}")
        return observed
    }

    private fun assertPublished(observed: Observed, tracks: Map<String, PostprocessedMediaEvidence.Track>,
        brand: String, initial: Set<File>): ByteArray {
        assertEquals(initial, staging())
        assertFalse(observed.result.stagingCleanupFailed)
        val item = (observed.result.outcome as DownloadOutcome.Saved).publication
        assertEquals(if (tracks.containsKey("video/avc")) "video/mp4" else "audio/mp4", item.mimeType)
        checkNotNull(resolver.query(item.uri, arrayOf(IS_PENDING, RELATIVE_PATH), null, null, null)).use {
            assertTrue(it.moveToFirst())
            assertEquals(0, it.getInt(0))
            assertEquals(MediaPublisher.DESTINATION, it.getString(1))
        }
        val data = checkNotNull(resolver.openInputStream(item.uri)).use { it.readBytes() }
        assertEquals(item.bytes, data.size.toLong())
        assertEquals("ftyp", data.decodeToString(4, 8))
        assertEquals(brand, data.decodeToString(8, 12))
        val open: (MediaExtractor) -> Unit = { it.setDataSource(context, item.uri, null) }
        assertEquals(tracks, PostprocessedMediaEvidence.tracks(open))
        val extractor = MediaExtractor()
        try {
            open(extractor)
            for (index in 0 until extractor.trackCount) {
                assertTrue(extractor.getTrackFormat(index).getLong(MediaFormat.KEY_DURATION) in 990_000L..1_024_000L)
            }
        } finally {
            extractor.release()
        }
        val audio = PostprocessedMediaEvidence.audioLevel(open)
        assertEquals(48_128L, audio.samples)
        assertEquals(48_000, audio.sampleRate)
        assertEquals(4_304, audio.peak)
        assertEquals(-21.0897, audio.rmsDbfs, 0.02)
        Log.i(TAG, "Verified ${item.uri} $brand bytes=${item.bytes} decoded=$audio")
        return data
    }

    private fun fixtureTracks(name: String): Map<String, PostprocessedMediaEvidence.Track> =
        context.assets.openFd("python-probe/media-fixtures/$name").use { fd ->
            PostprocessedMediaEvidence.tracks { it.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length) }
        }

    private fun fixture(name: String) = context.assets.open("python-probe/media-fixtures/$name").use { it.readBytes() }
    private fun publisher(rows: MutableSet<Uri>) = MediaPublisher(resolver) { uri ->
        rows += uri
        resolver.openOutputStream(uri, "wt")
    }
    private fun pending(uri: Uri, filter: String? = null): Int? =
        resolver.query(uri, arrayOf(IS_PENDING), filter, null, null)?.use { if (it.moveToFirst()) it.getInt(0) else null }

    private fun onDevice(block: (Set<File>, MutableSet<Uri>) -> Unit): Unit =
        ActivityScenario.launch(MainActivity::class.java).use {
            val rows = mutableSetOf<Uri>()
            val initial = staging()
            try {
                block(initial, rows)
            } finally {
                rows.forEach { if (pending(it) != null) resolver.delete(it, null, null) }
                assertTrue(rows.all { pending(it) == null })
                assertEquals(initial, staging())
            }
        }

    private fun staging(): Set<File> = context.cacheDir.listFiles().orEmpty().filter {
        it.name.startsWith("transfer-") || it.name.startsWith("postprocess-")
    }.toSet()

    private fun testName(plan: DownloadPlan) = "Downwind-Multistream-${UUID.randomUUID()}." +
        if (plan.outputMime == "audio/mp4") "m4a" else "mp4"

    private fun source(name: String, size: Long) = TransferRequest("https://transfer.invalid/$name", 32_768, 15_000, size)
    private fun ProcessBuilder.isFfmpeg() = command().first().endsWith("/libffmpeg.so")

    companion object { private const val TAG = "DownwindMultistream" }
}
