package me.ditom.downwind.probe

import android.content.Context
import android.os.Process
import android.os.CancellationSignal
import android.util.Log
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import me.ditom.downwind.download.DownloadCoordinator
import me.ditom.downwind.download.DownloadPlan
import me.ditom.downwind.download.DownloadTransfer
import me.ditom.downwind.engine.EvaluationTransport
import me.ditom.downwind.engine.PythonEngine
import me.ditom.downwind.engine.TransferPoll
import me.ditom.downwind.engine.copyAssets
import me.ditom.downwind.engine.referenceSource
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.transfer.TransferJob
import me.ditom.downwind.transfer.TransferProgress
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferRole
import me.ditom.downwind.transfer.TransferResult
import org.json.JSONObject

internal enum class OfflineTransferCase { VALID, INTERRUPTED, UNKNOWN_LENGTH, STORAGE, INVALID_MEDIA, INCOMPLETE_MEDIA }

internal object PythonProbe {
    private const val TAG = "DownwindProbe"
    internal const val REFERENCE_URL = "https://www.youtube.com/watch?v=FaX-uawBMJw"
    internal const val REFERENCE_TICKET = ".e17-reference-metadata-ticket"
    private var runNumber = 0
    private var mediaRunNumber = 0
    private var javascriptRunNumber = 0
    private var tlsRunNumber = 0
    private var packageRunNumber = 0

    private external fun initialize(home: String): String?
    private external fun runScript(script: String, argument: String, transport: EvaluationTransport? = null): String
    private external fun runTransfer(
        nativeDir: String, file: String, url: String, maxBytes: Long, scenario: String, callback: TransferPoll,
    ): String?

    // Preserve the JNI symbols used by the verified native bridge.
    val engine = PythonEngine(::initialize, ::runScript, ::runTransfer)
    private val worker get() = engine.worker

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
        engine.referenceDownloadCoordinator(publisher)

    fun offlineDownload(context: Context, request: TransferRequest, scenario: OfflineTransferCase) =
        engine.downloadStager(context, request, scenario.name)

    fun offlinePlanTransfer(context: Context, scenario: (TransferRequest) -> OfflineTransferCase = { OfflineTransferCase.VALID }) =
        DownloadTransfer { request, job, update ->
            engine.downloadStager(context, request, scenario(request).name).stage(job, update)
        }

    fun controlledDownload(context: Context, request: TransferRequest, claim: () -> Unit) =
        engine.downloadStager(context, request, "CONTROLLED_HTTPS", claim)

    fun referencePlanTransfer(context: Context, plan: DownloadPlan.Merge) =
        engine.referencePlanTransfer(context, plan.sources())

    fun runOfflineHttpsChecks(context: Context, fixtureDirectory: File, onResult: (String) -> Unit) {
        worker.execute {
            val result = try {
                val home = engine.prepareInterpreter(context, mutableListOf())
                val arguments = JSONObject().put("native_dir", context.applicationInfo.nativeLibraryDir)
                    .put("fixture_dir", fixtureDirectory.absolutePath)
                runScript(File(home, "downwind_https_checks.py").absolutePath, arguments.toString())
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
            onResult(engine.stageProgressive(context, request, scenario, job, onProgress))
        }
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
            val lines = mutableListOf<String>()
            val result = try {
                val liveReference = !cancellation.isCanceled && argument == "url:$REFERENCE_URL" &&
                    V8DeviceProbe.isPackaged(context) &&
                    Files.deleteIfExists(File(context.noBackupFilesDir, REFERENCE_TICKET).toPath())
                val command = when {
                    liveReference && onPlan != null -> "reference-download:$REFERENCE_URL"
                    liveReference -> "reference-v8:$REFERENCE_URL"
                    else -> argument
                }
                val report = engine.readMetadata(context, "metadata_preflight.py", command, cancellation,
                    reviewedV8 = liveReference, report = lines::add, traceLifecycle = liveReference)
                if (liveReference && onPlan != null && report.startsWith("{")) {
                    val metadata = JSONObject(report.substringBefore('\n'))
                    val pair = metadata.getJSONArray("private_pair")
                    metadata.remove("private_pair")
                    check(pair.length() == 2 && metadata.getString("video_id") == "FaX-uawBMJw")
                    if (cancellation.isCanceled) "Metadata preflight CANCELLED"
                    else {
                        onPlan(DownloadPlan.Merge(referenceSource(pair.getJSONObject(0), "160", TransferRole.VIDEO_ONLY),
                            referenceSource(pair.getJSONObject(1), "140", TransferRole.AUDIO_ONLY)))
                        metadata.toString() + "\n" + report.substringAfter('\n', "")
                    }
                } else report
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

    fun runIsolatedEngine(context: Context, onResult: (String) -> Unit) {
        worker.execute {
            val lines = mutableListOf("Isolated evaluator ${EvaluatorProtocol.REVISION} | main pid=${Process.myPid()}")
            try {
                val home = engine.prepareInterpreter(context, lines)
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
                val home = engine.prepareInterpreter(context, lines)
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
                val home = engine.prepareInterpreter(context, lines)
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
                File(engine.prepareInterpreter(context, lines), "javascript_subprocess.py").absolutePath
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
                val home = engine.prepareInterpreter(context, lines)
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
                val home = engine.prepareInterpreter(context, lines)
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
