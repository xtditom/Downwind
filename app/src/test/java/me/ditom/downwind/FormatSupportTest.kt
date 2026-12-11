package me.ditom.downwind

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import me.ditom.downwind.download.DownloadPlan
import me.ditom.downwind.engine.AudioCodec
import me.ditom.downwind.engine.VideoCodec
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.media.MediaTool
import me.ditom.downwind.media.NativeMediaTools
import me.ditom.downwind.storage.PublicationName
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatSupportTest {
    private val source = TransferRequest("https://media.invalid/a", 1, 30_000, 1)

    @Test
    fun eachChoiceNamesAContainerThatHoldsItsStreamsUnchanged() {
        val choices = listOf(
            YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.H264, 720, 30),
            YouTubeFormat(AudioCodec.HE_AAC, VideoCodec.H264, 1080, 60),
            YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.AV1, 2160, 60),
            YouTubeFormat(AudioCodec.OPUS, VideoCodec.VP9, 1440, 30),
            YouTubeFormat(AudioCodec.AAC_LC),
            YouTubeFormat(AudioCodec.OPUS),
        )
        // The first, second and fifth names are the ones earlier builds resume under.
        assertEquals(
            listOf("720p-aac-lc.mp4", "1080p60-he-aac.mp4", "2160p60-av1-aac-lc.mp4", "1440p-vp9-opus.webm",
                "aac-lc.m4a", "opus.opus"),
            choices.map { it.filenameSuffix },
        )
        choices.forEach {
            assertEquals(it.mimeType, PublicationName.parse("Downwind-id-${it.filenameSuffix}")?.mimeType)
        }
    }

    @Test
    fun plansAndRolesFollowTheContainer() {
        assertEquals("video/webm", DownloadPlan.Merge(source, source, webm = true).outputMime)
        assertEquals("video/mp4", DownloadPlan.Merge(source, source).outputMime)
        assertEquals("audio/ogg", DownloadPlan.SaveAudio(source, opus = true).outputMime)
        assertEquals("audio/mp4", DownloadPlan.SaveAudio(source).outputMime)
        listOf("h264", "vp9", "av1").forEach { assertTrue(TransferRole.VIDEO_ONLY.accepts(setOf(it))) }
        assertTrue(TransferRole.AUDIO_ONLY.accepts(setOf("opus")))
        assertFalse(TransferRole.VIDEO_ONLY.accepts(setOf("opus")))
        assertFalse(TransferRole.AUDIO_ONLY.accepts(setOf("aac", "opus")))
        assertFalse(TransferRole.VIDEO_ONLY.accepts(setOf("h264", "vp9")))
    }

    /** A long copy writes far more progress than the 128 KiB an earlier build allowed. */
    @Test
    fun progressOfALongCopyIsReadToItsEnd() {
        val output = StringBuilder()
        for (second in 1..4_000) output.append("frame=1\nbitrate=1000.0kbits/s\nout_time_us=${second * 1_000_000L}\n")
        assertTrue(output.length > 128 * 1024)
        var latest = 0L
        val tools = NativeMediaTools(File(".")) { FinishedProcess(output.toString().encodeToByteArray()) }
        val result = tools.run(MediaTool.FFMPEG, emptyList(), File("."), checkpoint = {}) { latest = it }
        assertEquals(0, result.exitCode)
        assertEquals(4_000_000_000L, latest)
    }

    private class FinishedProcess(private val stdout: ByteArray) : Process() {
        override fun getOutputStream() = object : OutputStream() { override fun write(byte: Int) = Unit }
        override fun getInputStream(): InputStream = ByteArrayInputStream(stdout)
        override fun getErrorStream(): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun waitFor() = 0
        override fun waitFor(timeout: Long, unit: java.util.concurrent.TimeUnit) = true
        override fun exitValue() = 0
        override fun destroy() = Unit
        override fun isAlive() = false
    }
}
