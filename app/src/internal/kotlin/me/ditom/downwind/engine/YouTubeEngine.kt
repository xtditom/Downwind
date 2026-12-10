package me.ditom.downwind.engine

import android.content.Context
import android.os.CancellationSignal
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.IOException
import me.ditom.downwind.download.DownloadPlan
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadTransfer
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.NativeMediaTools
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferRole
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferResult
import org.json.JSONObject

internal data class YouTubeFormat(val height: Int?, val heAac: Boolean) {
    private val audio = if (heAac) "HE-AAC" else "AAC-LC"
    val mimeType = if (height == null) "audio/mp4" else "video/mp4"
    val label = if (height == null) "$audio audio · M4A" else "${height}p video + $audio · MP4"
    val filenameSuffix = if (height == null) "${audio.lowercase()}.m4a" else "${height}p-${audio.lowercase()}.mp4"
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

internal data class YouTubePlan(val plan: DownloadPlan, val itags: Map<TransferRole, String>)

internal enum class ListingFailure { UNSUPPORTED_URL, NETWORK, TIMEOUT, UNREVIEWED_PLAYER, ACCESS, RUNTIME, EXTRACTION }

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
    private val python = PythonProbe.engine
    private val coordinator = python.referenceDownloadCoordinator(MediaPublisher(context.contentResolver), FINALIZATION_MS)
    private val mediaTools = NativeMediaTools(File(context.applicationInfo.nativeLibraryDir))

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

    /** Download, authenticate, check offline in the isolated runtime, then switch the pointer. */
    fun installUpdate(version: String, cancellation: CancellationSignal, onResult: (UpdateInstall) -> Unit) =
        python.worker.execute {
            val result = install(version, cancellation)
            Log.i(TAG, "engine update version=$version result=$result")
            onResult(result)
        }

    private fun install(version: String, cancellation: CancellationSignal): UpdateInstall {
        val outcome = engines.install(
            version,
            cancelled = { cancellation.isCanceled },
            download = {
                EngineReleases.download(version, it, System.nanoTime() + DOWNLOAD_NANOS, { cancellation.isCanceled })
            },
            compatible = { file ->
                val report = python.readMetadata(context, "internal_engine_check.py", version, cancellation,
                    reviewedV8 = true, report = { Log.i(TAG, it) }, engine = file)
                if (report != "Engine check PASS") Log.w(TAG, report.substringBefore('\n'))
                report == "Engine check PASS"
            },
        )
        return when (outcome) {
            is InstallOutcome.Installed -> UpdateInstall.Installed(outcome.engine)
            is InstallOutcome.Rejected -> UpdateInstall.Failed(
                "The update was rejected (${outcome.reason.name.lowercase()}). Nothing changed.")
            InstallOutcome.Cancelled -> UpdateInstall.Failed("Update cancelled.")
            InstallOutcome.DownloadFailed -> UpdateInstall.Failed("Could not download the update. Nothing changed.")
            InstallOutcome.Incompatible ->
                UpdateInstall.Failed("This engine is not compatible with this app build. Nothing changed.")
            InstallOutcome.ActivationFailed ->
                UpdateInstall.Failed("The update could not be activated. Nothing changed.")
        }
    }

