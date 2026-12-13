package me.ditom.downwind

import android.media.MediaExtractor
import android.net.Uri
import android.os.Debug
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns.DISPLAY_NAME
import android.provider.MediaStore.MediaColumns.IS_PENDING
import android.provider.MediaStore.MediaColumns.MIME_TYPE
import android.provider.MediaStore.MediaColumns.RELATIVE_PATH
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicReference
import me.ditom.downwind.transfer.TransferResult
import me.ditom.downwind.storage.StagedMedia
import me.ditom.downwind.storage.MediaStaging
import me.ditom.downwind.download.DownloadStager
import me.ditom.downwind.download.DownloadCoordinator
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.media.MediaPostprocessFailure
import me.ditom.downwind.media.MediaPostprocessRequest
import me.ditom.downwind.media.MediaPostprocessResult
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.NativeMediaTools
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.storage.PublicationResult
import me.ditom.downwind.transfer.TransferJob
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MediaPostprocessingDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val libraryDir = File(context.applicationInfo.nativeLibraryDir)

    @Test fun verifiesAndPublishesBothOperations() = verifyAndPublish(leaveDemos = false)

    @Test fun leaveVerifiedDemonstrations() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("downwindPostprocessDemos") == "true")
        verifyAndPublish(leaveDemos = true)
    }

    private fun verifyAndPublish(leaveDemos: Boolean): Unit = ActivityScenario.launch(MainActivity::class.java).use {
        val retained = mutableSetOf<Uri>()
        val owned = mutableSetOf<Uri>()
        val worker = Executors.newSingleThreadExecutor()
        val pssBefore = Debug.getPss()
        try {
            val published = withFixtures { root, video, audio ->
                val processor = MediaPostprocessor(root, NativeMediaTools(libraryDir))
                val coordinator = DownloadCoordinator(worker, publisher(owned))
                val originalVideo = privateTracks(video)
                val originalAudio = privateTracks(audio)
                assertEquals(setOf("video/avc"), originalVideo.keys)
                assertEquals(setOf("audio/mp4a-latm"), originalAudio.keys)
                val sourceLevel = assertTone({ it.setDataSource(audio.absolutePath) })
                Log.i(TAG, "Source AAC ${originalAudio.values.single()} decoded=$sourceLevel")
                val merge = MediaPostprocessRequest.Merge(video, audio)
                val mp4Name = if (leaveDemos) "Downwind-Merge-Test.mp4" else "Downwind-Check-${UUID.randomUUID()}.mp4"
                val m4aName = if (leaveDemos) "Downwind-Audio-Test.m4a" else "Downwind-Check-${UUID.randomUUID()}.m4a"
                val staged = completed(processor.stage(merge))
                lateinit var mergeDigest: String
                lateinit var audioDigest: String
                lateinit var audioSaved: PublicationResult.Published
                staged.use { input ->
                    assertEquals(setOf("h264", "aac"), input.media.codecs)
                    assertEquals(1_000L, input.media.durationMs)
                    assertEquals(originalVideo + originalAudio, privateTracks(input.file))
                    mergeDigest = digest(input.file.readBytes())
                    val extract = MediaPostprocessRequest.ExtractAudio(input.file)
                    completed(processor.stage(extract)).use { output ->
                        assertEquals(setOf("aac"), output.media.codecs)
                        assertEquals(1_000L, output.media.durationMs)
                        assertEquals(originalAudio, privateTracks(output.file))
                        audioDigest = output.file.inputStream().use { digest(it.readBytes()) }
                    }
                    audioSaved = saved(submit(coordinator, processor, extract, m4aName))
                }
                assertFalse(staged.file.exists())

                // Check the publication copied the actual processed bytes before relinquishing the test inputs.
                val mergeSaved = saved(submit(coordinator, processor, merge, mp4Name))
                assertNoStaging(root)
                assertEquals(originalVideo, privateTracks(video))
                assertEquals(originalAudio, privateTracks(audio))
                listOf(Proof(mergeSaved, originalVideo + originalAudio, mergeDigest, sourceLevel),
                    Proof(audioSaved, originalAudio, audioDigest, sourceLevel))
            }
            // All job copies and original fixtures are gone. Verify the real shared URI and decode from it.
            published.forEach { proof ->
                val item = proof.publication
                assertPublished(item, proof.digest)
                val open: (MediaExtractor) -> Unit = { it.setDataSource(context, item.uri, null) }
                assertEquals(proof.tracks, PostprocessedMediaEvidence.tracks(open))
                val level = assertTone(open)
                assertEquals(proof.sourceLevel, level)
                Log.i(TAG, "Published PASS name=${item.displayName} uri=${item.uri} mime=${item.mimeType} " +
                    "bytes=${item.bytes} sha256=${proof.digest} tracks=${proof.tracks} decoded=$level")
            }
            Log.i(TAG, "Package process PSS before=$pssBefore KiB after=${Debug.getPss()} KiB")
            if (leaveDemos) retained += published.map { it.publication.uri }
        } finally {
            worker.shutdownNow()
            deleteOwned(owned - retained)
        }
    }

    @Test fun failuresCancellationTimeoutAndRecovery(): Unit = ActivityScenario.launch(MainActivity::class.java).use {
        withFixtures { root, video, audio ->
            val tools = NativeMediaTools(libraryDir)
            val processor = MediaPostprocessor(root, tools)
            val merge = MediaPostprocessRequest.Merge(video, audio)
            val corrupt = File(root, "broken.mp4").apply { writeText("Locally authored invalid media") }
            expect(MediaPostprocessFailure.MISSING_INPUT, processor.stage(MediaPostprocessRequest.Merge(video, File(root, "missing"))))
            expect(MediaPostprocessFailure.INCOMPATIBLE_INPUT, processor.stage(MediaPostprocessRequest.Merge(audio, video)))
            expect(MediaPostprocessFailure.INCOMPATIBLE_INPUT, processor.stage(MediaPostprocessRequest.ExtractAudio(video)))
            expect(MediaPostprocessFailure.INVALID_MEDIA, processor.stage(MediaPostprocessRequest.ExtractAudio(corrupt)))
            expect(MediaPostprocessFailure.STORAGE, MediaPostprocessor(File(root, "missing"), tools).stage(merge))
            assertNoStaging(root)

            val collision = NativeMediaTools(libraryDir) { builder ->
                // Force a real FFmpeg output-open failure without touching caller files.
                if (builder.isFfmpeg()) check(File(builder.command().last()).mkdir())
                builder.start()
            }
            val outputRejected = expect(MediaPostprocessFailure.FFMPEG, MediaPostprocessor(root, collision).stage(merge))
            assertNotNull(outputRejected.exitCode)
            val invalidated = NativeMediaTools(libraryDir) { builder ->
                if (builder.isFfmpeg()) {
                    // Simulate an input becoming unavailable after probing, using only the test command.
                    builder.command()[builder.command().indexOf("-i") + 1] = File(root, "removed.mp4").absolutePath
                }
                builder.start()
            }
            val failed = expect(MediaPostprocessFailure.FFMPEG, MediaPostprocessor(root, invalidated).stage(merge))
            assertNotNull(failed.exitCode)
            assertNotEquals(0, failed.exitCode)
            assertNoStaging(root)

            val child = AtomicReference<Process>()
            val started = CountDownLatch(1)
            val slow = NativeMediaTools(libraryDir) { builder ->
                val observed = builder.isFfmpeg()
                if (observed) {
                    // Throttle the local input in this test only, so cancellation strikes while the child is active.
                    builder.command().addAll(builder.command().indexOf("-i"), listOf("-readrate", "0.05"))
                }
                builder.start().also { process ->
                    if (observed) {
                        child.set(process)
                        started.countDown()
                    }
                }
            }
            val slowProcessor = MediaPostprocessor(root, slow)
            val worker = Executors.newSingleThreadExecutor()
            val owned = mutableSetOf<Uri>()
            try {
                val coordinator = DownloadCoordinator(worker, publisher(owned))
                val name = "Downwind-Check-${UUID.randomUUID()}.mp4"
                val done = CountDownLatch(1)
                val firstProgress = CountDownLatch(1)
                val terminal = AtomicReference<DownloadResult>()
                val accepted = coordinator.startPostprocessing(name, slowProcessor, merge, { update ->
                    if (update.processing != null) firstProgress.countDown()
                }) {
                    terminal.set(it)
                    done.countDown()
                } as DownloadStart.Accepted
                assertTrue(started.await(10, SECONDS))
                val running = child.get()
                assertTrue("Expected real FFmpeg progress before cancellation", firstProgress.await(8, SECONDS))
                assertTrue(running.isAlive)
                assertEquals(DownloadStart.Busy, coordinator.startPostprocessing(name, processor, merge, {}, {}))
                val cancelAt = SystemClock.elapsedRealtime()
                accepted.job.cancel()
                assertTrue(done.await(5, SECONDS))
                assertEquals(DownloadOutcome.Cancelled(), terminal.get().outcome)
                assertFalse(running.isAlive)
                assertTrue(owned.isEmpty())
                assertNoStaging(root)
                Log.i(TAG, "Cancellation during FFmpeg PASS elapsed_ms=${SystemClock.elapsedRealtime() - cancelAt} exit=${running.exitValue()}")

                child.set(null)
                val timeoutAt = SystemClock.elapsedRealtime()
                expect(MediaPostprocessFailure.DEADLINE, slowProcessor.stage(merge, TransferJob(), 1_000))
                val timedOut = checkNotNull(child.get()) { "Deadline fired before starting FFmpeg" }
                assertFalse(timedOut.isAlive)
                assertNoStaging(root)
                Log.i(TAG, "FFmpeg hard termination PASS elapsed_ms=${SystemClock.elapsedRealtime() - timeoutAt} exit=${timedOut.exitValue()}")

                val failingPublisher = MediaPublisher(resolver) { uri ->
                    owned += uri
                    assertEquals(1, pending(uri))
                    throw IOException("Simulated publication storage failure")
                }
                val rejected = submit(DownloadCoordinator(worker, failingPublisher), processor, merge, name)
                assertEquals(DownloadOutcome.PublicationFailed(PublicationResult.Failure(PublicationFailure.COPY_FAILED)),
                    rejected.outcome)
                assertNull(pending(owned.single()))
                assertNoStaging(root)
                val recovered = saved(submit(coordinator, processor, merge, name))
                assertEquals(0, pending(recovered.uri))
                assertNoStaging(root)
                Log.i(TAG, "Missing/incompatible/invalid input, staging storage, FFmpeg exit=${failed.exitCode}, " +
                    "output-open rejection with exit=${outputRejected.exitCode}, " +
                    "pending-row removal and subsequent publication PASS")
            } finally {
                worker.shutdownNow()
                deleteOwned(owned)
            }
        }
    }

    /** VP9 with Opus stays WebM, AV1 with AAC stays MP4 and Opus alone becomes Ogg, all by stream copy. */
    @Test fun copiesNewCodecPairsIntoTheirContainers(): Unit = ActivityScenario.launch(MainActivity::class.java).use {
        val owned = mutableSetOf<Uri>()
        val worker = Executors.newSingleThreadExecutor()
        try {
            withFixtures { root, h264, aac ->
                fun copy(name: String) = File(root, name).also { output ->
                    context.assets.open("python-probe/media-fixtures/$name").use { input ->
                        output.outputStream().use { input.copyTo(it) }
                    }
                }
                val vp9 = copy("vp9.webm")
                val opus = copy("opus.webm")
                val av1 = copy("av1.mp4")
                val processor = MediaPostprocessor(root, NativeMediaTools(libraryDir))
                val coordinator = DownloadCoordinator(worker, publisher(owned))
                fun publish(staged: StagedMedia, name: String, mime: String) = staged.use { output ->
                    val done = CountDownLatch(1)
                    val result = AtomicReference<DownloadResult>()
                    coordinator.start(name, DownloadStager { _, _ ->
                        TransferResult.Staged(output.file, output.media, MediaStaging.borrow(output.file.parentFile!!))
                    }, {}) {
                        result.set(it)
                        done.countDown()
                    }
                    assertTrue(done.await(35, SECONDS))
                    val item = saved(result.get())
                    assertEquals(mime, item.mimeType)
                    assertPublished(item, output.file.inputStream().use { digest(it.readBytes()) })
                    Log.i(TAG, "Published PASS name=${item.displayName} mime=${item.mimeType} bytes=${item.bytes} " +
                        "tracks=${PostprocessedMediaEvidence.tracks { it.setDataSource(context, item.uri, null) }}")
                }

                completed(processor.stage(MediaPostprocessRequest.Merge(vp9, opus))).let { merged ->
                    assertEquals(setOf("vp9", "opus"), merged.media.codecs)
                    assertEquals(setOf("video/x-vnd.on2.vp9", "audio/opus"), privateTracks(merged.file).keys)
                    publish(merged, "Downwind-Check-${UUID.randomUUID()}.webm", "video/webm")
                }
                completed(processor.stage(MediaPostprocessRequest.Merge(av1, aac))).let { merged ->
                    assertEquals(setOf("av1", "aac"), merged.media.codecs)
                    assertEquals(setOf("video/av01", "audio/mp4a-latm"), privateTracks(merged.file).keys)
                    publish(merged, "Downwind-Check-${UUID.randomUUID()}.mp4", "video/mp4")
                }
                completed(processor.stage(MediaPostprocessRequest.ExtractAudio(opus))).let { sound ->
                    assertEquals(setOf("opus"), sound.media.codecs)
                    assertEquals(setOf("audio/opus"), privateTracks(sound.file).keys)
                    publish(sound, "Downwind-Check-${UUID.randomUUID()}.opus", "audio/ogg")
                }
                expect(MediaPostprocessFailure.INCOMPATIBLE_INPUT, processor.stage(MediaPostprocessRequest.Merge(vp9, aac)))
                expect(MediaPostprocessFailure.INCOMPATIBLE_INPUT, processor.stage(MediaPostprocessRequest.Merge(h264, opus)))
                expect(MediaPostprocessFailure.INCOMPATIBLE_INPUT, processor.stage(MediaPostprocessRequest.Merge(av1, opus)))
                assertNoStaging(root)
            }
        } finally {
            worker.shutdownNow()
            deleteOwned(owned)
        }
    }

    /**
     * A Redownload replaces a retained History entry only when its file has the same SHA-256, so the same source streams
     * must give the same bytes again. Without bit-exact muxing, WebM and Ogg outputs differed on every run.
     */
    @Test fun sameSourcesGiveTheSameFileAgain(): Unit = ActivityScenario.launch(MainActivity::class.java).use {
        withFixtures { root, h264, aac ->
            fun copy(name: String) = File(root, name).also { output ->
                context.assets.open("python-probe/media-fixtures/$name").use { input ->
                    output.outputStream().use { input.copyTo(it) }
                }
            }
            val vp9 = copy("vp9.webm")
            val opus = copy("opus.webm")
            val av1 = copy("av1.mp4")
            val processor = MediaPostprocessor(root, NativeMediaTools(libraryDir))
            listOf(
                MediaPostprocessRequest.Merge(vp9, opus), MediaPostprocessRequest.Merge(h264, aac),
                MediaPostprocessRequest.Merge(av1, aac), MediaPostprocessRequest.ExtractAudio(opus),
                MediaPostprocessRequest.ExtractAudio(aac),
            ).forEach { request ->
                fun run() = completed(processor.stage(request)).use { staged -> digest(staged.file.readBytes()) }
                val first = run()
                Thread.sleep(1_100) // A timestamp written into the file would differ.
                assertEquals(request.toString(), first, run())
            }
        }
    }

    private fun <T> withFixtures(block: (File, File, File) -> T): T {
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "postprocess-fixtures-").toFile()
        try {
            fun copy(name: String) = File(root, name).also { output ->
                context.assets.open("python-probe/media-fixtures/$name").use { input ->
                    output.outputStream().use { input.copyTo(it) }
                }
            }
            return block(root, copy("h264.mp4"), copy("aac.m4a"))
        } finally {
            assertTrue(root.deleteRecursively())
            assertFalse(root.exists())
        }
    }

    private data class Proof(val publication: PublicationResult.Published,
        val tracks: Map<String, PostprocessedMediaEvidence.Track>, val digest: String,
        val sourceLevel: PostprocessedMediaEvidence.AudioLevel)

    private fun privateTracks(file: File) = PostprocessedMediaEvidence.tracks { it.setDataSource(file.absolutePath) }
    private fun assertTone(open: (MediaExtractor) -> Unit) = PostprocessedMediaEvidence.audioLevel(open).also {
        assertEquals(48_000, it.sampleRate)
        assertTrue("Expected a one-second nonsilent tone, saw $it", it.samples in 47_000..50_000 && it.rmsDbfs > -40 && it.peak > 1_000)
    }

    private fun submit(coordinator: DownloadCoordinator, processor: MediaPostprocessor, request: MediaPostprocessRequest,
        name: String): DownloadResult {
        val done = CountDownLatch(1)
        val updates = mutableListOf<DownloadUpdate>()
        val result = AtomicReference<DownloadResult>()
        val started = SystemClock.elapsedRealtime()
        var processing = -1L
        var publishing = -1L
        val accepted = coordinator.startPostprocessing(name, processor, request, { update ->
            updates += update
            if (processing < 0 && update.stage == DownloadStage.PROCESSING) processing = SystemClock.elapsedRealtime()
            if (publishing < 0 && update.stage == DownloadStage.PUBLISHING) publishing = SystemClock.elapsedRealtime()
        }) {
            result.set(it)
            done.countDown()
        } as DownloadStart.Accepted
        if (!done.await(35, SECONDS)) {
            accepted.job.cancel()
            fail("Postprocessing coordinator timed out")
        }
        val terminal = result.get()
        if (terminal.outcome is DownloadOutcome.Saved) {
            assertEquals(listOf(DownloadStage.PREPARING, DownloadStage.PROCESSING, DownloadStage.PUBLISHING),
                updates.map { it.stage }.distinct())
            val progress = updates.mapNotNull { it.processing }
            assertTrue(progress.isNotEmpty())
            assertTrue(progress.zipWithNext().all { (a, b) -> a.processedMs <= b.processedMs })
            Log.i(TAG, "Job PASS op=${request.javaClass.simpleName} processing_ms=${publishing - processing} " +
                "total_ms=${SystemClock.elapsedRealtime() - started} progress=$progress")
        }
        return terminal
    }

    private fun publisher(owned: MutableSet<Uri>) = MediaPublisher(resolver) { uri ->
        owned += uri
        resolver.openOutputStream(uri, "wt")
    }

    private fun assertPublished(item: PublicationResult.Published, sha256: String) {
        checkNotNull(resolver.query(item.uri, arrayOf(DISPLAY_NAME, MIME_TYPE, IS_PENDING, RELATIVE_PATH), null, null, null)).use {
            assertTrue(it.moveToFirst())
            assertEquals(item.displayName, it.getString(0))
            assertEquals(item.mimeType, it.getString(1))
            assertEquals(0, it.getInt(2))
            assertEquals(MediaPublisher.DESTINATION, it.getString(3))
        }
        val data = checkNotNull(resolver.openInputStream(item.uri)).use { it.readBytes() }
        assertEquals(item.bytes, data.size.toLong())
        assertEquals(sha256, digest(data))
    }

    private fun digest(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).toHexString()
    private fun pending(uri: Uri): Int? = resolver.query(uri, arrayOf(IS_PENDING), null, null, null)?.use {
        if (it.moveToFirst()) it.getInt(0) else null
    }
    private fun deleteOwned(owned: Set<Uri>) {
        owned.forEach { uri -> if (pending(uri) != null) resolver.delete(uri, null, null) }
        assertTrue(owned.all { pending(it) == null })
    }
    private fun assertNoStaging(root: File) = assertFalse(root.list().orEmpty().any { it.startsWith("postprocess-") })
    private fun ProcessBuilder.isFfmpeg() = command().first().endsWith("/libffmpeg.so")
    private fun saved(result: DownloadResult): PublicationResult.Published {
        assertFalse(result.stagingCleanupFailed)
        assertTrue("Expected publication, received $result", result.outcome is DownloadOutcome.Saved)
        return (result.outcome as DownloadOutcome.Saved).publication
    }
    private fun completed(result: MediaPostprocessResult) = (result as? MediaPostprocessResult.Completed)?.artifact
        ?: throw AssertionError("Expected staging success, received $result")
    private fun expect(reason: MediaPostprocessFailure, result: MediaPostprocessResult): MediaPostprocessResult.Failure {
        assertTrue("Expected $reason, received $result", result is MediaPostprocessResult.Failure)
        return (result as MediaPostprocessResult.Failure).also { assertEquals(reason, it.reason) }
    }

    companion object { private const val TAG = "DownwindPostprocess" }
}
