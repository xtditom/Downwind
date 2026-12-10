package me.ditom.downwind

import android.media.MediaMetadataRetriever
import android.os.CancellationSignal
import android.provider.MediaStore.MediaColumns.IS_PENDING
import android.provider.MediaStore.MediaColumns.SIZE
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.media.MediaPostprocessRequest
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.NativeMediaTools
import me.ditom.downwind.probe.ControlledDownload
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.MediaStaging
import me.ditom.downwind.transfer.TransferProgress
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HttpsTransferDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun offlineTransportPolicy() = ActivityScenario.launch(MainActivity::class.java).use {
        MediaStaging.create(context.cacheDir, "range-fixture-").use { fixture ->
            val done = CountDownLatch(1)
            var report = ""
            PythonProbe.runOfflineHttpsChecks(context, fixture.file("large.mp4").parentFile!!) {
                report = it
                done.countDown()
            }
            assertTrue("HTTPS policy checks did not complete", done.await(55, TimeUnit.SECONDS))
            Log.i(TAG, report)
            assertTrue(report, report.endsWith("HTTPS policy checks PASS"))
            verifyRangePublication(fixture.file("large.mp4"), fixture.file("small.m4a"))
        }
    }

    private fun verifyRangePublication(video: File, audio: File) {
        val resolver = context.contentResolver
        val coordinator = PythonProbe.downloadCoordinator(MediaPublisher(resolver))
        val processor = MediaPostprocessor(context.cacheDir, NativeMediaTools(File(context.applicationInfo.nativeLibraryDir)))
        val done = CountDownLatch(1)
        var result: DownloadResult? = null
        val start = coordinator.startPostprocessing("Downwind-Range-Fixture-${UUID.randomUUID()}.mp4", processor,
            MediaPostprocessRequest.Merge(video, audio), onUpdate = {}) {
            result = it
            done.countDown()
        }
        assertTrue(start is DownloadStart.Accepted)
        if (!done.await(35, TimeUnit.SECONDS)) {
            (start as DownloadStart.Accepted).job.cancel()
            assertTrue("Range fixture job did not retire", done.await(10, TimeUnit.SECONDS))
        }
        val outcome = result?.outcome as? DownloadOutcome.Saved
            ?: throw AssertionError("Range fixture publication failed: $result")
        val uri = outcome.publication.uri
        try {
            assertFalse(checkNotNull(result).stagingCleanupFailed)
            assertTrue(video.length() > 10L * 1024 * 1024 && outcome.publication.bytes > video.length())
            checkNotNull(resolver.query(uri, arrayOf(IS_PENDING, SIZE), null, null, null)).use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
                assertEquals(outcome.publication.bytes, it.getLong(1))
            }
            val expected = PostprocessedMediaEvidence.tracks { it.setDataSource(video.path) } +
                PostprocessedMediaEvidence.tracks { it.setDataSource(audio.path) }
            assertEquals(setOf("video/avc", "audio/mp4a-latm"), expected.keys)
            assertEquals(expected, PostprocessedMediaEvidence.tracks { it.setDataSource(context, uri, null) })
            MediaMetadataRetriever().use { retriever ->
                retriever.setDataSource(context, uri)
                val frame = retriever.getFrameAtTime(500_000)
                assertNotNull(frame)
                frame?.recycle()
            }
            val level = PostprocessedMediaEvidence.audioLevel({ it.setDataSource(context, uri, null) }, sampleLimit = 44_100)
            assertTrue(level.samples > 0 && level.peak > 0)
            Log.i(TAG, "Range fixture verified video=${video.length()} audio=${audio.length()} published=${outcome.publication.bytes}")
        } finally {
            assertEquals(1, resolver.delete(uri, null, null))
        }
    }

    @Test
    fun offlineMetadataPolicyAndQualifiedFormats() = ActivityScenario.launch(MainActivity::class.java).use {
        val done = CountDownLatch(1)
        var report = ""
        PythonProbe.runMetadataPreflight(context, null, CancellationSignal()) {
            report = it
            done.countDown()
        }
        assertTrue("Metadata checks did not complete", done.await(35, TimeUnit.SECONDS))
        assertTrue(report, report.contains("Reference options PASS") && report.endsWith("Metadata preflight PASS"))
    }

    @Test
    fun controlledHttpsArtifact() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("downwindControlledHttps") == "true")
        ActivityScenario.launch(MainActivity::class.java).use {
            val initial = directories()
            val done = CountDownLatch(1)
            val progress = mutableListOf<TransferProgress>()
            var result: DownloadResult? = null
            val start = ControlledDownload.start(context, { update ->
                if (update.stage == DownloadStage.TRANSFERRING) update.progress?.let(progress::add)
            }) {
                result = it
                done.countDown()
            }
            assertTrue(start is DownloadStart.Accepted)
            if (!done.await(45, TimeUnit.SECONDS)) {
                (start as DownloadStart.Accepted).job.cancel()
                throw AssertionError("Controlled transfer did not complete")
            }
            assertTrue("Controlled operation gave $result", result?.outcome is DownloadOutcome.Saved)
            val saved = (result?.outcome as DownloadOutcome.Saved).publication
            assertFalse(checkNotNull(result).stagingCleanupFailed)
            assertEquals(BYTES, saved.bytes)
            assertEquals("video/mp4", saved.mimeType)
            checkNotNull(context.contentResolver.query(saved.uri, arrayOf(IS_PENDING, SIZE), null, null, null)).use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
                assertEquals(BYTES, it.getLong(1))
            }
            val digest = MessageDigest.getInstance("SHA-256")
            checkNotNull(context.contentResolver.openInputStream(saved.uri)).use { input ->
                val buffer = ByteArray(65536)
                var count = input.read(buffer)
                while (count != -1) {
                    digest.update(buffer, 0, count)
                    count = input.read(buffer)
                }
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            assertEquals(SHA256, sha256)
            assertTrue(progress.isNotEmpty() && progress.first().downloadedBytes > 0)
            assertTrue(progress.zipWithNext().all { (a, b) -> a.downloadedBytes < b.downloadedBytes })
            assertTrue(progress.all { it.totalBytes == BYTES })
            assertEquals(BYTES, progress.last().downloadedBytes)
            assertEquals(initial, directories())
            Log.i(TAG, "Controlled HTTPS published artifact and staging cleanup PASS uri=${saved.uri} sha256=$sha256")
        }
    }

    private fun directories() = context.cacheDir.list().orEmpty().filter { it.startsWith("transfer-") }.toSet()

    private companion object {
        const val TAG = "DownwindHttpsTest"
        const val BYTES = 1128375L
        const val SHA256 = "0cd83d944a6ca7822b4a8306cecc60a36e859b041f6702c6a1ad9ead78924451"
    }
}
