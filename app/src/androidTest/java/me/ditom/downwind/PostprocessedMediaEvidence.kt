package me.ditom.downwind

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

internal object PostprocessedMediaEvidence {
    data class Track(val samples: Int, val sha256: String)
    data class AudioLevel(val samples: Long, val sampleRate: Int, val peak: Int, val rmsDbfs: Double)

    // Hash encoded access units with their boundaries. Container metadata and timestamps may change during a remux.
    fun tracks(open: (MediaExtractor) -> Unit): Map<String, Track> = withExtractor(open) { extractor ->
        val result = mutableMapOf<String, Track>()
        val buffer = ByteBuffer.allocate(256 * 1024)
        val length = ByteBuffer.allocate(4)
        for (index in 0 until extractor.trackCount) {
            extractor.selectTrack(index)
            extractor.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val digest = MessageDigest.getInstance("SHA-256")
            var samples = 0
            while (extractor.sampleSize >= 0) {
                check(extractor.sampleSize in 1..buffer.capacity().toLong())
                buffer.clear()
                val bytes = extractor.readSampleData(buffer, 0)
                check(bytes > 0)
                length.putInt(0, bytes)
                digest.update(length.array())
                buffer.position(0)
                buffer.limit(bytes)
                digest.update(buffer)
                ++samples
                extractor.advance()
            }
            extractor.unselectTrack(index)
            val mime = checkNotNull(extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME))
            check(result.put(mime, Track(samples, digest.digest().toHexString())) == null)
        }
        result
    }

    fun audioLevel(
        open: (MediaExtractor) -> Unit, expectedChannels: Int = 1, sampleLimit: Long = Long.MAX_VALUE,
    ): AudioLevel = withExtractor(open) { extractor ->
        val index = (0 until extractor.trackCount).single {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == "audio/mp4a-latm"
        }
        extractor.selectTrack(index)
        val format = extractor.getTrackFormat(index)
        val codec = MediaCodec.createDecoderByType("audio/mp4a-latm")
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            var inputEnded = false
            var outputEnded = false
            var samples = 0L
            var peak = 0
            var sumSquares = 0.0
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val info = MediaCodec.BufferInfo()
            val deadline = SystemClock.elapsedRealtime() + 5_000
            while (!outputEnded && samples < sampleLimit && SystemClock.elapsedRealtime() < deadline) {
                if (!inputEnded) {
                    val slot = codec.dequeueInputBuffer(5_000)
                    if (slot >= 0) {
                        val input = checkNotNull(codec.getInputBuffer(slot))
                        val size = extractor.readSampleData(input, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            codec.queueInputBuffer(slot, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                when (val slot = codec.dequeueOutputBuffer(info, 5_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val output = codec.outputFormat
                        check(output.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT) ==
                            AudioFormat.ENCODING_PCM_16BIT)
                        check(output.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == expectedChannels)
                        rate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    in 0..Int.MAX_VALUE -> {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val output = checkNotNull(codec.getOutputBuffer(slot)).order(ByteOrder.nativeOrder())
                            output.position(info.offset)
                            output.limit(info.offset + info.size)
                            while (output.remaining() >= 2 && samples < sampleLimit) {
                                val sample = output.short.toInt()
                                peak = maxOf(peak, abs(sample))
                                sumSquares += sample.toDouble() * sample
                                ++samples
                            }
                        }
                        outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        codec.releaseOutputBuffer(slot, false)
                    }
                }
            }
            check((outputEnded || samples == sampleLimit) && samples > 0)
            AudioLevel(samples, rate, peak, 20 * log10(sqrt(sumSquares / samples) / 32768))
        } finally {
            codec.release()
        }
    }

    private fun <T> withExtractor(open: (MediaExtractor) -> Unit, read: (MediaExtractor) -> T): T {
        val extractor = MediaExtractor()
        return try {
            open(extractor)
            read(extractor)
        } finally {
            extractor.release()
        }
    }
}
