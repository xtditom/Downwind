package me.ditom.downwind.engine

import android.content.Context
import android.media.MediaCodecList
import android.media.MediaFormat
import android.provider.Settings
import android.os.CancellationSignal
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.util.Log
import android.webkit.WebView
import androidx.core.net.toUri
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt
import me.ditom.downwind.download.MAX_FINALIZATION_MILLIS
import me.ditom.downwind.download.DownloadJournal
import me.ditom.downwind.download.DownloadPlan
import me.ditom.downwind.download.DownloadRecord
import me.ditom.downwind.download.JobHandle
import me.ditom.downwind.download.Recovered
import me.ditom.downwind.download.RetainedJob
import me.ditom.downwind.download.RetainedStreamTransfer
import me.ditom.downwind.download.StreamRecord
import me.ditom.downwind.download.discardDownload
import me.ditom.downwind.download.recoverDownloads
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadTransfer
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.NativeMediaTools
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.MediaStorePublications
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferRole
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferResult
import org.json.JSONObject

/** [mime] is the Android decoder type. */
internal enum class VideoCodec(val id: String, val label: String, val mime: String) {
    H264("h264", "H.264", "video/avc"),
    VP9("vp9", "VP9", "video/x-vnd.on2.vp9"),
    AV1("av1", "AV1", "video/av01"),
}

internal enum class AudioCodec(val id: String, val label: String, val tag: String) {
    AAC_LC("mp4a.40.2", "AAC-LC", "aac-lc"),
    HE_AAC("mp4a.40.5", "HE-AAC", "he-aac"),
    OPUS("opus", "Opus", "opus"),
}

/**
 * One download choice. A null [videoCodec] is audio only. [height] is the source's quality tier and [fps]
 * its frame rate. [recommended] marks one choice per quality and per common audio codec; the rest are
 * alternative codecs. [playable] is false when this device lists no decoder for the picture.
 */
internal data class YouTubeFormat(
    val audio: AudioCodec,
    val videoCodec: VideoCodec? = null,
    val height: Int? = null,
    val fps: Int = 0,
    val bytes: Long = 0,
    val recommended: Boolean = true,
    val playable: Boolean = true,
) {
    // VP9 pairs with Opus in WebM, H.264 and AV1 with AAC in MP4: stream copy, no transcoding.
    private val webm = videoCodec == VideoCodec.VP9
    private val opus = audio == AudioCodec.OPUS
    private val quality = if (height == null) "" else "${height}p" + if (fps > 30) "$fps" else ""
    val mimeType = when {
        videoCodec == null -> if (opus) "audio/ogg" else "audio/mp4"
        webm -> "video/webm"
        else -> "video/mp4"
    }
    val label = when {
        videoCodec == null -> "${audio.label} audio · ${if (opus) "OGG" else "M4A"}"
        videoCodec == VideoCodec.H264 -> "$quality video + ${audio.label} · MP4"
        else -> "$quality ${videoCodec.label} video + ${audio.label} · ${if (webm) "WebM" else "MP4"}"
    }
    /** Also the identity a kept download is resumed under. H.264 and AAC names match earlier builds. */
    val filenameSuffix = when {
        videoCodec == null -> "${audio.tag}.${if (opus) "opus" else "m4a"}"
        videoCodec == VideoCodec.H264 -> "$quality-${audio.tag}.mp4"
        else -> "$quality-${videoCodec.id}-${audio.tag}.${if (webm) "webm" else "mp4"}"
    }
}

internal data class YouTubeMetadata(
    val title: String,
    val durationSeconds: Long?,
    val formatCount: Int,
    val formats: List<YouTubeFormat>,
)

internal class YouTubeListing(
    val videoId: String,
    val metadata: YouTubeMetadata,
    private val plans: Map<YouTubeFormat, YouTubePlan>,
) {
    fun planFor(format: YouTubeFormat) = plans[format]
}

/** [identities] hold each source's `lmt`, the upstream representation it names, or "" when absent. */
internal data class YouTubePlan(
    val plan: DownloadPlan,
    val itags: Map<TransferRole, String>,
    val identities: Map<TransferRole, String> = emptyMap(),
)

