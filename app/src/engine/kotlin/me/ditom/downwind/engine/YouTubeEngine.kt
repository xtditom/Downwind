package me.ditom.downwind.engine

import android.content.Context
import android.media.MediaCodecList
import android.media.MediaFormat
import android.provider.Settings
import android.os.CancellationSignal
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.os.storage.StorageManager
import android.util.Log
import android.webkit.WebView
import androidx.core.net.toUri
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
import me.ditom.downwind.download.DownloadHistory
import me.ditom.downwind.download.DownloadJournal
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadPlan
import me.ditom.downwind.download.DownloadRecord
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadTransfer
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.download.JobHandle
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.MAX_FINALIZATION_MILLIS
import me.ditom.downwind.download.RetainedJob
import me.ditom.downwind.download.RetainedStreamTransfer
import me.ditom.downwind.download.StreamRecord
import me.ditom.downwind.download.recoverDownloads
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.NativeMediaTools
import me.ditom.downwind.presentation.FailureCodes
import me.ditom.downwind.presentation.listingFailure
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.MediaStorePublications
import me.ditom.downwind.storage.SpaceDemand
import me.ditom.downwind.storage.SpaceLedger
import me.ditom.downwind.storage.SpaceReading
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferResult
import me.ditom.downwind.transfer.TransferRole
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
 * The frame rate as a choice's name states it: the rate itself above 30, and 0 for every ordinary rate. Choices are
 * told apart by it, so 48, 50 and 60 fps stay separate, while 24, 25 and 30 (which no name records) are one.
 */
internal fun namedFrameRate(fps: Int) = if (fps > 30) fps else 0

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
    private val quality = if (height == null) "" else "${height}p" + (namedFrameRate(fps).takeIf { it > 0 } ?: "")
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

    companion object {
        /** The choice a [filenameSuffix] names, without its size, or null for another string. */
        fun fromSuffix(suffix: String): YouTubeFormat? {
            val parts = suffix.substringBeforeLast('.').split('-')
            val quality = Regex("([0-9]{3,4})p([0-9]{2})?").matchEntire(parts.first())
            val audio = AudioCodec.entries.firstOrNull { suffix.substringBeforeLast('.').endsWith(it.tag) } ?: return null
            val format = if (quality == null) YouTubeFormat(audio) else {
                val codec = VideoCodec.entries.firstOrNull { it.id == parts.getOrNull(1) } ?: VideoCodec.H264
                YouTubeFormat(audio, codec, quality.groupValues[1].toInt(), quality.groupValues[2].toIntOrNull() ?: 0)
            }
            return format.takeIf { it.filenameSuffix == suffix }
        }
    }
}

/** The choice a saved [suffix] names, or null when the listing does not offer it. A download never takes another. */
internal fun List<YouTubeFormat>.named(suffix: String) = firstOrNull { it.filenameSuffix == suffix }

/** One picture source of a listing. [fps] is rounded; [source] is what the caller downloads it with. */
internal data class ListedPicture<S>(
    val height: Int,
    val codec: VideoCodec,
    val fps: Int,
    val playable: Boolean,
    val source: S,
)

/** A choice a listing offers and the sources behind it. [picture] is null for audio only. */
internal data class ListedChoice<S>(val format: YouTubeFormat, val picture: S?, val sound: S)

/** The audio codecs that share a container with [codec], best first. */
private fun pairs(codec: VideoCodec, available: Set<AudioCodec>) =
    (if (codec == VideoCodec.VP9) listOf(AudioCodec.OPUS) else listOf(AudioCodec.AAC_LC, AudioCodec.HE_AAC))
        .filter { it in available }

/**
 * The choices a listing's sources make, in the order they are offered. Pictures are told apart by quality tier, named
 * frame rate and codec, and two sources for the same one refuse the whole listing. One picture codec for each quality
 * and named rate is recommended: one this device decodes, then the most widely playable. A pairing whose streams
 * together exceed [maxBytes] is not offered.
 */
