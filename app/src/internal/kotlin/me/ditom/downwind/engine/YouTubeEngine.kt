package me.ditom.downwind.engine

import android.content.Context
import android.os.CancellationSignal
import java.io.File
import me.ditom.downwind.download.DownloadPlan
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.NativeMediaTools
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferRole
import org.json.JSONObject

internal enum class YouTubeFormat(val mimeType: String, val extension: String) {
    VIDEO("video/mp4", "mp4"),
    AUDIO("audio/mp4", "m4a"),
}

internal data class YouTubeMetadata(
    val title: String,
    val durationSeconds: Long?,
    val formatCount: Int,
    val formats: List<YouTubeFormat>,
)

internal class YouTubeListing(
    val metadata: YouTubeMetadata,
    private val plans: Map<YouTubeFormat, DownloadPlan>,
) {
    fun planFor(format: YouTubeFormat) = plans[format]
}

internal enum class ListingFailure { UNSUPPORTED_URL, NETWORK, TIMEOUT, UNREVIEWED_PLAYER, ACCESS, RUNTIME, EXTRACTION }

internal sealed interface ListingResult {
    data class Found(val listing: YouTubeListing) : ListingResult
    data class Failed(val reason: ListingFailure) : ListingResult
    data object Cancelled : ListingResult
}

internal class YouTubeEngine private constructor(private val context: Context) {
    private val python = PythonProbe.engine
    private val coordinator = python.referenceDownloadCoordinator(MediaPublisher(context.contentResolver))
    private val processor = MediaPostprocessor(context.cacheDir, NativeMediaTools(File(context.applicationInfo.nativeLibraryDir)))

    fun fetch(url: String, cancellation: CancellationSignal, onResult: (ListingResult) -> Unit) {
        if (url != PythonProbe.REFERENCE_URL) {
            onResult(ListingResult.Failed(ListingFailure.UNSUPPORTED_URL))
            return
        }
        python.worker.execute {
            val report = python.readMetadata(context, "internal_youtube.py", url, cancellation, reviewedV8 = true)
            val result = when {
                cancellation.isCanceled || report.endsWith("| cancelled") -> ListingResult.Cancelled
                report.startsWith("{") -> try {
                    ListingResult.Found(parseListing(JSONObject(report)))
                } catch (_: Exception) {
                    ListingResult.Failed(ListingFailure.EXTRACTION)
                }
                else -> ListingResult.Failed(listingFailure(report.substringAfter(" | ")))
            }
            onResult(result)
        }
    }

    fun download(
        listing: YouTubeListing,
        format: YouTubeFormat,
        onUpdate: (DownloadUpdate) -> Unit,
        onResult: (DownloadResult) -> Unit,
    ): DownloadStart {
        val plan = listing.planFor(format) ?: return DownloadStart.Unavailable
        val sources = plan.sources()
        return coordinator.start(
            displayName = "Downwind-FaX-uawBMJw.${format.extension}",
            plan = plan,
            transfer = python.referencePlanTransfer(context, sources),
            processor = processor,
            timeoutMillis = sources.sumOf { it.timeoutMillis } + 30_000,
            onUpdate = onUpdate,
            onResult = onResult,
        )
    }

    private fun parseListing(report: JSONObject): YouTubeListing {
        check(report.getString("status") == "ok" && report.getString("video_id") == "FaX-uawBMJw")
        val sources = report.getJSONArray("private_pair")
        val byItag = buildMap {
            for (index in 0 until sources.length()) {
                val row = sources.getJSONObject(index)
                val itag = row.getString("itag")
                val role = when (itag) {
                    "160" -> TransferRole.VIDEO_ONLY
                    "140" -> TransferRole.AUDIO_ONLY
                    else -> error("Unsupported source")
                }
                check(put(itag, referenceSource(row, itag, role, 10L * 1024 * 1024)) == null)
            }
        }
        val video: TransferRequest? = byItag["160"]
        val audio: TransferRequest? = byItag["140"]
        val plans = buildMap {
            if (audio != null) {
                if (video != null) put(YouTubeFormat.VIDEO, DownloadPlan.Merge(video, audio))
                put(YouTubeFormat.AUDIO, DownloadPlan.SaveAudio(audio))
            }
        }
        val metadata = YouTubeMetadata(
            title = report.getString("title"),
            durationSeconds = report.optLong("duration").takeIf { it > 0 },
            formatCount = report.getInt("format_count"),
            formats = plans.keys.toList(),
        )
        return YouTubeListing(metadata, plans)
    }

    private fun listingFailure(code: String) = when (code) {
        "dns_failed", "network_error", "tls_error", "network_busy", "upstream_http_error" -> ListingFailure.NETWORK
        "deadline", "request_timeout", "evaluator_timeout" -> ListingFailure.TIMEOUT
        "evaluator_input_denied", "reference_player_denied" -> ListingFailure.UNREVIEWED_PLAYER
        "player_access_denied" -> ListingFailure.ACCESS
        "runtime_unavailable", "evaluator_init", "evaluator_unavailable", "evaluator_failed" -> ListingFailure.RUNTIME
        else -> ListingFailure.EXTRACTION
    }

    companion object {
        private var instance: YouTubeEngine? = null

        @Synchronized
        fun get(context: Context): YouTubeEngine =
            instance ?: YouTubeEngine(context.applicationContext).also { instance = it }
    }
}
