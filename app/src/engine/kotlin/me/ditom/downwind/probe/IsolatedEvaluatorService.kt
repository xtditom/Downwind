package me.ditom.downwind.probe

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.Executors
import kotlin.concurrent.thread

internal object EvaluatorProtocol {
    const val VERSION = 1
    const val JOB = 1
    const val ARMED = 2
    const val RESULT = 3
    const val SOURCE_LIMIT = 8 * 1024 * 1024
    const val RESULT_LIMIT = 256 * 1024
    const val REVISION = "ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed"
    const val RUNTIME_VERSION = "0.18.0"
    const val QUICKJS_WALL_SOURCE = "console.log('{\"answer\":42}');"
    val fixtureName = Regex("evaluator-[0-9a-f]{32}")

    enum class Mode(val v8: Boolean = false, val bounded: Boolean = false) {
        NORMAL, INTERRUPT, HARD_CPU, HARD_WALL, DELAY,
        V8_STARTUP(true), V8_FIXTURE(true), V8_WALL(true), V8_WRONG_REPLY(true), V8_DELAY(true), QUICKJS_WALL,
        V8_BOUNDED_FIXTURE(true, true), V8_BOUNDED_STARTUP(true, true), V8_BOUNDED_WALL(true, true),
        V8_BOUNDED_RSS_PROBE(true, true), V8_LIVE_REFERENCE(true, true);

        val v8Startup get() = this != V8_FIXTURE && this != V8_BOUNDED_FIXTURE && this != V8_LIVE_REFERENCE
    }

    /** The only modes a non-debuggable application build admits. The rest are diagnostics and fault injection. */
    val applicationModes = setOf(Mode.V8_BOUNDED_STARTUP, Mode.V8_LIVE_REFERENCE)
    // Keep the first six values in sync with the JNI result frame.
    enum class Status {
        OK, EVALUATION_ERROR, OUTPUT_LIMIT, INTERRUPTED, NO_OUTPUT, BAD_INPUT, BAD_JSON,
        TIMEOUT, CANCELLED, WORKER_DIED, BUSY, PROTOCOL_ERROR, LOAD_ERROR, TEARDOWN_ERROR,
    }

    private fun strictUtf8() = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)

    fun utf8(bytes: ByteArray, offset: Int = 0): String =
        strictUtf8().decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset)).toString()

    fun validateSourceUtf8(bytes: ByteArray): Boolean {
        val input = ByteBuffer.wrap(bytes)
        val scratch = CharBuffer.allocate(minOf(bytes.size, 8192))
        val decoder = strictUtf8()
        while (true) {
            val result = decoder.decode(input, scratch, true)
            if (result.isError) return false
            if (result.isUnderflow) break
            scratch.clear()
        }
        scratch.clear()
        while (true) {
            // Android's decoder can defer reporting a truncated sequence until flush.
            val result = decoder.flush(scratch)
            if (!result.isOverflow) return result.isUnderflow
            scratch.clear()
        }
    }
}