internal fun <S> listingChoices(
    pictures: List<ListedPicture<S>>,
    audio: Map<AudioCodec, S>,
    maxBytes: Long,
    bytes: (S) -> Long,
): List<ListedChoice<S>> {
    val video = sortedMapOf<Triple<Int, Int, VideoCodec>, ListedPicture<S>>(
        compareBy<Triple<Int, Int, VideoCodec>> { it.first }.thenBy { it.second }.thenBy { it.third })
    for (picture in pictures) {
        check(video.put(Triple(picture.height, namedFrameRate(picture.fps), picture.codec), picture) == null)
    }
    val sounds = audio.toSortedMap()
    val preferred = video.entries.groupBy { it.key.first to it.key.second }.values.mapNotNull { choices ->
        choices.filter { pairs(it.key.third, sounds.keys).isNotEmpty() }
            .minWithOrNull(compareBy({ !it.value.playable }, { it.key.third }))?.key
    }.toSet()
    return buildList {
        for ((key, picture) in video) {
            val (height, _, codec) = key
            val paired = pairs(codec, sounds.keys)
            for (sound in paired) {
                val track = sounds.getValue(sound)
                val total = bytes(picture.source) + bytes(track)
                if (total > maxBytes) continue
                val format = YouTubeFormat(sound, codec, height, picture.fps, total,
                    recommended = key in preferred && sound == paired.first(), playable = picture.playable)
                add(ListedChoice(format, picture.source, track))
            }
        }
        for ((codec, sound) in sounds) {
            val format = YouTubeFormat(codec, bytes = bytes(sound),
                recommended = codec != AudioCodec.HE_AAC || AudioCodec.AAC_LC !in sounds)
            add(ListedChoice(format, null, sound))
        }
    }
}

internal data class YouTubeMetadata(
    val title: String,
    /** The uploader's display name, when the extractor read one. For people to read; never used in a path or address. */
    val channel: String?,
    val durationSeconds: Long?,
    val formatCount: Int,
    val formats: List<YouTubeFormat>,
)

internal class YouTubeListing(
    val videoId: String,
    val metadata: YouTubeMetadata,
    private val plans: Map<YouTubeFormat, YouTubePlan>,
    /** The [EngineGeneration] this listing was read under. */
    val generation: Int,
) {
    fun planFor(format: YouTubeFormat) = plans[format]

    /** The source stream identifiers behind a choice, picture first. No addresses. */
    fun streamIds(format: YouTubeFormat): List<String> =
        plans[format]?.itags?.entries?.sortedBy { it.key.name != "VIDEO_ONLY" }?.map { it.value }.orEmpty()
}

/** [identities] hold each source's `lmt`, the upstream representation it names, or "" when absent. */
internal data class YouTubePlan(
    val plan: DownloadPlan,
    val itags: Map<TransferRole, String>,
    val identities: Map<TransferRole, String> = emptyMap(),
)

internal enum class ListingFailure {
    UNSUPPORTED_URL, NETWORK, TIMEOUT, UNREVIEWED_PLAYER, REFUSED, ACCESS, WEBVIEW, RUNTIME, EXTRACTION,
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
    val journal = DownloadJournal(File(context.noBackupFilesDir, "jobs"))
    val history = DownloadHistory(File(context.noBackupFilesDir, "history"))
    val publications = MediaStorePublications(context.contentResolver, context.packageName)
    private val lastFailure = LastFailureStore(context)
    val generation = EngineGeneration()

    /** Jobs that were accepted and have not reported. The engine cannot change while one exists. */
    private val jobs = AtomicInteger()

    // Used only on the listing thread, which serializes engine changes with every metadata lookup.
    private val engines by lazy {
        val key = context.assets.open("yt-dlp-release-key.asc").use { it.readBytes().decodeToString() }
        val bundled = context.assets.open("python-wheels.zip").use { EngineStore.zipVersion(it) }
        EngineStore(
            File(context.noBackupFilesDir, "engines"),
            checkNotNull(bundled),
            checkNotNull(ReleaseSignature.fromArmoredKey(key, ReleaseSignature.YT_DLP_FINGERPRINT)),
        )
    }

    /** The engine in use and the version bundled in the APK. */
    fun engineStatus(onResult: (InstalledEngine, String) -> Unit) = python.listings.execute {
        onResult(engines.active(), engines.bundledVersion)
    }

