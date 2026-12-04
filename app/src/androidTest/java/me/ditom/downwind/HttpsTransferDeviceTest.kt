package me.ditom.downwind

import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.transfer.TransferJob
import me.ditom.downwind.transfer.TransferProgress
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferResult
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HttpsTransferDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun offlineTransportPolicy() = ActivityScenario.launch(MainActivity::class.java).use {
        val done = CountDownLatch(1)
        var report = ""
        PythonProbe.runOfflineHttpsChecks(context) {
            report = it
            done.countDown()
        }
        assertTrue("HTTPS policy checks did not complete", done.await(25, TimeUnit.SECONDS))
        Log.i(TAG, report)
        assertTrue(report, report.endsWith("HTTPS policy checks PASS"))
    }

    @Test
    fun controlledHttpsArtifact() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("downwindControlledHttps") == "true")
        ActivityScenario.launch(MainActivity::class.java).use {
            val initial = directories()
            val job = TransferJob()
            val done = CountDownLatch(1)
            val progress = mutableListOf<TransferProgress>()
            val start = SystemClock.elapsedRealtime()
            var firstProgress = -1L
            var result: TransferResult? = null
            val url = URI("https", "developer.mozilla.org", "/shared-assets/videos/flower.mp4", null)
            val request = TransferRequest(url.toASCIIString(), BYTES, 30_000)
            PythonProbe.runControlledHttpsTransfer(context, request, job, { event ->
                if (progress.isEmpty()) firstProgress = SystemClock.elapsedRealtime() - start
                progress += event
            }) {
                result = it
                done.countDown()
            }
            if (!done.await(35, TimeUnit.SECONDS)) {
                job.cancel()
                throw AssertionError("Controlled transfer did not complete")
            }
            val elapsed = SystemClock.elapsedRealtime() - start
            assertTrue("Controlled transfer gave $result", result is TransferResult.Staged)
            (result as TransferResult.Staged).use { staged ->
                assertEquals(setOf("media.mp4"), staged.file.parentFile!!.list()!!.toSet())
                assertEquals(BYTES, staged.file.length())
                assertEquals(BYTES, staged.media.bytes)
                assertEquals(setOf("h264", "aac"), staged.media.codecs)
                assertTrue("Unexpected duration ${staged.media.durationMs}", staged.media.durationMs in 5035L..5075L)
                val digest = MessageDigest.getInstance("SHA-256")
                staged.file.inputStream().buffered().use { input ->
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
                Log.i(TAG, "Verified private artifact bytes=$BYTES sha256=$sha256 codecs=h264,aac duration_ms=${staged.media.durationMs} " +
                    "progress_events=${progress.size} first_progress_ms=$firstProgress completed_ms=$elapsed")
            }
            assertEquals(initial, directories())
            Log.i(TAG, "Controlled HTTPS artifact and staging cleanup PASS")
        }
    }

    private fun directories() = context.cacheDir.list().orEmpty().filter { it.startsWith("transfer-") }.toSet()

    private companion object {
        const val TAG = "DownwindHttpsTest"
        const val BYTES = 1128375L
        const val SHA256 = "0cd83d944a6ca7822b4a8306cecc60a36e859b041f6702c6a1ad9ead78924451"
    }
}