/** A download kept for Resume: [keptBytes] of [totalBytes] are already on the device. */
internal data class RetainedDownload(val record: DownloadRecord, val keptBytes: Long, val totalBytes: Long) {
    /** Every stream is complete, so Resume needs no network. */
    val offline get() = record.complete
}

/** What reopening found: files committed by jobs that died before reporting, and a job kept for Resume. */
internal data class DownloadRecovery(val saved: List<Recovered.Saved>, val retained: RetainedDownload?)

internal enum class ListingFailure {
    UNSUPPORTED_URL, NETWORK, TIMEOUT, UNREVIEWED_PLAYER, ACCESS, WEBVIEW, RUNTIME, EXTRACTION,
}

internal sealed interface UpdateCheck {
    data class Available(val version: String) : UpdateCheck
    data object UpToDate : UpdateCheck
    data object Failed : UpdateCheck
}

internal sealed interface UpdateInstall {
    data class Installed(val engine: InstalledEngine) : UpdateInstall
    data class Failed(val message: String) : UpdateInstall
}

internal sealed interface ListingResult {
    data class Found(val listing: YouTubeListing) : ListingResult
    data class Failed(val reason: ListingFailure) : ListingResult
    data object Cancelled : ListingResult
}

internal class YouTubeEngine private constructor(private val context: Context) {
    private val python = PythonRuntime.engine
    private val coordinator = python.referenceDownloadCoordinator(MediaPublisher(context.contentResolver), FINALIZATION_MS)
    private val mediaTools = NativeMediaTools(File(context.applicationInfo.nativeLibraryDir))
    private val journal = DownloadJournal(File(context.noBackupFilesDir, "jobs"))
    private val publications = MediaStorePublications(context.contentResolver, context.packageName)

    /** The job kept for Resume. Written on the Python dispatcher, which also runs every job. */
    @Volatile var retained: RetainedDownload? = null
        private set

    // Used only on the Python dispatcher, which also serializes engine changes with jobs.
    private val engines by lazy {
        val key = context.assets.open("yt-dlp-release-key.asc").use { it.readBytes().decodeToString() }
        val bundled = context.assets.open("python-wheels.zip").use { EngineStore.zipVersion(it) }
        EngineStore(
            File(context.noBackupFilesDir, "engines"),
            checkNotNull(bundled),
            checkNotNull(ReleaseSignature.fromArmoredKey(key, ReleaseSignature.YT_DLP_FINGERPRINT)),
        )
    }

    fun engineStatus(onResult: (InstalledEngine) -> Unit) = python.worker.execute { onResult(engines.active()) }

    fun rollbackEngine(onResult: (InstalledEngine) -> Unit) = python.worker.execute {
        val engine = engines.rollback()
        Log.i(TAG, "engine rollback active=${engine.version} bundled=${engine.bundled}")
        onResult(engine)
    }

    /** Detection only, so that a scheduled check can reuse it without installing anything. */
    fun checkForUpdate(onResult: (UpdateCheck) -> Unit) = python.worker.execute {
        val result = try {
            val latest = EngineReleases.latestVersion()
            if (EngineVersion.isNewer(latest, engines.active().version)) UpdateCheck.Available(latest)
            else UpdateCheck.UpToDate
        } catch (_: IOException) {
            UpdateCheck.Failed
        }
        Log.i(TAG, "engine update check=$result")
        onResult(result)
    }

    /** Download, authenticate, solve known challenges offline in the isolated runtime, then switch. */
    fun installUpdate(version: String, cancellation: CancellationSignal, onResult: (UpdateInstall) -> Unit) =
        python.worker.execute {
            val result = install(version, cancellation)
            Log.i(TAG, "engine update version=$version result=$result")
            onResult(result)
        }

