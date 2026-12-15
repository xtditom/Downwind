package me.ditom.downwind.engine

import android.content.Context
import android.content.res.AssetManager
import android.os.CancellationSignal
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream
import me.ditom.downwind.download.DownloadCoordinator
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadStager
import me.ditom.downwind.download.DownloadTransfer
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.download.MAX_CONCURRENT_JOBS
import me.ditom.downwind.download.RetainedStreamTransfer
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.transfer.MediaInspection
import me.ditom.downwind.transfer.ProgressiveTransfer
import me.ditom.downwind.transfer.TransferException
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferJob
import me.ditom.downwind.transfer.TransferProgress
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferRole
import me.ditom.downwind.transfer.TransferResult
import org.json.JSONObject

import me.ditom.downwind.probe.EvaluatorProtocol
import me.ditom.downwind.probe.ReviewedReferencePlayers
import me.ditom.downwind.probe.SolverProgram

/** Largest stream the range downloader accepts. Matches RANGE_STREAM_LIMIT in downwind_https.py. */
internal const val RANGE_STREAM_BYTES = 4L * 1024 * 1024 * 1024

internal fun interface EvaluationTransport {
    fun evaluate(source: ByteArray): ByteArray
}

internal fun referenceSource(
    entry: JSONObject,
    itag: String,
    role: TransferRole,
    maxBytes: Long = 32L * 1024 * 1024,
    budgetBytesPerSecond: Long = 8192,
): TransferRequest {
    val size = entry.getLong("bytes")
    check(entry.getString("itag") == itag && size in 1..maxBytes)
    // Share the measured reference transfer budget with both callers.
    val bodyMillis = (size * 1000 + budgetBytesPerSecond - 1) / budgetBytesPerSecond
    val timeout = (bodyMillis + 20_000).coerceIn(30_000, TransferRequest.MAX_TIMEOUT_MILLIS)
    return TransferRequest(entry.getString("url"), size, timeout, size, role)
}

internal fun interface TransferPoll {
    fun poll(downloaded: Long, total: Long): Int
}

/**
 * [jobs] runs downloads, at most [MAX_CONCURRENT_JOBS] at once, each on a thread of its own. [worker] is one thread
 * for recovery and the diagnostic probes; recovery never overlaps a download because the queue admits none before it
 * is done. [listings] runs metadata lookups and engine changes one at a time, so that a video can be looked up and
 * queued while others download, and so that only one JavaScript sandbox exists at a time. All of them share the one
 * embedded interpreter, which hands its lock over during network and file I/O.
 */