    fun rollbackEngine(onResult: (InstalledEngine) -> Unit) = python.listings.execute {
        // A running job has imported the engine it started with.
        val engine = if (jobs.get() > 0) engines.active() else engines.rollback().also { generation.advance() }
        Log.i(TAG, "engine rollback active=${engine.version} bundled=${engine.bundled}")
        onResult(engine)
    }

    /** Detection only; nothing is downloaded or installed. */
    fun checkForUpdate(onResult: (UpdateCheck) -> Unit) = python.listings.execute {
        onResult(compare(latestRelease()))
    }

    /**
     * The same check, for one the user did not just ask for: the request is made on a thread of its own, so that a
     * slow network never holds up a video lookup, and only the comparison waits its turn.
     */
    fun checkForUpdateAside(onResult: (UpdateCheck) -> Unit) {
        Thread({
            val latest = latestRelease()
            python.listings.execute { onResult(compare(latest)) }
        }, "downwind-update-check").start()
    }

    private fun latestRelease() = try {
        EngineReleases.latestVersion()
    } catch (_: IOException) {
        null
    }

    /** Listing thread only. */
    private fun compare(latest: String?): UpdateCheck {
        val result = when {
            latest == null -> UpdateCheck.Failed
            EngineVersion.isNewer(latest, engines.active().version) -> UpdateCheck.Available(latest)
            else -> UpdateCheck.UpToDate
        }
        Log.i(TAG, "engine update check=$result")
        return result
    }

    /** Download, authenticate, solve known challenges offline in the isolated runtime, then switch. */
    fun installUpdate(version: String, cancellation: CancellationSignal, onResult: (UpdateInstall) -> Unit) =
        python.listings.execute {
            val result = if (jobs.get() > 0) {
                UpdateInstall.Failed("Wait for running downloads before updating the engine.")
            } else install(version, cancellation)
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
        if (outcome is InstallOutcome.Installed) {
            engines.markChecked(outcome.engine, runtime)
            // Before the result is reported, which is when the queue stops being held.
            generation.advance()
        }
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
        python.listings.execute {
            val started = SystemClock.elapsedRealtime()
            var engine = engines.active()
            // A WebView or app update changes what a downloaded engine was checked against. The check and
            // any rollback wait until no job is running.
            if (!engine.bundled && jobs.get() == 0) {
                val usable = engines.recheck(runtimeIdentity(), { cancellation.isCanceled }) {
                    checkEngine(it.version, it.file, cancellation) == ENGINE_CHECK_PASS
                }
                if (usable != engine) {
                    Log.w(TAG, "engine failed its check, now active=${usable.version}")
                    generation.advance()
                    onEngineFallback(usable)
                    engine = usable
                }
            }
            Log.i(TAG, "listing engine=${engine.version} bundled=${engine.bundled}")
            val report = python.readMetadata(context, "internal_youtube.py", YouTubeUrl.canonical(videoId), cancellation, admitPlayers = true, report = {
                if (it.startsWith("Player admission ") || it.startsWith("Sandbox ")) Log.i(TAG, it)
            }, engine = engine.file)
            if (!engine.bundled && jobs.get() == 0 && report.lineSequence().any { it == "Engine load failed" }) {
                val restored = engines.rollback()
                generation.advance()
                Log.w(TAG, "engine load failed, now active=${restored.version}")
                onEngineFallback(restored)
            }
            val status = report.substringBefore('\n')
            report.lineSequence().drop(1).filter { it.startsWith("Player evidence ") }.forEach { Log.i(TAG, it) }
            val evidence = report.lineSequence().firstOrNull { it.startsWith(REFUSAL_LINE) }
                ?.removePrefix(REFUSAL_LINE)?.takeIf(FailureCodes::isEvidence)
            // A refusal counts even when the lookup was cancelled meanwhile: it holds the queue either way.
            val refused = status.startsWith(FAIL_LINE) &&
                listingFailure(status.removePrefix(FAIL_LINE)) == ListingFailure.REFUSED
            var shortCode: String? = null
            val result = when {
                !refused && (cancellation.isCanceled || status.endsWith("| cancelled")) -> ListingResult.Cancelled
                status.startsWith("{") -> try {
                    ListingResult.Found(parseListing(videoId, JSONObject(status)))
                } catch (_: Exception) {
                    ListingResult.Failed(ListingFailure.EXTRACTION)
                }
                else -> {
                    val code = status.substringAfter(" | ")
                    // Stop codes and exception type names only. Never free text.
                    Log.i(TAG, "listing failure code=${code.takeIf(failureCode::matches) ?: "unrecognized"} " +
                        "at=${evidence ?: "none"}")
                    shortCode = FailureCodes.of(code, evidence)
                    ListingResult.Failed(listingFailure(code))
                }
            }
            val label = if (result is ListingResult.Failed) result.reason.name else result.javaClass.simpleName
            Log.i(TAG, "listing result=$label elapsed_ms=${SystemClock.elapsedRealtime() - started}")
            when (result) {
                is ListingResult.Failed -> lastFailure.failed(result.reason, shortCode, System.currentTimeMillis())
                is ListingResult.Found -> lastFailure.succeeded()
                ListingResult.Cancelled -> Unit
            }
            onResult(result)
        }
    }