    private fun install(version: String, cancellation: CancellationSignal): UpdateInstall {
        var runtimeUnsupported = false
        val runtime = runtimeIdentity()
        val outcome = engines.install(
            version,
            cancelled = { cancellation.isCanceled },
            download = {
                EngineReleases.download(version, it, System.nanoTime() + DOWNLOAD_NANOS, { cancellation.isCanceled })
            },
            compatible = { file ->
                val report = checkEngine(version, file, cancellation)
                runtimeUnsupported = report.endsWith("| webview_unsupported")
                report == ENGINE_CHECK_PASS
            },
        )
        if (outcome is InstallOutcome.Installed) engines.markChecked(outcome.engine, runtime)
        return when (outcome) {
            is InstallOutcome.Installed -> UpdateInstall.Installed(outcome.engine)
            is InstallOutcome.Rejected -> UpdateInstall.Failed(
                "The update was rejected (${outcome.reason.name.lowercase()}). Nothing changed.")
            InstallOutcome.Cancelled -> UpdateInstall.Failed("Update cancelled.")
            InstallOutcome.DownloadFailed -> UpdateInstall.Failed("Could not download the update. Nothing changed.")
            InstallOutcome.Incompatible -> UpdateInstall.Failed(
                if (runtimeUnsupported) "Update Android System WebView, then try again. Nothing changed."
                else "This engine is not compatible with this app build. Nothing changed.")
            InstallOutcome.ActivationFailed ->
                UpdateInstall.Failed("The update could not be activated. Nothing changed.")
        }
    }

    /** Runs the offline known-answer check in the sandbox. A null [file] is the bundled engine. */
    private fun checkEngine(version: String, file: File?, cancellation: CancellationSignal): String {
        val report = python.readMetadata(context, "internal_engine_check.py", version, cancellation,
            admitPlayers = true, report = { Log.i(TAG, it) }, engine = file)
        Log.i(TAG, "engine check version=$version result=${report.substringBefore('\n')}")
        return report
    }

    /** What a downloaded engine is checked against: the WebView that runs it and this install of the app. */
    private fun runtimeIdentity(): String {
        val webView = WebView.getCurrentWebViewPackage()
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        return "${webView?.packageName} ${webView?.longVersionCode} $installed"
    }

    /** [onEngineFallback] reports that a downloaded engine stopped working and was taken out of use. */
    fun fetch(
        url: String,
        cancellation: CancellationSignal,
        onEngineFallback: (InstalledEngine) -> Unit,
        onResult: (ListingResult) -> Unit,
    ) {
        val videoId = YouTubeUrl.videoId(url)
        if (videoId == null) {
            onResult(ListingResult.Failed(ListingFailure.UNSUPPORTED_URL))
            return
        }
        python.worker.execute {
            val started = SystemClock.elapsedRealtime()
            var engine = engines.active()
            // A WebView or app update changes what a downloaded engine was checked against.
            if (!engine.bundled) {
                val usable = engines.recheck(runtimeIdentity(), { cancellation.isCanceled }) {
                    checkEngine(it.version, it.file, cancellation) == ENGINE_CHECK_PASS
                }
                if (usable != engine) {
                    Log.w(TAG, "engine failed its check, now active=${usable.version}")
                    onEngineFallback(usable)
                    engine = usable
                }
            }
            Log.i(TAG, "listing engine=${engine.version} bundled=${engine.bundled}")
            val report = python.readMetadata(context, "internal_youtube.py", YouTubeUrl.canonical(videoId), cancellation, admitPlayers = true, report = {
                if (it.startsWith("Player admission ") || it.startsWith("Sandbox ")) Log.i(TAG, it)
            }, engine = engine.file)
            if (!engine.bundled && report.lineSequence().any { it == "Engine load failed" }) {
                val restored = engines.rollback()
                Log.w(TAG, "engine load failed, now active=${restored.version}")
                onEngineFallback(restored)
            }
            val status = report.substringBefore('\n')
            report.lineSequence().drop(1).filter { it.startsWith("Player evidence ") }.forEach { Log.i(TAG, it) }
            val result = when {
                cancellation.isCanceled || status.endsWith("| cancelled") -> ListingResult.Cancelled
                status.startsWith("{") -> try {
                    ListingResult.Found(parseListing(videoId, JSONObject(status)))
                } catch (_: Exception) {
                    ListingResult.Failed(ListingFailure.EXTRACTION)
                }
                else -> {
                    val code = status.substringAfter(" | ")
                    // Stop codes and exception type names only. Never free text.
                    Log.i(TAG, "listing failure code=${code.takeIf(failureCode::matches) ?: "unrecognized"}")
                    ListingResult.Failed(listingFailure(code))
                }
            }
            val label = if (result is ListingResult.Failed) result.reason.name else result.javaClass.simpleName
            Log.i(TAG, "listing result=$label elapsed_ms=${SystemClock.elapsedRealtime() - started}")
            onResult(result)
        }
    }