internal class PythonEngine(
    private val initialize: (String) -> String?,
    private val runScript: (String, String, EvaluationTransport?) -> String,
    private val runTransfer: (String, String, String, Long, String, TransferPoll) -> String?,
) {
    val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "downwind-python") }
    val listings = Executors.newSingleThreadExecutor { task -> Thread(task, "downwind-listing") }
    private val jobThreads = AtomicInteger()
    val jobs = Executors.newFixedThreadPool(MAX_CONCURRENT_JOBS) { task ->
        Thread(task, "downwind-job-${jobThreads.incrementAndGet()}")
    }
    private var initializationAttempted = false
    private var initialized = false

    fun referenceDownloadCoordinator(publisher: MediaPublisher, finalizationMillis: Long = 30_000) =
        DownloadCoordinator(
            jobs, publisher, maxTimeoutMillis = 2 * TransferRequest.MAX_TIMEOUT_MILLIS + finalizationMillis,
            capacity = MAX_CONCURRENT_JOBS,
        )

    fun referencePlanTransfer(
        context: Context, sources: List<TransferRequest>, rangeItags: Map<TransferRole, String>? = null,
    ) =
        DownloadTransfer { request, job, update ->
            if (request !in sources) return@DownloadTransfer TransferResult.Failure(TransferFailure.POLICY_DENIED)
            val stream = when (request.role) {
                TransferRole.VIDEO_ONLY -> "VIDEO"
                TransferRole.AUDIO_ONLY -> "AUDIO"
                else -> return@DownloadTransfer TransferResult.Failure(TransferFailure.POLICY_DENIED)
            }
            val scenario = if (rangeItags == null) "REFERENCE_$stream" else {
                val itag = rangeItags[request.role]
                    ?: return@DownloadTransfer TransferResult.Failure(TransferFailure.POLICY_DENIED)
                "INTERNAL_RANGE_$stream:$itag"
            }
            downloadStager(context, request, scenario).stage(job, update)
        }

    /**
     * Range transfers into retained stream directories. [keys] name each stream's upstream representation;
     * kept bytes are reused only under the same key. [boot] is Android's boot count, which tells the
     * transfer whether bytes written after the last fsync can still be trusted.
     */
    fun retainedRangeTransfer(
        context: Context, sources: List<TransferRequest>, rangeItags: Map<TransferRole, String>,
        keys: Map<TransferRole, String>, boot: Int?,
    ) = RetainedStreamTransfer { request, directory, job, update ->
        val stream = when (request.role) {
            TransferRole.VIDEO_ONLY -> "VIDEO"
            TransferRole.AUDIO_ONLY -> "AUDIO"
            else -> null
        }
        val itag = rangeItags[request.role]
        val key = keys[request.role]
        if (request !in sources || stream == null || itag == null || key == null || !streamKey.matches(key)) {
            TransferResult.Failure(TransferFailure.POLICY_DENIED)
        } else {
            val scenario = "INTERNAL_RANGE_$stream:$itag:key=$key" + (boot?.let { ":boot=$it" } ?: "")
            downloadStager(context, request, scenario, retained = directory).stage(job, update)
        }
    }

    /**
     * The caller selects the packaged entry point and runs this on the Python dispatcher. With
     * [admitPlayers], only a reviewed player or the registered solver program reaches [runtime].
     */
    fun readMetadata(
        context: Context,
        entryAsset: String,
        argument: String,
        cancellation: CancellationSignal,
        admitPlayers: Boolean,
        report: (String) -> Unit = {},
        engine: File? = null,
        runtime: ((String) -> Unit) -> ChallengeRuntime = { SandboxRuntime(context, it) },
    ): String {
        if (cancellation.isCanceled) return "Metadata preflight CANCELLED"
        val reviewed = if (admitPlayers) {
            ReviewedReferencePlayers.load(context.assets)
                ?: return "Metadata preflight FAIL | reviewed_profiles_unavailable"
        } else null
        val deadline = SystemClock.elapsedRealtime() + METADATA_MILLIS
        return try {
            runtime(report).use { challenges ->
                challenges.prepare(cancellation, deadline)
                val home = prepareInterpreter(context, mutableListOf())
                val script = File.createTempFile("youtube-metadata-", ".py", home)
                try {
                    // The cached JNI bridge installs the evaluation callback in this script's scope.
                    script.outputStream().use { output ->
                        val selected = engine?.absolutePath
                        check(selected == null || enginePath.matches(selected))
                        output.write("downwind_engine = ${selected?.let { "'$it'" } ?: "None"}\n".encodeToByteArray())
                        context.assets.open("engine_select.py").use { it.copyTo(output) }
                        output.write('\n'.code)
                        context.assets.open("youtube_metadata.py").use { it.copyTo(output) }
                        output.write('\n'.code)
                        context.assets.open(entryAsset).use { it.copyTo(output) }
                    }
                    var program: SolverProgram? = null
                    val transport = EvaluationTransport { source ->
                        when {
                            cancellation.isCanceled -> byteArrayOf(EvaluatorProtocol.Status.CANCELLED.ordinal.toByte())
                            SystemClock.elapsedRealtime() >= deadline ->
                                byteArrayOf(EvaluatorProtocol.Status.TIMEOUT.ordinal.toByte())
                            source.isEmpty() -> byteArrayOf(0)
                            source.startsWith(programHeader) -> {
                                // One registration per job, sent before the engine touches the network.
                                val registered = if (program != null) null else
                                    SolverProgram.of(source.copyOfRange(programHeader.size, source.size))
                                program = program ?: registered
                                if (registered == null) byteArrayOf(EvaluatorProtocol.Status.BAD_INPUT.ordinal.toByte())
                                else byteArrayOf(0) + "{}".encodeToByteArray()
                            }
                            reviewed != null && !admitted(source, reviewed, program, report) ->
                                byteArrayOf(EvaluatorProtocol.Status.BAD_INPUT.ordinal.toByte())
                            else -> challenges.evaluate(source, program, cancellation, deadline)
                        }
                    }
                    runScript(script.absolutePath, argument, transport)
                } finally {
                    Files.deleteIfExists(script.toPath())
                }
            }
        } catch (_: UnsupportedRuntimeException) {
            "Metadata preflight FAIL | webview_unsupported"
        } catch (_: Exception) {
            "Metadata preflight FAIL | internal_error"
        } catch (_: LinkageError) {
            "Metadata preflight FAIL | runtime_unavailable"
        }
    }

    private companion object {
        const val ASSETS = "python-probe"
        const val TAG = "DownwindEngine"
        // A first listing after installation took 27 seconds on the test device.
        const val METADATA_MILLIS = 45_000L
        val metadataReadySource = "console.log(JSON.stringify({ready:true}));".encodeToByteArray()
        val programHeader = "//downwind-program\n".encodeToByteArray()
        val enginePath = Regex("[A-Za-z0-9_./=~-]+")
        val sha256Pattern = Regex("[0-9a-f]{64}")
        val streamKey = Regex("[A-Za-z0-9_-]{1,64}")

        fun ByteArray.startsWith(head: ByteArray) =
            size >= head.size && head.indices.all { this[it] == head[it] }
    }

    fun downloadStager(
        context: Context,
        request: TransferRequest,
        scenario: String,
        claim: () -> Unit = {},
        retained: File? = null,
    ) = DownloadStager { job, update ->
        stageProgressive(context, request, scenario, job,
            onProgress = { update(DownloadUpdate(DownloadStage.TRANSFERRING, it)) },
            onTransferStart = { update(DownloadUpdate(DownloadStage.TRANSFERRING)) },
            onValidation = { update(DownloadUpdate(DownloadStage.VALIDATING)) },
            claim = claim,
            retained = retained,
        )
    }

    fun stageProgressive(
        context: Context,
        request: TransferRequest,
        scenario: String,
        job: TransferJob,
        onProgress: (TransferProgress) -> Unit,
        onTransferStart: () -> Unit = {},
        onValidation: () -> Unit = {},
        claim: () -> Unit = {},
        retained: File? = null,
    ): TransferResult {
        val ranged = scenario.startsWith("INTERNAL_RANGE_")
        val maxTimeout = if (ranged || scenario == "REFERENCE_VIDEO" || scenario == "REFERENCE_AUDIO") {
            TransferRequest.MAX_TIMEOUT_MILLIS
        } else 30_000L
        val maxStream = if (ranged) RANGE_STREAM_BYTES else TransferRequest.DEFAULT_MAX_BYTES
        val engine = ProgressiveTransfer(context.cacheDir, maxTimeout, maxStream) { input, file, checkpoint ->
            try {
                checkpoint(null)
                claim()
                prepareInterpreter(context, mutableListOf())
                checkpoint(null)
                val callback = TransferPoll { downloaded, total ->
                    try {
                        checkpoint(if (downloaded < 0) null else TransferProgress(downloaded, total.takeIf { it >= 0 }))
                        if (downloaded == -2L) onValidation()
                        0
                    } catch (error: TransferException) {
                        when (error.failure) {
                            TransferFailure.CANCELLED -> 1
                            TransferFailure.DEADLINE -> 2
                            else -> 3
                        }
                    }
                }
                onTransferStart()
                val json = runTransfer(context.applicationInfo.nativeLibraryDir, file.absolutePath, input.url,
                    input.maxBytes, scenario, callback) ?: throw TransferException(TransferFailure.ENGINE)
                val report = JSONObject(json)
                report.optJSONObject("evidence")?.let {
                    Log.i(TAG, "HTTPS transfer role=${input.role} leg_timeout_ms=${input.timeoutMillis} $it")
                }
                if (report.has("failure")) throw TransferException(TransferFailure.valueOf(report.getString("failure")))
                val codecs = report.getJSONArray("codecs")
                val sha256 = report.optString("sha256").takeIf { sha256Pattern.matches(it) }
                val media = MediaInspection(report.getLong("bytes"), report.getLong("duration_ms"),
                    (0 until codecs.length()).map(codecs::getString).toSet(), report.optBoolean("m4a"), sha256)
                if (scenario == "CONTROLLED_HTTPS") {
                    Log.i(TAG, "Controlled FFprobe bytes=${media.bytes} duration_ms=${media.durationMs} codecs=${media.codecs}")
                }
                media
            } catch (_: LinkageError) {
                throw TransferException(TransferFailure.ENGINE)
            }
        }
        return engine.stage(request, job, onProgress, retained)
    }

    /** The host's own readiness script, an exact reviewed record, or the registered solver program. */
    private fun admitted(
        source: ByteArray, reviewed: ReviewedReferencePlayers, program: SolverProgram?, report: (String) -> Unit,
    ): Boolean {
        if (source.contentEquals(metadataReadySource)) return true
        val digest = ReviewedReferencePlayers.executableDigest(source)
        val profile = reviewed.profile(digest)
        // A reviewed record is an exact match. Any other player must fit the registered program.
        if (profile == null && program?.admits(source) != true) {
            val reason = if (program == null) "no_program" else "program_schema"
            report("Player admission rejected reason=$reason size=${source.size} executable_sha256=${digest ?: "unavailable"}")
            return false
        }
        // Which kinds of challenge the job asks for, never their values. A quote inside the player is escaped.
        val text = String(source, Charsets.ISO_8859_1)
        val challenges = listOf("n", "sig").filter { text.contains("{\"type\": \"$it\", \"challenges\"") }
        report("Player admission accepted profile=${profile ?: "dynamic"} size=${source.size} " +
            "challenges=${challenges.joinToString(",").ifEmpty { "unrecognized" }}")
        return true
    }

    @Synchronized
    fun prepareInterpreter(context: Context, lines: MutableList<String>): File {
        val home = File(context.noBackupFilesDir, "python-probe-3.14.10")
        System.loadLibrary("downwind_python_probe")
        lines += "Native library load PASS"
        if (initialized) {
            lines += "Python initialization PASS | interpreter reused"
            return home
        }
        check(!initializationAttempted) { "Restart the app after a failed Python initialization." }
        copyAssets(context.assets, ASSETS, home)
        copyPythonPackages(context.assets, File(home, "lib/python3.14"))
        initializationAttempted = true
        initialize(home.absolutePath)?.let { error(it) }
        initialized = true
        lines += "Python initialization PASS | first use on ${Thread.currentThread().name}"
        return home
    }

    private fun copyPythonPackages(assets: AssetManager, library: File) {
        val root = library.canonicalFile.toPath()
        ZipInputStream(assets.open("python-wheels.zip")).use { archive ->
            while (true) {
                val entry = archive.nextEntry ?: break
                val file = File(library, entry.name).canonicalFile
                check(file.toPath().startsWith(root) && file != library.canonicalFile) {
                    "Invalid Python package asset path."
                }
                if (entry.isDirectory) {
                    check(file.isDirectory || file.mkdirs()) { "Could not create a Python package directory." }
                } else {
                    val parent = checkNotNull(file.parentFile)
                    check(parent.isDirectory || parent.mkdirs()) { "Could not create a Python package directory." }
                    file.outputStream().use { archive.copyTo(it) }
                }
                archive.closeEntry()
            }
        }
    }
}

internal fun copyAssets(assets: AssetManager, path: String, output: File) {
    val children = assets.list(path).orEmpty()
    if (children.isEmpty()) {
        assets.open(path).use { input -> output.outputStream().use { input.copyTo(it) } }
    } else {
        check(output.isDirectory || output.mkdirs()) { "Could not create the private Python asset directory." }
        for (child in children) {
            copyAssets(assets, "$path/$child", File(output, child))
        }
    }
}