    /**
     * The persistent record of a download of [format]. With [previous], a record of the same video and
     * format, a stream keeps its bytes only when this listing names the same itag, exact size and non-empty
     * `lmt`; any other stream starts again from zero. Null when the listing does not offer [format].
     */
    fun record(listing: YouTubeListing, format: YouTubeFormat, previous: DownloadRecord? = null): DownloadRecord? {
        val selection = listing.planFor(format) ?: return null
        if (previous != null && (previous.source != listing.videoId || previous.format != format.filenameSuffix)) {
            return null
        }
        val streams = selection.plan.sources().map { request ->
            val itag = selection.itags.getValue(request.role)
            val identity = selection.identities[request.role].orEmpty()
            val bytes = checkNotNull(request.expectedBytes)
            previous?.streams?.firstOrNull { it.role == request.role }
                ?.takeIf { it.key == itag && it.bytes == bytes && identity.isNotEmpty() && it.identity == identity }
                ?: StreamRecord(request.role, itag, bytes, identity)
        }
        val now = System.currentTimeMillis()
        return DownloadRecord(
            id = previous?.id ?: UUID.randomUUID().toString(),
            createdAtMillis = previous?.createdAtMillis ?: now,
            source = listing.videoId,
            format = format.filenameSuffix,
            title = listing.metadata.title.filterNot { it.isISOControl() }.take(300).ifBlank { "YouTube video" },
            displayName = "Downwind-${listing.videoId}-${format.filenameSuffix}",
            mimeType = format.mimeType,
            streams = streams,
            order = previous?.order ?: now,
            updatedAtMillis = now,
        )
    }

    /** Starts the queued job [queued] with the sources of a fresh [listing] of its video. */
    fun download(
        listing: YouTubeListing,
        format: YouTubeFormat,
        queued: DownloadRecord,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
    ): Pair<DownloadStart, JobHandle?> {
        val selection = listing.planFor(format)
        val record = record(listing, format, queued)
        if (selection == null || record == null) return DownloadStart.Unavailable to null
        val plan = selection.plan
        val sources = plan.sources()
        // Without an upstream identity, kept bytes cannot be matched later: a fresh key prevents reuse.
        val nonce = UUID.randomUUID().toString().substring(0, 8)
        val keys = record.streams.associate {
            it.role to if (it.identity.isEmpty()) "${it.key}-n$nonce" else "${it.key}-${it.identity}"
        }
        val base = python.retainedRangeTransfer(context, sources, selection.itags, keys, bootCount())
        return startRetained(record, plan, online = true, base, format.filenameSuffix, onUpdate, onResult)
    }