    /**
     * Starts a download of [format]. With [resume], the job continues the kept record of the same video and
     * format: a stream keeps its bytes only when the new listing names the same itag, exact size and
     * non-empty `lmt`; any other stream starts again from zero.
     */
    fun download(
        listing: YouTubeListing,
        format: YouTubeFormat,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
        resume: DownloadRecord? = null,
    ): DownloadStart {
        val selection = listing.planFor(format) ?: return DownloadStart.Unavailable
        val previous = resume?.takeIf { it.source == listing.videoId && it.format == format.filenameSuffix }
        if (resume != null && previous == null) return DownloadStart.Unavailable
        val plan = selection.plan
        val sources = plan.sources()
        // Without an upstream identity, kept bytes cannot be matched later: a fresh key prevents reuse.
        val nonce = UUID.randomUUID().toString().substring(0, 8)
        val streams = sources.map { request ->
            val itag = selection.itags.getValue(request.role)
            val identity = selection.identities[request.role].orEmpty()
            val bytes = checkNotNull(request.expectedBytes)
            previous?.streams?.firstOrNull { it.role == request.role }
                ?.takeIf { it.key == itag && it.bytes == bytes && identity.isNotEmpty() && it.identity == identity }
                ?: StreamRecord(request.role, itag, bytes, identity)
        }
        val keys = streams.associate { it.role to if (it.identity.isEmpty()) "${it.key}-n$nonce" else "${it.key}-${it.identity}" }
        val record = DownloadRecord(
            id = previous?.id ?: UUID.randomUUID().toString(),
            createdAtMillis = previous?.createdAtMillis ?: System.currentTimeMillis(),
            source = listing.videoId,
            format = format.filenameSuffix,
            title = listing.metadata.title.filterNot { it.isISOControl() }.take(300).ifBlank { "YouTube video" },
            displayName = "Downwind-${listing.videoId}-${format.filenameSuffix}",
            mimeType = format.mimeType,
            streams = streams,
        )
        val base = python.retainedRangeTransfer(context, sources, selection.itags, keys, bootCount())
        return startRetained(record, plan, online = true, base, format.filenameSuffix, onUpdate, onResult)
    }

    /** Resumes a kept job whose streams are all complete: merge or save and publish, with no network. */
    fun resumeOffline(
        record: DownloadRecord,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
    ): DownloadStart {
        if (!record.complete) return DownloadStart.Unavailable
        fun source(role: TransferRole) = record.streams.firstOrNull { it.role == role }?.let {
            TransferRequest("https://retained.invalid/${role.name.lowercase()}", it.bytes, 30_000, it.bytes, role)
        }
        val audio = source(TransferRole.AUDIO_ONLY) ?: return DownloadStart.Unavailable
        val plan = source(TransferRole.VIDEO_ONLY)
            ?.let { DownloadPlan.Merge(it, audio, webm = record.mimeType == "video/webm") }
            ?: DownloadPlan.SaveAudio(audio, opus = record.mimeType == "audio/ogg")
        val never = RetainedStreamTransfer { _, _, _, _ -> TransferResult.Failure(TransferFailure.POLICY_DENIED) }
        return startRetained(record, plan, online = false, never, record.format, onUpdate, onResult)
    }

