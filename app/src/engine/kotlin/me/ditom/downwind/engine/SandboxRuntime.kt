package me.ditom.downwind.engine

import android.content.Context
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.javascriptengine.EvaluationResultSizeLimitExceededException
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.IsolateTerminatedException
import androidx.javascriptengine.JavaScriptException
import androidx.javascriptengine.JavaScriptIsolate
import androidx.javascriptengine.JavaScriptSandbox
import androidx.javascriptengine.MemoryLimitExceededException
import androidx.javascriptengine.SandboxDeadException
import com.google.common.util.concurrent.ListenableFuture
import java.nio.charset.CharacterCodingException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import me.ditom.downwind.probe.EvaluatorProtocol
import me.ditom.downwind.probe.EvaluatorProtocol.Status
import me.ditom.downwind.probe.SolverProgram
import org.json.JSONObject

/**
 * [ChallengeRuntime] on AndroidX JavaScriptSandbox: the installed WebView's V8 in an isolated process
 * that has none of this app's permissions or files. Every evaluation gets a fresh isolate with a heap
 * limit. A deadline or cancellation closes the whole sandbox, which ends its process; the library has
 * no CPU limit, so this wall-clock stop is the only bound on running time.
 *
 * Blocks the calling thread, so never use it on the main thread. Only one sandbox may be connected in
 * a process, so close one instance before using another.
 */