class IsolatedEvaluatorService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private val messenger = Messenger(Handler(Looper.getMainLooper(), ::receive))
    private var used = false

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private external fun nativeVersion(): String
    private external fun armLimits(wallMillis: Int, cpuSeconds: Int): Boolean
    private external fun blockForWallProbe()
    private external fun sampleEvaluation()
    private external fun nativeEvaluate(source: ByteArray, deadline: Long): ByteArray

    @Suppress("DEPRECATION")
    private fun receive(message: Message): Boolean {
        val data = message.data
        val source = data.getParcelable<ParcelFileDescriptor>("source")
        val result = data.getParcelable<ParcelFileDescriptor>("result")
        val reply = message.replyTo
        val id = message.arg1
        val length = data.getInt("length")
        val deadline = data.getLong("deadline")
        val mode = EvaluatorProtocol.Mode.entries.getOrNull(data.getInt("mode", -1))
        val fixture = data.getString("fixture").orEmpty()
        val trace = data.getBoolean("traceLifecycle")
        val program = SolverProgram.restore(
            data.getInt("prefixLength"), data.getString("prefixSha256").orEmpty(),
            data.getInt("preambleLength"), data.getString("preambleSha256").orEmpty(),
        )
        val deadlineLimit = if (mode?.bounded == true) V8DeviceProbe.BOUNDED_PARENT_MS else 8_000L
        val valid = message.sendingUid == applicationInfo.uid && reply != null && id > 0 &&
            message.what == EvaluatorProtocol.JOB && message.arg2 == EvaluatorProtocol.VERSION &&
            source != null && result != null && length in 1..EvaluatorProtocol.SOURCE_LIMIT &&
            mode != null && deadline - SystemClock.elapsedRealtime() in 1..deadlineLimit &&
            (!mode.v8 || V8DeviceProbe.isPackaged(this)) &&
            (fixture.isEmpty() || EvaluatorProtocol.fixtureName.matches(fixture)) &&
            (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 ||
                mode in EvaluatorProtocol.applicationModes && fixture.isEmpty() && !trace)
        if (!valid || used) {
            source?.closeQuietly()
            result?.closeQuietly()
            if (message.sendingUid == applicationInfo.uid && reply != null) {
                val status = if (used) EvaluatorProtocol.Status.BUSY else EvaluatorProtocol.Status.BAD_INPUT
                send(reply, EvaluatorProtocol.RESULT, id, Bundle().apply { putInt("status", status.ordinal) })
            }
            return true
        }
        used = true
        if (trace) Log.i("DownwindWall", lifecycleEvent("worker", id, "admitted deadline=$deadline"))
        worker.execute {
            runJob(checkNotNull(reply), id, checkNotNull(source), checkNotNull(result),
                length, deadline, checkNotNull(mode), fixture, trace, program)
        }
        return true
    }

    private fun runJob(
        reply: Messenger, id: Int, source: ParcelFileDescriptor, result: ParcelFileDescriptor,
        length: Int, deadline: Long, mode: EvaluatorProtocol.Mode, fixture: String, trace: Boolean,
        program: SolverProgram?,
    ) {
        fun mark(stage: String) {
            if (trace) Log.i("DownwindWall", lifecycleEvent("worker", id, stage))
        }
        var status = EvaluatorProtocol.Status.LOAD_ERROR
        var size = 0
        var elapsed = 0L
        var readMillis = -1L
        var writeMillis = -1L
        stage("job_start")
        try {
            ParcelFileDescriptor.AutoCloseInputStream(source).use { input ->
                ParcelFileDescriptor.AutoCloseOutputStream(result).use outputScope@ { output ->
                    check(Process.myUid() != applicationInfo.uid &&
                        checkSelfPermission(Manifest.permission.INTERNET) != PackageManager.PERMISSION_GRANTED)
                    val jniAt = SystemClock.elapsedRealtime()
                    stage("jni_load_start")
                    System.loadLibrary("downwind_evaluator_jni")
                    val version = nativeVersion()
                    val jniMillis = SystemClock.elapsedRealtime() - jniAt
                    check(version == EvaluatorProtocol.RUNTIME_VERSION)
                    stage("jni_load_done")
                    stage("limits_start")
                    check(armLimits(when {
                        mode.bounded -> V8DeviceProbe.BOUNDED_WALL_MS
                        mode == EvaluatorProtocol.Mode.HARD_WALL -> 700
                        else -> 6500
                    },
                        when {
                            mode == EvaluatorProtocol.Mode.HARD_CPU -> 1
                            mode.bounded -> V8DeviceProbe.BOUNDED_CPU_SECONDS
                            mode.v8 -> 5
                            else -> 3
                        }))
                    stage("limits_armed")
                    mark("guard_armed")
                    if (mode.bounded) {
                        sampleBoundedRss()
                        // Keep sampling until the isolated one-job process exits.
                        startEvaluationSampler { sampleBoundedRss() }
                    }
                    send(reply, EvaluatorProtocol.ARMED, id, Bundle().apply {
                        putInt("pid", Process.myPid())
                        putString("version", version)
                        putLong("jni", jniMillis)
                        putInt("pss", Debug.getPss().toInt())
                        if (fixture.isNotEmpty()) putBoolean("boundary", checkBoundary(fixture))
                    })
                    status = EvaluatorProtocol.Status.BAD_INPUT
                    val readAt = SystemClock.elapsedRealtime()
                    stage("source_read_start")
                    val bytes = ByteArray(length)
                    var offset = 0
                    while (offset < length) {
                        val read = input.read(bytes, offset, length - offset)
                        if (read < 0) return@outputScope
                        offset += read
                    }
                    if (input.read() != -1) return@outputScope
                    stage("source_read_done")
                    stage("utf8_start")
                    // Validate without materializing a String. JNI also rejects embedded NULs.
                    if (!EvaluatorProtocol.validateSourceUtf8(bytes)) return@outputScope
                    if (mode == EvaluatorProtocol.Mode.QUICKJS_WALL &&
                        !bytes.contentEquals(EvaluatorProtocol.QUICKJS_WALL_SOURCE.encodeToByteArray())
                    ) return@outputScope
                    stage("utf8_done")
                    readMillis = SystemClock.elapsedRealtime() - readAt
                    if (SystemClock.elapsedRealtime() >= deadline) {
                        status = EvaluatorProtocol.Status.TIMEOUT
                        return@outputScope
                    }
                    if (mode == EvaluatorProtocol.Mode.HARD_WALL) blockForWallProbe()
                    if (mode == EvaluatorProtocol.Mode.DELAY || mode == EvaluatorProtocol.Mode.V8_DELAY) Thread.sleep(600)
                    val started = SystemClock.elapsedRealtime()
                    val evalDeadline = if (mode == EvaluatorProtocol.Mode.INTERRUPT) {
                        minOf(deadline, started + 125)
                    } else deadline
                    val sampler = if (!mode.bounded && bytes.size >= 256 * 1024) {
                        startEvaluationSampler(::sampleEvaluation)
                    } else null
                    stage("runtime_eval_start")
                    val frame = try {
                        if (mode.v8) V8DeviceProbe.evaluate(this@IsolatedEvaluatorService, bytes, mode, program)
                        else nativeEvaluate(bytes, evalDeadline)
                    } finally {
                        sampler?.interrupt()
                    }
                    stage("runtime_eval_done")
                    elapsed = SystemClock.elapsedRealtime() - started
                    status = EvaluatorProtocol.Status.entries[frame[0].toInt()]
                    if (trace) mark("fixture_complete status=$status")
                    if (status == EvaluatorProtocol.Status.OK && mode == EvaluatorProtocol.Mode.V8_BOUNDED_RSS_PROBE) {
                        // Exercise the same stop without forcing the device to allocate 512 MiB.
                        sampleBoundedRss(limitKiB = 1)
                    }
                    if (status == EvaluatorProtocol.Status.OK &&
                        (mode == EvaluatorProtocol.Mode.V8_WALL || mode == EvaluatorProtocol.Mode.V8_BOUNDED_WALL ||
                            mode == EvaluatorProtocol.Mode.QUICKJS_WALL)
                    ) {
                        stage("wall_control_wait")
                        Thread.sleep(if (mode.bounded) V8DeviceProbe.BOUNDED_PARENT_MS else 10_000)
                        error("Independent wall guard failed to stop the worker")
                    }
                    if (mode == EvaluatorProtocol.Mode.V8_WRONG_REPLY) {
                        send(reply, EvaluatorProtocol.RESULT, -id, Bundle().apply {
                            putInt("status", EvaluatorProtocol.Status.LOAD_ERROR.ordinal)
                        })
                    }
                    if (status == EvaluatorProtocol.Status.OK) {
                        size = frame.size - 1
                        val writeAt = SystemClock.elapsedRealtime()
                        stage("result_write_start")
                        output.write(frame, 1, size)
                        stage("result_write_done")
                        writeMillis = SystemClock.elapsedRealtime() - writeAt
                    }
                }
            }
        } catch (_: LinkageError) {
            status = EvaluatorProtocol.Status.LOAD_ERROR
        } catch (_: IOException) {
            if (status == EvaluatorProtocol.Status.OK) status = EvaluatorProtocol.Status.PROTOCOL_ERROR
        } catch (_: RuntimeException) {
            if (status != EvaluatorProtocol.Status.LOAD_ERROR) status = EvaluatorProtocol.Status.PROTOCOL_ERROR
        } finally {
            source.closeQuietly()
            result.closeQuietly()
            stage("worker_pipes_closed")
            mark("worker_pipes_closed")
        }
        send(reply, EvaluatorProtocol.RESULT, id, Bundle().apply {
            putInt("status", status.ordinal)
            putInt("length", if (status == EvaluatorProtocol.Status.OK) size else 0)
            putLong("eval", elapsed)
            putLong("read", readMillis)
            putLong("write", writeMillis)
            putInt("pss", Debug.getPss().toInt())
            putInt("peak", if (mode.bounded) sampleBoundedRss() else peakRss())
        })
        stage("result_sent")
    }

    private fun stage(name: String) {
        Log.i("DownwindEvaluator", "$name mono=${SystemClock.elapsedRealtime()} cpu=${Process.getElapsedCpuTime()}")
    }

    private fun startEvaluationSampler(sample: () -> Unit) = thread(name = "evaluator-sample", isDaemon = true) {
        try {
            while (true) {
                Thread.sleep(250)
                sample()
            }
        } catch (_: InterruptedException) {
            // Native evaluation returned, or the worker is shutting down.
        }
    }

    private fun sampleBoundedRss(limitKiB: Int = V8DeviceProbe.BOUNDED_RSS_KIB): Int {
        val peak = try {
            peakRss()
        } catch (_: SecurityException) {
            -1
        }
        stage("bounded_rss_sample peakKiB=$peak")
        if (peak <= 0 || peak >= limitKiB) {
            stage("bounded_rss_stop reason=${if (peak <= 0) "sample_unavailable" else "limit"} limitKiB=$limitKiB")
            Process.killProcess(Process.myPid())
            error("Bounded evaluator failed its RSS check")
        }
        return peak
    }

    private fun peakRss(): Int = try {
        File("/proc/self/status").useLines { lines ->
            lines.firstOrNull { it.startsWith("VmHWM:") }
                ?.split(Regex("\\s+"))?.getOrNull(1)?.toIntOrNull() ?: -1
        }
    } catch (_: IOException) {
        -1
    }

    private fun checkBoundary(name: String): Boolean {
        val base = File(applicationInfo.dataDir)
        fun denied(directory: String): Boolean = try {
            Os.close(Os.open(File(base, "$directory/$name").path, OsConstants.O_RDONLY, 0))
            false
        } catch (error: ErrnoException) {
            error.errno in listOf(OsConstants.EACCES, OsConstants.EPERM, OsConstants.ENOENT)
        }
        val socketDenied = try {
            Os.close(Os.socket(OsConstants.AF_INET, OsConstants.SOCK_STREAM, 0))
            false
        } catch (error: ErrnoException) {
            error.errno in listOf(OsConstants.EACCES, OsConstants.EPERM)
        }
        return denied("files") && denied("cache") && socketDenied
    }

    private fun send(reply: Messenger, kind: Int, id: Int, data: Bundle) {
        try {
            reply.send(Message.obtain(null, kind, id, EvaluatorProtocol.VERSION).apply { this.data = data })
        } catch (_: RemoteException) {
            // The named binding and kernel timer own worker lifetime if the caller disappears.
        }
    }
}

internal fun ParcelFileDescriptor.closeQuietly() {
    try { close() } catch (_: IOException) { }
}