    private fun startRetained(
        record: DownloadRecord,
        plan: DownloadPlan,
        online: Boolean,
        base: RetainedStreamTransfer,
        label: String,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
    ): DownloadStart {
        val sources = plan.sources()
        val inputBytes = sources.sumOf { it.maxBytes }
        val outputLimit = minOf(MAX_OUTPUT, inputBytes + maxOf(4 * MIB, inputBytes / 10))
        // Processing and publication read and copy the whole file, so their allowances grow with it.
        val processor = MediaPostprocessor(context.cacheDir, mediaTools, outputLimit,
            stageTimeoutMillis = (60_000 + inputBytes / (4 * MIB) * 1000).toInt(),
            inputByteLimit = MAX_STREAM, inputRoots = listOf(journal.root))
        val job = RetainedJob(journal, JobHandle(journal, record), publications)
        val retainedTransfer = job.transfer(online, base)
        val transfer = DownloadTransfer { request, transferJob, update ->
            // Kept bytes already occupy their share of the space the job needs.
            if (request == sources.first() && !hasSpace(inputBytes - keptBytes(job.handle.record()), outputLimit)) {
                TransferResult.Failure(TransferFailure.STORAGE)
            } else {
                retainedTransfer.stage(request, transferJob, update)
            }
        }
        val started = SystemClock.elapsedRealtime()
        val start = coordinator.start(
            displayName = record.displayName,
            plan = plan,
            transfer = transfer,
            processor = processor,
            timeoutMillis = sources.sumOf { it.timeoutMillis } +
                minOf(FINALIZATION_MS + inputBytes / (2 * MIB) * 1000, MAX_FINALIZATION_MILLIS),
            publication = job.publication,
            onUpdate = onUpdate,
            onResult = { raw ->
                val result = job.finish(raw)
                retained = if (result.retainedForResume) describe(job.handle.record()) else null
                val bytes = when (val outcome = result.outcome) {
                    is DownloadOutcome.Saved -> outcome.publication.bytes
                    is DownloadOutcome.SavedWithoutMetadata -> outcome.publication.bytes
                    else -> 0L
                }
                val failed = result.outcome as? DownloadOutcome.TransferFailed
                Log.i(TAG, "download format=$label online=$online result=${result.outcome.javaClass.simpleName} " +
                    (failed?.let { "reason=${it.reason} stream=${it.stream} " } ?: "") +
                    "retained=${result.retainedForResume} elapsed_ms=${SystemClock.elapsedRealtime() - started} " +
                    "published_bytes=$bytes")
                onResult(result)
            },
        )
        if (start is DownloadStart.Accepted) {
            // Recorded before the stop takes effect, so a cancelled job is never offered for Resume.
            start.job.onCancel = { job.handle.markCancelling() }
            retained = null
        }
        return start
    }

    /**
     * Brings kept jobs to a consistent state after process death or reopening and removes stale private
     * staging. Runs on the dispatcher, so never alongside a job.
     */
    fun recover(onResult: (DownloadRecovery) -> Unit) = python.worker.execute {
        context.cacheDir.listFiles().orEmpty().filter {
            it.isDirectory && (it.name.startsWith("transfer-") || it.name.startsWith("postprocess-"))
        }.forEach { it.deleteRecursively() }
        val found = try {
            recoverDownloads(journal, publications, System.currentTimeMillis())
        } catch (error: Exception) {
            Log.w(TAG, "download recovery failed: ${error.javaClass.simpleName}")
            emptyList()
        }
        val kept = found.filterIsInstance<Recovered.Retained>().firstOrNull()?.let { describe(it.record) }
        retained = kept
        val saved = found.filterIsInstance<Recovered.Saved>()
        Log.i(TAG, "download recovery retained=${kept != null} kept_bytes=${kept?.keptBytes ?: 0} " +
            "phase_reason=${kept?.record?.reason ?: "none"} saved=${saved.size}")
        onResult(DownloadRecovery(saved, kept))
    }

    /** Removes the kept job, its data and any pending entry it recorded. Committed files stay. */
    fun discardRetained(onDone: () -> Unit) = python.worker.execute {
        retained?.let {
            val removed = discardDownload(journal, publications, it.record)
            Log.i(TAG, "download discarded complete=$removed")
        }
        retained = null
        onDone()
    }

    private fun describe(record: DownloadRecord): RetainedDownload {
        val kept = keptBytes(record)
        return RetainedDownload(record, kept, record.streams.sumOf { it.bytes })
    }

    private fun keptBytes(record: DownloadRecord) = record.streams.sumOf { stream ->
        val directory = journal.streamDirectory(record.id, stream.role)
        val file = if (stream.completed != null) File(directory, RetainedJob.MEDIA) else File(directory, RetainedJob.MEDIA + ".part")
        if (file.isFile) minOf(file.length(), stream.bytes) else 0L
    }

