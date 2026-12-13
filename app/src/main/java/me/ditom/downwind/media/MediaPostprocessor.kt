package me.ditom.downwind.media

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToLong
import me.ditom.downwind.storage.MediaStaging
import me.ditom.downwind.storage.StagedMedia
import me.ditom.downwind.transfer.MediaInspection
import me.ditom.downwind.transfer.TransferJob
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Inputs are borrowed private cache files. The caller keeps them unchanged through the operation. */
internal sealed interface MediaPostprocessRequest {
    data class Merge(val video: File, val audio: File) : MediaPostprocessRequest
    data class ExtractAudio(val source: File) : MediaPostprocessRequest
}

internal enum class MediaPostprocessFailure {
    BUSY, MISSING_INPUT, INCOMPATIBLE_INPUT, INVALID_MEDIA, CANCELLED, DEADLINE, FFMPEG, STORAGE, INVALID_OUTPUT, CLEANUP,
}

internal data class MediaProcessingProgress(val processedMs: Long, val expectedMs: Long?)

internal sealed interface MediaPostprocessResult {
    /** Owns only the verified output. It can outlive the input files. */
    data class Completed(val artifact: StagedMedia) : MediaPostprocessResult
    data class Failure(
        val reason: MediaPostprocessFailure,
        val exitCode: Int? = null,
        val inputReleaseUnconfirmed: Boolean = false,
    ) : MediaPostprocessResult
}