    /** [onEngineFallback] reports that a downloaded engine failed to load and was taken out of use. */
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
            val engine = engines.active()
            Log.i(TAG, "listing engine=${engine.version} bundled=${engine.bundled}")
            val report = python.readMetadata(context, "internal_youtube.py", YouTubeUrl.canonical(videoId), cancellation, reviewedV8 = true, report = {
                if (it.startsWith("Live V8 admission ") || it.startsWith("Evaluator job ")) Log.i(TAG, it)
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

    fun download(
        listing: YouTubeListing,
        format: YouTubeFormat,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
    ): DownloadStart {
        val selection = listing.planFor(format) ?: return DownloadStart.Unavailable
        val plan = selection.plan
        val sources = plan.sources()
        val inputBytes = sources.sumOf { it.maxBytes }
        val outputLimit = minOf(MAX_OUTPUT, inputBytes + maxOf(4 * MIB, inputBytes / 10))
        val processor = MediaPostprocessor(context.cacheDir, mediaTools, outputLimit, stageTimeoutMillis = 60_000,
            inputByteLimit = MAX_STREAM)
        val rangeTransfer = python.referencePlanTransfer(context, sources, selection.itags)
        val transfer = DownloadTransfer { request, job, update ->
            if (request == sources.first() && !hasSpace(inputBytes, outputLimit)) {
                TransferResult.Failure(TransferFailure.STORAGE)
            } else {
                rangeTransfer.stage(request, job, update)
            }
        }
        val started = SystemClock.elapsedRealtime()
        return coordinator.start(
            displayName = "Downwind-${listing.videoId}-${format.filenameSuffix}",
            plan = plan,
            transfer = transfer,
            processor = processor,
            timeoutMillis = sources.sumOf { it.timeoutMillis } + FINALIZATION_MS,
            onUpdate = onUpdate,
            onResult = { result ->
                val bytes = when (val outcome = result.outcome) {
                    is DownloadOutcome.Saved -> outcome.publication.bytes
                    is DownloadOutcome.SavedWithoutMetadata -> outcome.publication.bytes
                    else -> 0L
                }
                val failed = result.outcome as? DownloadOutcome.TransferFailed
                Log.i(TAG, "download format=${format.filenameSuffix} result=${result.outcome.javaClass.simpleName} " +
                    (failed?.let { "reason=${it.reason} stream=${it.stream} " } ?: "") +
                    "elapsed_ms=${SystemClock.elapsedRealtime() - started} published_bytes=$bytes")
                onResult(result)
            },
        )
    }

    private fun hasSpace(input: Long, output: Long): Boolean = try {
        // Merge holds inputs and output. Publication holds the output and its pending copy.
        val cacheNeeded = maxOf(input + output, 2 * output) + 32 * MIB
        StatFs(context.cacheDir.path).availableBytes >= cacheNeeded &&
            StatFs(Environment.getExternalStorageDirectory().path).availableBytes >= output + 32 * MIB
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun parseListing(videoId: String, report: JSONObject): YouTubeListing {
        check(report.getString("status") == "ok" && report.getString("video_id") == videoId)
        val sources = report.getJSONArray("private_pair")
        check(sources.length() <= 8)
        val video = sortedMapOf<Int, Source>()
        val audio = sortedMapOf<Boolean, Source>()
        for (index in 0 until sources.length()) {
            val row = sources.getJSONObject(index)
            val itag = row.getString("itag")
            val height = row.optInt("height")
            val role = if (height > 0) TransferRole.VIDEO_ONLY else TransferRole.AUDIO_ONLY
            val request = referenceSource(row, itag, role, MAX_STREAM, budgetBytesPerSecond = 96 * 1024L)
            val source = Source(itag, request)
            when (role) {
                TransferRole.VIDEO_ONLY -> {
                    check(VIDEO_HEIGHTS[itag] == height && video.put(height, source) == null)
                }
                else -> {
                    val codec = row.getString("audio_codec")
                    check(AUDIO_CODECS[itag] == codec && audio.put(codec == "mp4a.40.5", source) == null)
                }
            }
        }
        val plans = buildMap {
            for ((height, picture) in video) {
                for ((heAac, sound) in audio) {
                    if (picture.request.maxBytes + sound.request.maxBytes > MAX_INPUT) continue
                    put(YouTubeFormat(height, heAac), YouTubePlan(
                        DownloadPlan.Merge(picture.request, sound.request),
                        mapOf(TransferRole.VIDEO_ONLY to picture.itag, TransferRole.AUDIO_ONLY to sound.itag),
                    ))
                }
            }
            for ((heAac, sound) in audio) {
                put(YouTubeFormat(null, heAac), YouTubePlan(
                    DownloadPlan.SaveAudio(sound.request), mapOf(TransferRole.AUDIO_ONLY to sound.itag),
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
            plans.keys.joinToString(",") { it.filenameSuffix })
        return YouTubeListing(videoId, metadata, plans)
    }

    private data class Source(val itag: String, val request: TransferRequest)

    private fun listingFailure(code: String) = when (code) {
        "dns_failed", "network_error", "tls_error", "network_busy", "upstream_http_error" -> ListingFailure.NETWORK
        "deadline", "request_timeout", "evaluator_timeout" -> ListingFailure.TIMEOUT
        "evaluator_input_denied", "reference_player_denied" -> ListingFailure.UNREVIEWED_PLAYER
        "player_access_denied", "public_video_required" -> ListingFailure.ACCESS
        "runtime_unavailable", "reviewed_profiles_unavailable", "evaluator_init", "evaluator_unavailable",
        "evaluator_failed" -> ListingFailure.RUNTIME
        else -> ListingFailure.EXTRACTION
    }

    companion object {
        private const val TAG = "DownwindInternal"
        private val failureCode = Regex("[A-Za-z0-9_]{1,64}")
        private const val MIB = 1024L * 1024
        private const val MAX_STREAM = RANGE_STREAM_BYTES
        private const val MAX_INPUT = 112 * MIB
        private const val MAX_OUTPUT = 128 * MIB
        private const val FINALIZATION_MS = 120_000L
        private const val DOWNLOAD_NANOS = 120_000_000_000L
        private val VIDEO_HEIGHTS = mapOf("160" to 144, "133" to 240, "134" to 360, "135" to 480, "136" to 720, "137" to 1080)
        private val AUDIO_CODECS = mapOf("140" to "mp4a.40.2", "139" to "mp4a.40.5")
        private var instance: YouTubeEngine? = null

        @Synchronized
        fun get(context: Context): YouTubeEngine =
            instance ?: YouTubeEngine(context.applicationContext).also { instance = it }
    }
}