    private fun bootCount(): Int? =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }

    private fun hasSpace(input: Long, output: Long): Boolean = try {
        // The kept inputs stay until the job is saved, while the merged file and its pending copy exist
        // beside them. [input] is what is still to be downloaded.
        StatFs(context.cacheDir.path).availableBytes >= input + 2 * output + 64 * MIB &&
            StatFs(Environment.getExternalStorageDirectory().path).availableBytes >= output + 32 * MIB
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun parseListing(videoId: String, report: JSONObject): YouTubeListing {
        check(report.getString("status") == "ok" && report.getString("video_id") == videoId)
        val sources = report.getJSONArray("private_pair")
        check(sources.length() <= MAX_SOURCES)
        // Keyed by quality tier, high frame rate or not, and codec. The extractor lists each itag once.
        val video = sortedMapOf<Triple<Int, Int, VideoCodec>, Picture>(
            compareBy<Triple<Int, Int, VideoCodec>> { it.first }.thenBy { it.second }.thenBy { it.third })
        val audio = sortedMapOf<AudioCodec, Source>()
        for (index in 0 until sources.length()) {
            val row = sources.getJSONObject(index)
            val itag = row.getString("itag")
            val height = row.optInt("height")
            val role = if (height > 0) TransferRole.VIDEO_ONLY else TransferRole.AUDIO_ONLY
            val request = referenceSource(row, itag, role, MAX_STREAM, budgetBytesPerSecond = 96 * 1024L)
            val source = Source(itag, request, representation(request.url))
            if (role == TransferRole.VIDEO_ONLY) {
                val codec = VideoCodec.entries.first { it.id == row.getString("video_codec") }
                check(VIDEO_ITAGS.getValue(codec)[itag] == height)
                val fps = row.optDouble("fps", 30.0).roundToInt()
                val pictureHeight = row.optInt("picture_height", height)
                val pictureWidth = row.optInt("picture_width", pictureHeight * 16 / 9)
                val picture = Picture(source, fps, decodes(codec, pictureWidth, pictureHeight, fps))
                check(video.put(Triple(height, if (fps > 30) 1 else 0, codec), picture) == null)
            } else {
                val codec = AudioCodec.entries.first { it.id == row.getString("audio_codec") }
                check(AUDIO_ITAGS[itag] == codec && audio.put(codec, source) == null)
            }
        }
        // One recommended codec per quality: one this device decodes, then the most widely playable.
        val preferred = video.entries.groupBy { it.key.first to it.key.second }.values.mapNotNull { choices ->
            choices.filter { pairs(it.key.third, audio.keys).isNotEmpty() }
                .minWithOrNull(compareBy({ !it.value.playable }, { it.key.third }))?.key
        }.toSet()
        val plans = buildMap {
            for ((key, picture) in video) {
                val (height, _, codec) = key
                val sounds = pairs(codec, audio.keys)
                for (sound in sounds) {
                    val track = audio.getValue(sound)
                    val bytes = picture.source.request.maxBytes + track.request.maxBytes
                    if (bytes > MAX_INPUT) continue
                    val format = YouTubeFormat(sound, codec, height, picture.fps, bytes,
                        recommended = key in preferred && sound == sounds.first(), playable = picture.playable)
                    put(format, YouTubePlan(
                        DownloadPlan.Merge(picture.source.request, track.request, webm = codec == VideoCodec.VP9),
                        mapOf(TransferRole.VIDEO_ONLY to picture.source.itag, TransferRole.AUDIO_ONLY to track.itag),
                        mapOf(TransferRole.VIDEO_ONLY to picture.source.identity,
                            TransferRole.AUDIO_ONLY to track.identity),
                    ))
                }
            }
            for ((codec, sound) in audio) {
                val format = YouTubeFormat(codec, bytes = sound.request.maxBytes,
                    recommended = codec != AudioCodec.HE_AAC || AudioCodec.AAC_LC !in audio)
                put(format, YouTubePlan(
                    DownloadPlan.SaveAudio(sound.request, opus = codec == AudioCodec.OPUS),
                    mapOf(TransferRole.AUDIO_ONLY to sound.itag),
                    mapOf(TransferRole.AUDIO_ONLY to sound.identity),
                ))
            }
        }
        val metadata = YouTubeMetadata(
            title = report.getString("title"),
            durationSeconds = report.optLong("duration").takeIf { it > 0 },
            formatCount = report.getInt("format_count"),
            formats = plans.keys.toList(),
        )
        Log.i(TAG, "listing formats extracted=${metadata.formatCount} offered=" +
            plans.keys.joinToString(",") { it.filenameSuffix + (if (it.playable) "" else "!") })
        return YouTubeListing(videoId, metadata, plans)
    }

    /** The audio codecs that share a container with [codec], best first. */
    private fun pairs(codec: VideoCodec, available: Set<AudioCodec>) =
        (if (codec == VideoCodec.VP9) listOf(AudioCodec.OPUS) else listOf(AudioCodec.AAC_LC, AudioCodec.HE_AAC))
            .filter { it in available }

    /** Whether Android lists a decoder for this picture. Unknown counts as yes: the label only warns. */
    private fun decodes(codec: VideoCodec, width: Int, height: Int, fps: Int): Boolean = runCatching {
        val format = MediaFormat.createVideoFormat(codec.mime, width, height)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format) != null
    }.getOrDefault(true)

    private data class Picture(val source: Source, val fps: Int, val playable: Boolean)
    private data class Source(val itag: String, val request: TransferRequest, val identity: String)

    /** The source's `lmt` (last modification time) query value, or "" when absent or ambiguous. */
    private fun representation(url: String): String = runCatching {
        url.toUri().getQueryParameters("lmt").singleOrNull()?.takeIf { lmt.matches(it) }
    }.getOrNull().orEmpty()

    private fun listingFailure(code: String) = when (code) {
        "dns_failed", "network_error", "tls_error", "network_busy", "upstream_http_error" -> ListingFailure.NETWORK
        "deadline", "request_timeout", "evaluator_timeout" -> ListingFailure.TIMEOUT
        "evaluator_input_denied", "reference_player_denied" -> ListingFailure.UNREVIEWED_PLAYER
        "player_access_denied", "public_video_required" -> ListingFailure.ACCESS
        "webview_unsupported" -> ListingFailure.WEBVIEW
        "runtime_unavailable", "reviewed_profiles_unavailable", "evaluator_init", "evaluator_unavailable",
        "evaluator_failed" -> ListingFailure.RUNTIME
        else -> ListingFailure.EXTRACTION
    }

    companion object {
        private const val TAG = "DownwindInternal"
        private const val ENGINE_CHECK_PASS = "Engine check PASS"
        private val failureCode = Regex("[A-Za-z0-9_]{1,64}")
        private val lmt = Regex("[0-9]{1,20}")
        private const val MIB = 1024L * 1024
        private const val MAX_STREAM = RANGE_STREAM_BYTES
        private const val MAX_INPUT = 4096 * MIB
        private const val MAX_OUTPUT = MAX_INPUT + MAX_INPUT / 10
        private const val MAX_SOURCES = 32
        private const val FINALIZATION_MS = 120_000L
        private const val DOWNLOAD_NANOS = 120_000_000_000L
        // Must match RANGE_VIDEO and RANGE_AUDIO_CODECS in downwind_media.py.
        private val VIDEO_ITAGS = mapOf(
            VideoCodec.H264 to mapOf("160" to 144, "133" to 240, "134" to 360, "135" to 480, "136" to 720,
                "137" to 1080, "298" to 720, "299" to 1080),
            VideoCodec.VP9 to mapOf("278" to 144, "242" to 240, "243" to 360, "244" to 480, "247" to 720,
                "248" to 1080, "271" to 1440, "313" to 2160, "302" to 720, "303" to 1080, "308" to 1440, "315" to 2160),
            VideoCodec.AV1 to mapOf("394" to 144, "395" to 240, "396" to 360, "397" to 480, "398" to 720,
                "399" to 1080, "400" to 1440, "401" to 2160),
        )
        private val AUDIO_ITAGS = mapOf("140" to AudioCodec.AAC_LC, "139" to AudioCodec.HE_AAC, "251" to AudioCodec.OPUS)
        private var instance: YouTubeEngine? = null

        @Synchronized
        fun get(context: Context): YouTubeEngine =
            instance ?: YouTubeEngine(context.applicationContext).also { instance = it }
    }
}