    /** Resumes a kept job whose streams are all complete: merge or save and publish, with no network. */
    fun resumeOffline(
        record: DownloadRecord,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
    ): Pair<DownloadStart, JobHandle?> {
        if (!record.complete) return DownloadStart.Unavailable to null
        fun source(role: TransferRole) = record.streams.firstOrNull { it.role == role }?.let {
            TransferRequest("https://retained.invalid/${role.name.lowercase()}", it.bytes, 30_000, it.bytes, role)
        }
        val audio = source(TransferRole.AUDIO_ONLY) ?: return DownloadStart.Unavailable to null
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
    ): Pair<DownloadStart, JobHandle?> {
        val sources = plan.sources()
        val inputBytes = sources.sumOf { it.maxBytes }
        val outputLimit = minOf(MAX_OUTPUT, inputBytes + maxOf(4 * MIB, inputBytes / 10))
        // Processing and publication read and copy the whole file, so their allowances grow with it.
        val processor = MediaPostprocessor(context.cacheDir, mediaTools, outputLimit,
            stageTimeoutMillis = (60_000 + inputBytes / (4 * MIB) * 1000).toInt(),
            inputByteLimit = MAX_STREAM, inputRoots = listOf(journal.root))
        val job = RetainedJob(journal, JobHandle(journal, record.copy(phase = JobPhase.RUNNING)), publications,
            history)
        val retainedTransfer = job.transfer(online, base)
        val transfer = DownloadTransfer { request, transferJob, update ->
            // Kept bytes already occupy their share of the space the job needs. The reservation is released when the
            // job reports, on every outcome.
            if (request == sources.first() &&
                !space.reserve(record.id, spaceDemand(inputBytes - keptBytes(job.handle.record()), outputLimit))
            ) {
                TransferResult.Failure(TransferFailure.STORAGE)
            } else {
                retainedTransfer.stage(request, transferJob, update)
            }
        }
        val started = SystemClock.elapsedRealtime()
        jobs.incrementAndGet()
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
                // finish() must not be able to leave the engine marked busy.
                val result = try {
                    job.finish(raw)
                } finally {
                    space.release(record.id)
                    jobs.decrementAndGet()
                }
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
        if (start !is DownloadStart.Accepted) {
            space.release(record.id)
            jobs.decrementAndGet()
            return start to null
        }
        // Recorded before the stop takes effect, so a cancelled job is never offered for Resume.
        start.job.onCancel = { job.handle.markCancelling() }
        start.job.onPause = { job.handle.markPausing() }
        return start to job.handle
    }

    /**
     * Brings the journal and history to a consistent state after process death and removes stale private
     * staging. Runs on the job thread, so never alongside a job.
     */
    fun recover() {
        context.cacheDir.listFiles().orEmpty().filter {
            it.isDirectory && (it.name.startsWith("transfer-") || it.name.startsWith("postprocess-"))
        }.forEach { it.deleteRecursively() }
        try {
            val saved = recoverDownloads(journal, publications, history, System.currentTimeMillis())
            val kept = journal.entries().mapNotNull { it.second }
            Log.i(TAG, "download recovery jobs=${kept.size} kept_bytes=${kept.sumOf(journal::keptBytes)} " +
                "saved=${saved.size}")
        } catch (error: Exception) {
            Log.w(TAG, "download recovery failed: ${error.javaClass.simpleName}")
        }
        // Times and random entry ids only, to explain a History entry that goes missing.
        val audit = history.audit()
        Log.i(TAG, "history entries=${audit.entries} unreadable=${audit.unreadable} unexplained=${audit.unexplained}")
        history.recentEvents(20).forEach { Log.i(TAG, "history event $it") }
    }

    /** Where [recover] runs. */
    val recoveryExecutor get() = python.worker

