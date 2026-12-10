package me.ditom.downwind.probe

import android.content.Context
import android.content.res.AssetManager
import android.os.Process
import android.os.CancellationSignal
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import me.ditom.downwind.download.DownloadCoordinator
import me.ditom.downwind.download.DownloadPlan
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadStager
import me.ditom.downwind.download.DownloadTransfer
import me.ditom.downwind.download.DownloadUpdate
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

internal enum class OfflineTransferCase { VALID, INTERRUPTED, UNKNOWN_LENGTH, STORAGE, INVALID_MEDIA, INCOMPLETE_MEDIA }

internal object PythonProbe {
    private const val TAG = "DownwindProbe"
    private const val ASSETS = "python-probe"
    internal const val REFERENCE_URL = "https://www.youtube.com/watch?v=FaX-uawBMJw"
    internal const val REFERENCE_TICKET = ".e17-reference-metadata-ticket"
    private val metadataReadySource = "console.log(JSON.stringify({ready:true}));".encodeToByteArray()
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "downwind-python-probe")
    }
    private var runNumber = 0
    private var mediaRunNumber = 0
    private var javascriptRunNumber = 0
    private var tlsRunNumber = 0
    private var packageRunNumber = 0
    private var initializationAttempted = false
    private var initialized = false

    private external fun initialize(home: String): String?
    private external fun runScript(script: String, argument: String, transport: EvaluationTransport? = null): String
    private external fun runTransfer(
        nativeDir: String, file: String, url: String, maxBytes: Long, scenario: String, callback: TransferPoll,
    ): String?

    private fun interface TransferPoll {
        fun poll(downloaded: Long, total: Long): Int
    }

    fun runOfflineTransfer(
        context: Context,
        request: TransferRequest,
        scenario: OfflineTransferCase,
        job: TransferJob,
        onProgress: (TransferProgress) -> Unit,
        onResult: (TransferResult) -> Unit,
    ) = runProgressiveTransfer(context, request, scenario.name, job, onProgress, onResult)

    fun downloadCoordinator(publisher: MediaPublisher, nanoTime: () -> Long = System::nanoTime) =
        DownloadCoordinator(worker, publisher, nanoTime)

    fun referenceDownloadCoordinator(publisher: MediaPublisher) =
        DownloadCoordinator(worker, publisher, maxTimeoutMillis = 2 * TransferRequest.MAX_TIMEOUT_MILLIS + 30_000)

    fun offlineDownload(context: Context, request: TransferRequest, scenario: OfflineTransferCase) =
        downloadStager(context, request, scenario.name)

    fun offlinePlanTransfer(context: Context, scenario: (TransferRequest) -> OfflineTransferCase = { OfflineTransferCase.VALID }) =
        DownloadTransfer { request, job, update ->
            downloadStager(context, request, scenario(request).name).stage(job, update)
        }

    fun controlledDownload(context: Context, request: TransferRequest, claim: () -> Unit) =
        downloadStager(context, request, "CONTROLLED_HTTPS", claim)

    fun referencePlanTransfer(context: Context, plan: DownloadPlan.Merge): DownloadTransfer =
        DownloadTransfer { request, job, update ->
            val scenario = when (request) {
                plan.video -> "REFERENCE_VIDEO"
                plan.audio -> "REFERENCE_AUDIO"
                else -> return@DownloadTransfer TransferResult.Failure(TransferFailure.POLICY_DENIED)
            }
            downloadStager(context, request, scenario).stage(job, update)
        }

    private fun downloadStager(
        context: Context,
        request: TransferRequest,
        scenario: String,
        claim: () -> Unit = {},
    ) = DownloadStager { job, update ->
        stageProgressive(context, request, scenario, job,
            onProgress = { update(DownloadUpdate(DownloadStage.TRANSFERRING, it)) },
            onTransferStart = { update(DownloadUpdate(DownloadStage.TRANSFERRING)) },
            onValidation = { update(DownloadUpdate(DownloadStage.VALIDATING)) },
            claim = claim,
        )
    }

    fun runOfflineHttpsChecks(context: Context, onResult: (String) -> Unit) {
        worker.execute {
            val result = try {
                val home = prepareInterpreter(context, mutableListOf())
                runScript(File(home, "downwind_https_checks.py").absolutePath, "offline")
            } catch (_: Exception) {
                "HTTPS policy checks FAIL | runner"
            } catch (_: LinkageError) {
                "HTTPS policy checks FAIL | runtime"
            }
            onResult(result)
        }
    }

    private fun runProgressiveTransfer(
        context: Context,
        request: TransferRequest,
        scenario: String,
        job: TransferJob,
        onProgress: (TransferProgress) -> Unit,
        onResult: (TransferResult) -> Unit,
    ) {
        worker.execute {
            onResult(stageProgressive(context, request, scenario, job, onProgress))
        }
    }

    private fun stageProgressive(
        context: Context,
        request: TransferRequest,
        scenario: String,
        job: TransferJob,
        onProgress: (TransferProgress) -> Unit,
        onTransferStart: () -> Unit = {},
        onValidation: () -> Unit = {},
        claim: () -> Unit = {},
    ): TransferResult {
        val maxTimeout = if (scenario == "REFERENCE_VIDEO" || scenario == "REFERENCE_AUDIO") {
            TransferRequest.MAX_TIMEOUT_MILLIS
        } else 30_000L
        val engine = ProgressiveTransfer(context.cacheDir, maxTimeout) { input, file, checkpoint ->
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
                val media = MediaInspection(report.getLong("bytes"), report.getLong("duration_ms"),
                    (0 until codecs.length()).map(codecs::getString).toSet(), report.optBoolean("m4a"))
                if (scenario == "CONTROLLED_HTTPS") {
                    Log.i(TAG, "Controlled FFprobe bytes=${media.bytes} duration_ms=${media.durationMs} codecs=${media.codecs}")
                }
                media
            } catch (_: LinkageError) {
                throw TransferException(TransferFailure.ENGINE)
            }
        }
        return engine.stage(request, job, onProgress)
    }

    private fun interface EvaluationTransport {
        fun evaluate(source: ByteArray): ByteArray
    }

    fun runMetadataPreflight(
        context: Context,
        url: String?,
        cancellation: CancellationSignal,
        onResult: (String) -> Unit,
    ) = runMetadata(context, if (url == null) "offline" else "url:$url", cancellation, onResult)

    fun runOfflineListing(
        context: Context,
        fixture: String,
        cancellation: CancellationSignal,
        onResult: (String) -> Unit,
    ) = runMetadata(context, "listing:$fixture", cancellation, onResult)

    fun runLiveReferencePlan(
        context: Context, cancellation: CancellationSignal, onPlan: (DownloadPlan.Merge) -> Unit,
        onResult: (String) -> Unit,
    ) = runMetadata(context, "url:$REFERENCE_URL", cancellation, onResult, onPlan)

    private fun runMetadata(
        context: Context,
        argument: String,
        cancellation: CancellationSignal,
        onResult: (String) -> Unit,
        onPlan: ((DownloadPlan.Merge) -> Unit)? = null,
    ) {
        worker.execute {
            val deadline = SystemClock.elapsedRealtime() + 30_000
            val lines = mutableListOf<String>()
            val result = try {
                if (cancellation.isCanceled) {
                    "Metadata preflight CANCELLED"
                } else {
                    val liveReference = argument == "url:$REFERENCE_URL" && V8DeviceProbe.isPackaged(context) &&
                        Files.deleteIfExists(File(context.noBackupFilesDir, REFERENCE_TICKET).toPath())
                    val home = prepareInterpreter(context, lines)
                    val script = File.createTempFile("metadata-preflight-", ".py", home)
                    try {
                        context.assets.open("metadata_preflight.py").use { input ->
                            script.outputStream().use { input.copyTo(it) }
                        }
                        IsolatedEvaluator(context, traceLifecycle = liveReference, report = lines::add).use { evaluator ->
                            val transport = EvaluationTransport { source ->
                                when {
                                    cancellation.isCanceled -> byteArrayOf(EvaluatorProtocol.Status.CANCELLED.ordinal.toByte())
                                    SystemClock.elapsedRealtime() >= deadline -> byteArrayOf(EvaluatorProtocol.Status.TIMEOUT.ordinal.toByte())
                                    source.isEmpty() -> byteArrayOf(0)
                                    liveReference -> evaluateReference(source, evaluator, cancellation, deadline, lines)
                                    else -> {
                                        val outcome = evaluator.evaluate(source, cancellation = cancellation, operationDeadline = deadline)
                                        byteArrayOf(outcome.status.ordinal.toByte()) + outcome.bytes
                                    }
                                }
                            }
                            val command = when {
                                liveReference && onPlan != null -> "reference-download:$REFERENCE_URL"
                                liveReference -> "reference-v8:$REFERENCE_URL"
                                else -> argument
                            }
                            val report = runScript(script.absolutePath, command, transport)
                            if (liveReference && onPlan != null && report.startsWith("{")) {
                                val metadata = JSONObject(report.substringBefore('\n'))
                                val pair = metadata.getJSONArray("private_pair")
                                metadata.remove("private_pair")
                                check(pair.length() == 2 && metadata.getString("video_id") == "FaX-uawBMJw")
                                fun source(index: Int, itag: String, role: TransferRole): TransferRequest {
                                    val entry = pair.getJSONObject(index)
                                    val size = entry.getLong("bytes")
                                    check(entry.getString("itag") == itag && size in 1..32L * 1024 * 1024)
                                    // Allow for the measured CDN rate, plus setup and inspection, with a hard cap.
                                    val bodyMillis = (size * 1000 + 8191) / 8192
                                    val timeout = (bodyMillis + 20_000).coerceIn(30_000, TransferRequest.MAX_TIMEOUT_MILLIS)
                                    return TransferRequest(entry.getString("url"), size, timeout, size, role)
                                }
                                if (cancellation.isCanceled) "Metadata preflight CANCELLED"
                                else {
                                    onPlan(DownloadPlan.Merge(source(0, "160", TransferRole.VIDEO_ONLY),
                                        source(1, "140", TransferRole.AUDIO_ONLY)))
                                    metadata.toString() + "\n" + report.substringAfter('\n', "")
                                }
                            } else report
                        }
                    } finally {
                        Files.deleteIfExists(script.toPath())
                    }
                }
            } catch (_: Exception) {
                "Metadata preflight FAIL | internal_error"
            } catch (_: LinkageError) {
                "Metadata preflight FAIL | runtime_unavailable"
            }
            lines.forEach { Log.i(TAG, it) }
            if (argument == "offline") result.lines().forEach { Log.i(TAG, it) }
            else Log.i(TAG, "Metadata gate check completed")
            onResult(result)
        }
    }

    private fun evaluateReference(
        source: ByteArray, evaluator: IsolatedEvaluator, cancellation: CancellationSignal,
        deadline: Long, lines: MutableList<String>,
    ): ByteArray {
        if (source.contentEquals(metadataReadySource)) {
            val startup = evaluator.evaluate(V8DeviceProbe.STARTUP_SOURCE.encodeToByteArray(),
                mode = EvaluatorProtocol.Mode.V8_BOUNDED_STARTUP, cancellation = cancellation, operationDeadline = deadline)
            if (startup.status != EvaluatorProtocol.Status.OK) return byteArrayOf(startup.status.ordinal.toByte())
            check(startup.bytes.contentEquals("{\"answer\":42}".encodeToByteArray()))
            return byteArrayOf(0) + "{\"ready\":true}".encodeToByteArray()
        }
        if (!V8DeviceProbe.isReviewedReference(source)) {
            lines += "Live V8 rejected executable digest or input schema | source=${source.size}B"
            return byteArrayOf(EvaluatorProtocol.Status.BAD_INPUT.ordinal.toByte())
        }
        lines += "Live V8 verified reviewed code and bounded n input"
        val result = evaluator.evaluate(source, mode = EvaluatorProtocol.Mode.V8_LIVE_REFERENCE,
            cancellation = cancellation, operationDeadline = deadline)
        return byteArrayOf(result.status.ordinal.toByte()) + result.bytes
    }

    fun runIsolatedEngine(context: Context, onResult: (String) -> Unit) {
        worker.execute {
            val lines = mutableListOf("Isolated evaluator ${EvaluatorProtocol.REVISION} | main pid=${Process.myPid()}")
            try {
                val home = prepareInterpreter(context, lines)
                IsolatedEvaluator(context, lines::add).use { evaluator ->
                    IsolatedEvaluatorProbe.verify(context, evaluator, lines)
                    IsolatedEvaluatorProbe.measureWorkloads(evaluator, lines)
                    val transport = EvaluationTransport { source ->
                        val result = evaluator.evaluate(source)
                        byteArrayOf(result.status.ordinal.toByte()) + result.bytes
                    }
                    val report = runScript(File(home, "isolated_engine_probe.py").absolutePath,
                        context.applicationInfo.nativeLibraryDir, transport)
                    lines.addAll(report.lines())
                    check(report.endsWith("Offline EJS PASS")) { "EJS provider verification failed" }
                }
                lines += "Isolated Engine probe PASS"
            } catch (error: Exception) {
                lines += "Isolated Engine probe FAIL | ${error.javaClass.simpleName}: ${error.message}"
            } catch (error: LinkageError) {
                lines += "Isolated Engine probe FAIL | ${error.javaClass.simpleName}: ${error.message}"
            }
            lines.forEach { Log.i(TAG, it) }
            onResult(lines.joinToString("\n"))
        }
    }

    fun run(context: Context, onResult: (String) -> Unit) {
        worker.execute {
            val lines = mutableListOf("Run ${++runNumber} | pid=${Process.myPid()}")
            val executable = File(context.applicationInfo.nativeLibraryDir, "libdownwind_probe_child.so")
            val report = try {
                val home = prepareInterpreter(context, lines)
                runScript(File(home, "probe.py").absolutePath, executable.absolutePath)
            } catch (error: LinkageError) {
                "Native library load FAIL | ${error.message}"
            } catch (error: Exception) {
                "Python setup FAIL | ${error.message}"
            }

            lines += report.lines()
            if (lines.last() != "Python probe PASS") {
                lines += directLaunch(executable)
                lines += "Python probe FAIL"
            }
            lines.forEach { Log.i(TAG, it) }
            onResult(lines.joinToString("\n"))
        }
    }

    fun runMedia(context: Context, onResult: (String) -> Unit) {
        worker.execute {
            val lines = mutableListOf("Media run ${++mediaRunNumber} | pid=${Process.myPid()}")
            val nativeDirectory = File(context.applicationInfo.nativeLibraryDir)
            val direct = MediaProbe.runDirect(nativeDirectory, context.cacheDir)
            lines += direct
            val report = try {
                val home = prepareInterpreter(context, lines)
                runScript(File(home, "media_probe.py").absolutePath, nativeDirectory.absolutePath)
            } catch (error: LinkageError) {
                "Python media setup FAIL | ${error.message}"
            } catch (error: Exception) {
                "Python media setup FAIL | ${error.message}"
            }
            lines += report.lines()
            val passed = report.endsWith("Python media PASS") && direct.all { " PASS |" in it }
            lines += "Media probe ${if (passed) "PASS" else "FAIL"}"
            lines.forEach { Log.i(TAG, it) }
            onResult(lines.joinToString("\n"))
        }
    }

    fun runJavaScript(context: Context, onResult: (String) -> Unit) {
        worker.execute {
            val lines = mutableListOf("JavaScript run ${++javascriptRunNumber} | pid=${Process.myPid()}")
            val executable = File(context.applicationInfo.nativeLibraryDir, "libqjs.so")
            val pythonScript by lazy {
                File(prepareInterpreter(context, lines), "javascript_subprocess.py").absolutePath
            }
            val report = try {
                JavaScriptProbe.run(context, executable) { request -> runScript(pythonScript, request) }
            } catch (error: LinkageError) {
                listOf("JavaScript setup FAIL | ${error.message}")
            } catch (error: Exception) {
                listOf("JavaScript setup FAIL | ${error.message}")
            }
            lines += report
            val passed = report.isNotEmpty() && report.all { " PASS |" in it }
            lines += "JavaScript probe ${if (passed) "PASS" else "FAIL"}"
            lines.forEach { Log.i(TAG, it) }
            onResult(lines.joinToString("\n"))
        }
    }

    fun runTls(context: Context, onResult: (String) -> Unit) {
        worker.execute {
            val lines = mutableListOf("TLS run ${++tlsRunNumber} | pid=${Process.myPid()}")
            var fixtures: File? = null
            var passed = false
            try {
                val home = prepareInterpreter(context, lines)
                val directory = Files.createTempDirectory(context.cacheDir.toPath(), "tls-probe-").toFile()
                fixtures = directory
                copyAssets(context.assets, "tls-probe", directory)
                File(directory, "native-dir.txt").writeText(context.applicationInfo.nativeLibraryDir)
                val report = runScript(File(home, "tls_probe.py").absolutePath, directory.absolutePath)
                lines += report.lines()
                passed = lines.last() == "Offline TLS PASS"
            } catch (error: LinkageError) {
                lines += "TLS setup FAIL | ${error.message}"
            } catch (error: Exception) {
                lines += "TLS setup FAIL | ${error.message}"
            } finally {
                fixtures?.let { directory ->
                    val removed = directory.deleteRecursively() && !directory.exists()
                    lines += "TLS fixture cleanup ${if (removed) "PASS" else "FAIL"}"
                    passed = passed && removed
                }
            }
            lines += "TLS probe ${if (passed) "PASS" else "FAIL"}"
            lines.forEach { Log.i(TAG, it) }
            onResult(lines.joinToString("\n"))
        }
    }

    fun runHttps(context: Context, onResult: (String) -> Unit) =
        runPackageProbe(context, "https_probe.py", "HTTPS", onResult)

    fun runEngine(context: Context, onResult: (String) -> Unit) =
        runPackageProbe(context, "engine_probe.py", "Engine", onResult)

    private fun runPackageProbe(context: Context, script: String, label: String, onResult: (String) -> Unit) {
        worker.execute {
            val lines = mutableListOf("$label run ${++packageRunNumber} | pid=${Process.myPid()}")
            val result = try {
                val home = prepareInterpreter(context, lines)
                runScript(File(home, script).absolutePath, context.applicationInfo.nativeLibraryDir)
            } catch (error: LinkageError) {
                "$label setup FAIL | ${error.message}"
            } catch (error: Exception) {
                "$label setup FAIL | ${error.message}"
            }
            lines += result.lines()
            if (lines.last() != "$label probe PASS" && !lines.last().startsWith("$label probe FAIL")) {
                lines += "$label probe FAIL"
            }
            lines.forEach { Log.i(TAG, it) }
            onResult(lines.joinToString("\n"))
        }
    }

    private fun prepareInterpreter(context: Context, lines: MutableList<String>): File {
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

    private fun copyAssets(assets: AssetManager, path: String, output: File) {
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

    private fun directLaunch(executable: File): String {
        return try {
            // The fixed helper writes one short line to each pipe.
            val child = ProcessBuilder(executable.absolutePath, "ok").start()
            try {
                check(child.waitFor(5, TimeUnit.SECONDS)) { "Timed out" }
                val stdout = child.inputStream.bufferedReader().use { it.readText().trim() }
                val stderr = child.errorStream.bufferedReader().use { it.readText().trim() }
                val exit = child.exitValue()
                val ok = exit == 0 && stdout == "downwind-child-stdout" && stderr == "downwind-child-stderr"
                "Direct app launch ${if (ok) "PASS" else "FAIL"} | exit=$exit, stdout=$stdout, stderr=$stderr"
            } finally {
                if (child.isAlive) {
                    child.destroyForcibly()
                    child.waitFor(5, TimeUnit.SECONDS)
                }
            }
        } catch (error: Exception) {
            "Direct app launch FAIL | ${error.message}"
        }
    }
}