internal class MediaPostprocessor(
    private val privateCache: File,
    private val tools: NativeMediaTools,
    private val outputByteLimit: Long = MAX_OUTPUT_BYTES,
    private val stageTimeoutMillis: Int = 30_000,
    private val inputByteLimit: Long = MAX_INPUT_BYTES,
    /** Private directories besides the cache that may hold inputs, such as retained downloads. */
    private val inputRoots: List<File> = emptyList(),
) {
    private val active = AtomicBoolean()

    /** Run off the UI thread. Completion is private staging success, before MediaStore publication. */
    fun stage(
        request: MediaPostprocessRequest,
        job: TransferJob = TransferJob(),
        timeoutMillis: Int = stageTimeoutMillis,
        onProgress: (MediaProcessingProgress) -> Unit = {},
    ): MediaPostprocessResult {
        require(timeoutMillis in 1..stageTimeoutMillis)
        if (!active.compareAndSet(false, true)) return MediaPostprocessResult.Failure(MediaPostprocessFailure.BUSY)
        val started = System.nanoTime()
        fun checkpoint() {
            if (job.isCancelled()) fail(MediaPostprocessFailure.CANCELLED)
            if (job.isExpired() || System.nanoTime() - started >= MILLISECONDS.toNanos(timeoutMillis.toLong())) {
                fail(MediaPostprocessFailure.DEADLINE)
            }
        }
        var directory: MediaStaging? = null
        try {
            checkpoint()
            val cache = privateCache.toPath().toRealPath().toFile()
            val staging = MediaStaging.create(cache, "postprocess-")
            directory = staging

            val roots = listOf(cache.toPath()) + inputRoots.filter { it.isDirectory }.map { it.toPath().toRealPath() }
            fun input(file: File): File {
                if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) fail(MediaPostprocessFailure.MISSING_INPUT)
                val resolved = file.toPath().toRealPath()
                if (roots.none { resolved.startsWith(it) } || Files.size(resolved) !in 1..inputByteLimit) {
                    fail(MediaPostprocessFailure.INCOMPATIBLE_INPUT)
                }
                return resolved.toFile()
            }

            val plan = when (request) {
                is MediaPostprocessRequest.Merge -> {
                    val video = input(request.video)
                    val audio = input(request.audio)
                    val videoInfo = inspect(video, cache, ::checkpoint, MediaPostprocessFailure.INVALID_MEDIA)
                    val audioInfo = inspect(audio, cache, ::checkpoint, MediaPostprocessFailure.INVALID_MEDIA)
                    // Stream copy only, so each pair must already suit one container.
                    val webm = videoInfo.codecs == mapOf("video" to "vp9") && audioInfo.codecs == mapOf("audio" to "opus")
                    val mp4 = videoInfo.codecs.keys == setOf("video") && videoInfo.codecs["video"] in setOf("h264", "av1") &&
                        videoInfo.brand !in setOf("qt", "M4A") && audioInfo.codecs == mapOf("audio" to "aac")
                    if (!webm && !mp4) fail(MediaPostprocessFailure.INCOMPATIBLE_INPUT)
                    Plan(listOf(video, audio), listOf("0:v:0", "1:a:0"), if (webm) "webm" else "mp4",
                        if (webm) "video.webm" else "video.mp4",
                        videoInfo.codecs + audioInfo.codecs, maxOf(videoInfo.durationMs, audioInfo.durationMs))
                }
                is MediaPostprocessRequest.ExtractAudio -> {
                    val source = input(request.source)
                    val info = inspect(source, cache, ::checkpoint, MediaPostprocessFailure.INVALID_MEDIA)
                    val opus = info.codecs == mapOf("audio" to "opus")
                    if (!opus && (info.codecs["audio"] != "aac" || info.codecs.any { (kind, codec) ->
                        kind != "audio" && (kind != "video" || codec != "h264")
                    })) fail(MediaPostprocessFailure.INCOMPATIBLE_INPUT)
                    Plan(listOf(source), listOf("0:a:0"), if (opus) "opus" else "ipod",
                        if (opus) "audio.opus" else "audio.m4a", mapOf("audio" to if (opus) "opus" else "aac"),
                        info.audioDurationMs ?: info.durationMs.takeIf { info.codecs.size == 1 })
                }
            }
            val file = staging.file(plan.name)
            val args = listOf("-hide_banner", "-loglevel", "error", "-nostdin", "-n", "-xerror",
                "-max_alloc", MAX_ALLOC, "-progress", "pipe:1", "-nostats", "-stats_period", "0.1") +
                plan.inputs.flatMap { localInput(it) + listOf("-i", it.absolutePath) } +
                plan.maps.flatMap { listOf("-map", it) } + listOf("-map_metadata", "-1", "-map_chapters", "-1",
                    // Bit-exact muxing leaves out random WebM and Ogg identifiers, so the same source streams give the
                    // same file again and its SHA-256 can be compared with an earlier download's.
                    "-c", "copy", "-fflags", "+bitexact", "-fs", (outputByteLimit + 1).toString(), "-f", plan.muxer,
                    file.absolutePath)
            val result = try {
                tools.run(MediaTool.FFMPEG, args, file.parentFile!!, ::checkpoint) { microseconds ->
                    onProgress(MediaProcessingProgress(microseconds / 1_000, plan.durationMs))
                }
            } catch (error: MediaChildNotReaped) {
                throw error
            } catch (_: IOException) {
                fail(MediaPostprocessFailure.FFMPEG)
            }
            if (result.exitCode != 0 || result.hadErrors) fail(MediaPostprocessFailure.FFMPEG, result.exitCode)
            val bytes = file.length()
            if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) || bytes !in 1..outputByteLimit) {
                fail(MediaPostprocessFailure.INVALID_OUTPUT)
            }
            val output = inspect(file, file.parentFile!!, ::checkpoint, MediaPostprocessFailure.INVALID_OUTPUT)
            if (output.codecs != plan.codecs || (plan.muxer == "ipod") != (output.brand == "M4A") ||
                (plan.durationMs != null && abs(output.durationMs - plan.durationMs) > 250)
            ) fail(MediaPostprocessFailure.INVALID_OUTPUT)
            checkpoint()
            return MediaPostprocessResult.Completed(StagedMedia(file,
                MediaInspection(bytes, output.durationMs, output.codecs.values.toSet()), staging))
        } catch (error: Exception) {
            val reason = when (error) {
                is Stop -> error.reason
                is MediaChildNotReaped -> MediaPostprocessFailure.CLEANUP
                is InterruptedException -> {
                    Thread.currentThread().interrupt()
                    MediaPostprocessFailure.CANCELLED
                }
                is IOException, is SecurityException -> MediaPostprocessFailure.STORAGE
                else -> MediaPostprocessFailure.FFMPEG
            }
            // Preserve the job directory if child termination could not be confirmed.
            val cleaned = error !is MediaChildNotReaped && (directory?.discard() ?: true)
            return if (cleaned) MediaPostprocessResult.Failure(reason, (error as? Stop)?.exitCode)
            else MediaPostprocessResult.Failure(MediaPostprocessFailure.CLEANUP,
                inputReleaseUnconfirmed = error is MediaChildNotReaped)
        } finally {
            active.set(false)
        }
    }

    private data class Plan(val inputs: List<File>, val maps: List<String>, val muxer: String, val name: String,
        val codecs: Map<String, String>, val durationMs: Long?)
    private data class Probe(val codecs: Map<String, String>, val brand: String, val durationMs: Long,
        val audioDurationMs: Long?)

    private fun inspect(file: File, work: File, checkpoint: () -> Unit, failure: MediaPostprocessFailure): Probe {
        // Same MOV, file-protocol, packet and duration checks as progressive staging, plus stream roles and brand.
        val demuxer = localInput(file)
        val result = tools.run(MediaTool.FFPROBE, listOf("-v", "error", "-max_alloc", MAX_ALLOC) + demuxer +
            listOf("-count_packets", "-show_entries",
                "format=duration:format_tags=major_brand:stream=codec_type,codec_name,duration,nb_read_packets,nb_frames",
                "-of", "json", file.absolutePath), work, checkpoint)
        if (result.exitCode != 0 || result.hadErrors) fail(failure)
        try {
            val json = JSONObject(result.output.toString(Charsets.UTF_8))
            val format = json.getJSONObject("format")
            val duration = durationMs(format.getString("duration")) ?: fail(failure)
            // Only MOV-family files carry a brand.
            val brand = if (demuxer !== LOCAL_MOV) "" else
                format.getJSONObject("tags").getString("major_brand").trim().ifEmpty { fail(failure) }
            val streams: JSONArray = json.getJSONArray("streams")
            if (streams.length() !in 1..2) fail(MediaPostprocessFailure.INCOMPATIBLE_INPUT.takeIf {
                failure == MediaPostprocessFailure.INVALID_MEDIA
            } ?: failure)
            val codecs = mutableMapOf<String, String>()
            var audioDuration: Long? = null
            for (index in 0 until streams.length()) {
                val track = streams.getJSONObject(index)
                val kind = track.getString("codec_type")
                val packets = track.getLong("nb_read_packets")
                if (packets <= 0 || track.has("nb_frames") && track.getLong("nb_frames") != packets) fail(failure)
                if (codecs.put(kind, track.getString("codec_name")) != null) fail(failure)
                if (kind == "audio") audioDuration = durationMs(track.optString("duration"))
            }
            return Probe(codecs, brand, duration, audioDuration)
        } catch (_: JSONException) {
            fail(failure)
        }
    }

    /** Picks the demuxer from the file's own magic: Matroska/WebM, Ogg, or the MOV family. */
    private fun localInput(file: File): List<String> {
        val magic = ByteArray(4)
        file.inputStream().use { it.read(magic) }
        return when {
            magic.contentEquals(EBML) -> LOCAL_MATROSKA
            magic.contentEquals(OGG) -> LOCAL_OGG
            else -> LOCAL_MOV
        }
    }

    private fun durationMs(value: String): Long? = value.toDoubleOrNull()
        ?.takeIf { it.isFinite() && it in 0.001..86_400.0 }?.let { (it * 1_000).roundToLong() }

    private fun fail(reason: MediaPostprocessFailure, exitCode: Int? = null): Nothing = throw Stop(reason, exitCode)
    private class Stop(val reason: MediaPostprocessFailure, val exitCode: Int?) : Exception()

    private companion object {
        const val MAX_INPUT_BYTES = 32L * 1024 * 1024
        const val MAX_OUTPUT_BYTES = 64L * 1024 * 1024
        val LOCAL_MOV = listOf("-protocol_whitelist", "file", "-format_whitelist", "mov", "-enable_drefs", "0",
            "-use_absolute_path", "0")
        val LOCAL_MATROSKA = listOf("-protocol_whitelist", "file", "-format_whitelist", "matroska")
        val LOCAL_OGG = listOf("-protocol_whitelist", "file", "-format_whitelist", "ogg")
        val EBML = byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte())
        val OGG = "OggS".encodeToByteArray()
        // The largest single allocation. A muxer's packet index grows with duration and frame rate.
        const val MAX_ALLOC = "134217728"
    }
}