    private fun bootCount(): Int? =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }

    private fun keptBytes(record: DownloadRecord) = journal.keptBytes(record)

    /** Space promised to the running jobs. A job is admitted only if its demand fits beside theirs. */
    private val space = SpaceLedger(::readSpace)

    /**
     * The kept inputs stay until the job is saved, while the merged file and its pending copy exist beside them.
     * [input] is what is still to be downloaded.
     */
    private fun spaceDemand(input: Long, output: Long) = SpaceDemand(
        cache = input + 2 * output + 64 * MIB, external = output + 32 * MIB,
    )

    private fun readSpace(): SpaceReading? = try {
        val cache = context.cacheDir
        val external = Environment.getExternalStorageDirectory()
        SpaceReading(StatFs(cache.path).availableBytes, StatFs(external.path).availableBytes, sameVolume(cache, external))
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private fun sameVolume(first: File, second: File): Boolean? = try {
        val storage = context.getSystemService(StorageManager::class.java)
        storage.getUuidForPath(first) == storage.getUuidForPath(second)
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun parseListing(videoId: String, report: JSONObject): YouTubeListing {
        check(report.getString("status") == "ok" && report.getString("video_id") == videoId)
        val sources = report.getJSONArray("private_pair")
        check(sources.length() <= MAX_SOURCES)
        val pictures = mutableListOf<ListedPicture<Source>>()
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
                val playable = decodes(codec, pictureWidth, pictureHeight, fps)
                pictures.add(ListedPicture(height, codec, fps, playable, source))
            } else {
                val codec = AudioCodec.entries.first { it.id == row.getString("audio_codec") }
                check(AUDIO_ITAGS[itag] == codec && audio.put(codec, source) == null)
            }
        }
        val plans = listingChoices(pictures, audio, MAX_INPUT) { it.request.maxBytes }.associate { choice ->
            val picture = choice.picture
            val sound = choice.sound
            choice.format to if (picture == null) YouTubePlan(
                DownloadPlan.SaveAudio(sound.request, opus = choice.format.audio == AudioCodec.OPUS),
                mapOf(TransferRole.AUDIO_ONLY to sound.itag),
                mapOf(TransferRole.AUDIO_ONLY to sound.identity),
            ) else YouTubePlan(
                DownloadPlan.Merge(picture.request, sound.request, webm = choice.format.videoCodec == VideoCodec.VP9),
                mapOf(TransferRole.VIDEO_ONLY to picture.itag, TransferRole.AUDIO_ONLY to sound.itag),
                mapOf(TransferRole.VIDEO_ONLY to picture.identity, TransferRole.AUDIO_ONLY to sound.identity),
            )
        }
        val metadata = YouTubeMetadata(
            title = report.getString("title"),
            channel = cleanChannel(report.optString("channel")),
            durationSeconds = report.optLong("duration").takeIf { it > 0 },
            formatCount = report.getInt("format_count"),
            formats = plans.keys.toList(),
        )
        val marked = report.optString("audio_track_marked").takeIf { it in TRACK_MARKS } ?: "unknown"
        Log.i(TAG, "listing formats extracted=${metadata.formatCount} " +
            "audio_tracks=${report.optInt("audio_tracks")} marked=$marked offered=" +
            plans.keys.joinToString(",") { it.filenameSuffix + (if (it.playable) "" else "!") })
        return YouTubeListing(videoId, metadata, plans, generation.current())
    }

    /** Whether Android lists a decoder for this picture. Unknown counts as yes: the label only warns. */
    private fun decodes(codec: VideoCodec, width: Int, height: Int, fps: Int): Boolean = runCatching {
        val format = MediaFormat.createVideoFormat(codec.mime, width, height)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format) != null
    }.getOrDefault(true)

    private data class Source(val itag: String, val request: TransferRequest, val identity: String)

    /** The source's `lmt` (last modification time) query value, or "" when absent or ambiguous. */
    private fun representation(url: String): String = runCatching {
        url.toUri().getQueryParameters("lmt").singleOrNull()?.takeIf { lmt.matches(it) }
    }.getOrNull().orEmpty()

    companion object {
        private const val TAG = "DownwindInternal"
        private const val ENGINE_CHECK_PASS = "Engine check PASS"
        private const val FAIL_LINE = "Metadata preflight FAIL | "
        private const val REFUSAL_LINE = "Refusal evidence "
        private val failureCode = Regex("[A-Za-z0-9_]{1,64}")
        private val lmt = Regex("[0-9]{1,20}")
        private val TRACK_MARKS = setOf("original", "default", "none")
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

/** A channel name safe to show: control characters become spaces, whitespace collapses, 100 characters at most, null when empty. */
internal fun cleanChannel(raw: String?): String? = raw
    ?.map { if (it.isISOControl() || it in "\u200B\u200E\u200F\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069") ' ' else it }
    ?.joinToString("")?.trim()?.replace(Regex("\\s+"), " ")?.take(100)?.trim()?.takeIf { it.isNotEmpty() }