internal class SandboxRuntime(
    context: Context,
    private val report: (String) -> Unit = {},
    private val heapBytes: Long = HEAP_BYTES,
    private val evaluationMillis: Long = EVALUATION_MILLIS,
) : ChallengeRuntime {
    private val application = context.applicationContext
    private var sandbox: JavaScriptSandbox? = null
    private var connecting: ListenableFuture<JavaScriptSandbox>? = null
    private var jobs = 0

    override fun prepare(cancellation: CancellationSignal, deadline: Long) {
        try {
            connected(cancellation, deadline)
        } catch (_: Stopped) {
            // The first evaluation reports the cancellation or the deadline.
        } catch (_: ExecutionException) {
            // The first evaluation tries again and reports the failure.
        } catch (_: IllegalStateException) {
            // Another connection is still open or closing. The first evaluation reports it.
        }
    }

    override fun evaluate(
        source: ByteArray, program: SolverProgram?, cancellation: CancellationSignal, deadline: Long,
    ): ByteArray {
        if (source.isEmpty() || source.size > EvaluatorProtocol.SOURCE_LIMIT) return frame(Status.BAD_INPUT)
        val code = try {
            EvaluatorProtocol.utf8(source)
        } catch (_: CharacterCodingException) {
            return frame(Status.BAD_INPUT)
        }
        val job = ++jobs
        val started = SystemClock.elapsedRealtime()
        val limit = minOf(deadline, started + evaluationMillis)
        var isolate: JavaScriptIsolate? = null
        var readyAt = started
        var status: Status
        var output = byteArrayOf()
        try {
            val created = connected(cancellation, limit).createIsolate(IsolateStartupParameters().apply {
                maxHeapSizeBytes = heapBytes
                maxEvaluationReturnSizeBytes = RETURN_BYTES
            })
            isolate = created
            // Scripts in one isolate share a global object, so the capture is installed on its own.
            await(created.evaluateJavaScriptAsync(CAPTURE), cancellation, limit)
            readyAt = SystemClock.elapsedRealtime()
            await(created.evaluateJavaScriptAsync(asSloppyScript(code)), cancellation, limit)
            val answer = await(created.evaluateJavaScriptAsync(COLLECT), cancellation, limit)
            status = when (answer.firstOrNull()) {
                'R' -> {
                    val bytes = answer.substring(1).encodeToByteArray()
                    when {
                        bytes.size > EvaluatorProtocol.RESULT_LIMIT -> Status.OUTPUT_LIMIT
                        !EvaluatorProtocol.validJson(bytes) -> Status.BAD_JSON
                        else -> Status.OK.also { output = bytes }
                    }
                }
                'N' -> Status.NO_OUTPUT
                'L' -> Status.OUTPUT_LIMIT
                else -> Status.EVALUATION_ERROR
            }
        } catch (stopped: Stopped) {
            status = stopped.status
        } catch (failure: ExecutionException) {
            status = when (val cause = failure.cause) {
                is EvaluationResultSizeLimitExceededException -> Status.OUTPUT_LIMIT
                is MemoryLimitExceededException, is SandboxDeadException -> Status.WORKER_DIED
                is IsolateTerminatedException -> Status.INTERRUPTED
                is JavaScriptException -> Status.EVALUATION_ERROR
                else -> {
                    report("Sandbox transport error | ${cause?.javaClass?.simpleName}")
                    Status.LOAD_ERROR
                }
            }
        } catch (error: IllegalStateException) {
            report("Sandbox transport error | ${error.javaClass.simpleName}")
            status = Status.LOAD_ERROR
        }
        // A cancelled or expired job must never report an answer that arrived late.
        if (status == Status.OK && cancellation.isCanceled) status = Status.CANCELLED
        isolate?.close()
        // These leave the sandbox running the job, dead or unusable. Ending it also ends its process.
        if (status in RETIRING) close()
        report(
            "Sandbox job $job | $status source=${source.size}B result=${if (status == Status.OK) output.size else 0}B " +
                "setup=${readyAt - started}ms total=${SystemClock.elapsedRealtime() - started}ms",
        )
        return frame(status, if (status == Status.OK) output else byteArrayOf())
    }

    override fun close() {
        sandbox?.close()
        sandbox = null
        // A connection that completes later would otherwise block every later one.
        connecting?.let { pending -> pending.addListener({ runCatching { pending.get().close() } }, Runnable::run) }
        connecting = null
    }

    private fun connected(cancellation: CancellationSignal, deadline: Long): JavaScriptSandbox {
        sandbox?.let { return it }
        if (!JavaScriptSandbox.isSupported()) throw UnsupportedRuntimeException("no_sandbox")
        val started = SystemClock.elapsedRealtime()
        checkRunning(cancellation, deadline)
        val pending = connecting ?: JavaScriptSandbox.createConnectedInstanceAsync(application).also { connecting = it }
        val created = try {
            await(pending, cancellation, deadline)
        } catch (failure: ExecutionException) {
            connecting = null
            throw failure
        }
        connecting = null
        val missing = REQUIRED_FEATURES.filterNot(created::isFeatureSupported)
        if (missing.isNotEmpty()) {
            created.close()
            throw UnsupportedRuntimeException(missing.joinToString(","))
        }
        report("Sandbox connected in ${SystemClock.elapsedRealtime() - started}ms")
        sandbox = created
        return created
    }

    private class Stopped(val status: Status) : Exception()

    private fun <T> await(pending: ListenableFuture<T>, cancellation: CancellationSignal, deadline: Long): T {
        while (true) {
            val left = checkRunning(cancellation, deadline)
            try {
                return pending.get(minOf(left, POLL_MILLIS), TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                // Poll again.
            }
        }
    }

    /**
     * The sandbox compiles scripts in strict mode. The upstream solver is an ordinary script: from
     * EJS 0.9.0 it declares a `structuredClone` polyfill inside a block, which strict mode hides.
     * An indirect eval restores the semantics that the solver is written for.
     */
    private fun asSloppyScript(code: String) = "(0,eval)(${JSONObject.quote(code)});void 0"

    /** The milliseconds left, or the reason to stop. */
    private fun checkRunning(cancellation: CancellationSignal, deadline: Long): Long {
        if (cancellation.isCanceled) throw Stopped(Status.CANCELLED)
        val left = deadline - SystemClock.elapsedRealtime()
        if (left <= 0) throw Stopped(Status.TIMEOUT)
        return left
    }

    private fun frame(status: Status, output: ByteArray = byteArrayOf()) = byteArrayOf(status.ordinal.toByte()) + output

    companion object {
        /** The real players need far less. Exceeding it ends the sandbox process. */
        const val HEAP_BYTES = 256L * 1024 * 1024
        const val EVALUATION_MILLIS = 14_000L
        private const val POLL_MILLIS = 25L
        private const val RETURN_BYTES = 1024 * 1024

        /** Without these the app cannot stop a job, cap its memory, or hand it a whole player. */
        val REQUIRED_FEATURES = listOf(
            JavaScriptSandbox.JS_FEATURE_ISOLATE_TERMINATION,
            JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE,
            JavaScriptSandbox.JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT,
        )

        private val RETIRING = setOf(
            Status.TIMEOUT, Status.CANCELLED, Status.WORKER_DIED, Status.INTERRUPTED, Status.LOAD_ERROR,
        )

        // Strings only, one argument per call: the same contract as the former native bridge, which also
        // had no WebAssembly. Removing it narrows the surface; the process is still the boundary.
        private const val CAPTURE = "delete globalThis.WebAssembly;globalThis.__downwind=[];console.log=function(){" +
            "__downwind.push(arguments.length===1&&typeof arguments[0]==='string'?arguments[0]:null)};''"
        private const val COLLECT = "(function(a){return a.length===0?'N':a.length!==1||typeof a[0]!=='string'?'E':" +
            "a[0].length>${EvaluatorProtocol.RESULT_LIMIT}?'L':'R'+a[0]})(globalThis.__downwind)"
    }
}
