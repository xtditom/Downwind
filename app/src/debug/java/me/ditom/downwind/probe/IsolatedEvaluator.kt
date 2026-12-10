package me.ditom.downwind.probe

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.util.JsonReader
import android.util.JsonToken
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import me.ditom.downwind.probe.EvaluatorProtocol.Mode
import me.ditom.downwind.probe.EvaluatorProtocol.Status

internal class IsolatedEvaluator(
    private val context: Context,
    private val traceLifecycle: Boolean,
    private val report: (String) -> Unit,
) : Closeable {
    constructor(context: Context, report: (String) -> Unit) : this(context, false, report)

    private val io = Executors.newFixedThreadPool(2)
    private val callbacks = HandlerThread("evaluator-replies").apply { start() }

    data class Outcome(
        val status: Status,
        val bytes: ByteArray = byteArrayOf(),
        val workerPid: Int = -1,
        val boundary: Boolean = false,
        val diedBeforeUnbind: Boolean = false,
    )
    private data class Event(val kind: Int, val uid: Int, val data: Bundle)

    fun evaluate(
        source: ByteArray,
        mode: Mode = Mode.NORMAL,
        fixture: String = "",
        declaredLength: Int = source.size,
        budget: Long = if (mode.bounded) V8DeviceProbe.BOUNDED_PARENT_MS else 7000,
        cancellation: CancellationSignal? = null,
        operationDeadline: Long = Long.MAX_VALUE,
        program: SolverProgram? = null,
        armed: (() -> Unit)? = null,
    ): Outcome {
        if (!inFlight.compareAndSet(false, true)) return Outcome(Status.BUSY)
        try {
            if (unsafeToRebind.get()) return Outcome(Status.TEARDOWN_ERROR)
            if (source.isEmpty() || source.size > EvaluatorProtocol.SOURCE_LIMIT) return Outcome(Status.BAD_INPUT)
            if (mode.bounded) {
                if (budget !in 1..V8DeviceProbe.BOUNDED_PARENT_MS) return Outcome(Status.BAD_INPUT)
                if (!hasBoundedMemoryHeadroom()) return Outcome(Status.LOAD_ERROR)
            }
            return transact(source, mode, fixture, declaredLength, budget, cancellation, operationDeadline, armed, program)
        } finally {
            inFlight.set(false)
        }
    }

    private fun hasBoundedMemoryHeadroom(): Boolean {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        val available = try {
            File("/proc/meminfo").useLines { lines ->
                lines.firstOrNull { it.startsWith("MemAvailable:") }
                    ?.split(Regex("\\s+"))?.getOrNull(1)?.toLongOrNull()
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
        report("Bounded evaluator admission availableKiB=$available lowMemory=${info.lowMemory}")
        return !info.lowMemory && available != null && available >= V8DeviceProbe.BOUNDED_MIN_AVAILABLE_KIB
    }

    private fun transact(
        source: ByteArray, mode: Mode, fixture: String, declaredLength: Int, budget: Long,
        cancellation: CancellationSignal?, operationDeadline: Long, armed: (() -> Unit)?,
        program: SolverProgram?,
    ): Outcome {
        val id = ids.incrementAndGet()
        val boundAt = SystemClock.elapsedRealtime()
        fun trace(stage: String) {
            if (traceLifecycle) report(lifecycleEvent("parent", id, stage))
        }
        trace("job_created mode=$mode")
        val binder = CompletableFuture<IBinder>()
        val events = ArrayBlockingQueue<Event>(4)
        val accepting = AtomicBoolean(true)
        val death = CountDownLatch(1)
        val diedAt = AtomicLong(-1)
        val recipient = IBinder.DeathRecipient {
            diedAt.set(SystemClock.elapsedRealtime())
            val entered = if (traceLifecycle) lifecycleEvent("parent", id, "death_callback_enter") else null
            death.countDown()
            if (entered != null) {
                val completed = lifecycleEvent("parent", id, "death_callback_exit")
                report(entered)
                report(completed)
            }
        }
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                trace("service_connected")
                binder.complete(service)
            }
            override fun onServiceDisconnected(name: ComponentName) { trace("service_disconnected") }
            override fun onNullBinding(name: ComponentName) {
                binder.completeExceptionally(IllegalStateException("Evaluator returned no Binder"))
            }
        }
        val replies = Messenger(Handler(callbacks.looper) { message ->
            if (accepting.get() && message.arg1 == id && message.arg2 == EvaluatorProtocol.VERSION) {
                if (traceLifecycle) trace("reply_enqueued kind=${message.what}")
                events.offer(Event(message.what, message.sendingUid, message.data))
            } else {
                trace("reply_discarded")
            }
            true
        })
        val intent = Intent(context, IsolatedEvaluatorService::class.java)
        val descriptors = mutableListOf<ParcelFileDescriptor>()
        val pipeTargets = mutableSetOf<String>()
        var bound = false
        var peer: IBinder? = null
        var reader: Future<ByteArray>? = null
        var writer: Future<*>? = null
        var workerUid: Int? = null
        var workerPid = -1
        var startPss = -1
        var endPss = -1
        var peak = -1
        var evalMillis = -1L
        var startup = -1L
        var boundMillis = -1L
        var jni = -1L
        var inputMillis = -1L
        var outputMillis = -1L
        var validation = -1L
        var resultAt = -1L
        var resultLength = 0
        var deadline = operationDeadline
        var armedAt = -1L
        var boundary = false
        var kernelDeath = false
        var resultBytes = byteArrayOf()
        var status: Status
        val ioStopped = CountDownLatch(2)
        val sourceWriteAt = AtomicLong(-1)
        val sourceWriteDoneAt = AtomicLong(-1)
        try {
            val input = ParcelFileDescriptor.createPipe().also { descriptors.addAll(it) }
            val output = ParcelFileDescriptor.createPipe().also { descriptors.addAll(it) }
            pipeTargets += Os.readlink("/proc/self/fd/${input[0].fd}")
            pipeTargets += Os.readlink("/proc/self/fd/${output[0].fd}")
            check(pipeTargets.size == 2 && pipeTargets.all { it.startsWith("pipe:[") })
            val instance = "eval_" + UUID.randomUUID().toString().replace("-", "")
            bound = context.bindIsolatedService(intent, Context.BIND_AUTO_CREATE, instance, context.mainExecutor, connection)
            check(bound) { "Named evaluator bind rejected" }
            trace("bind_requested")
            peer = binder.get(minOf(5000, maxOf(1, operationDeadline - SystemClock.elapsedRealtime())), MILLISECONDS)
            boundMillis = SystemClock.elapsedRealtime() - boundAt
            peer.linkToDeath(recipient, 0)
            deadline = minOf(operationDeadline, SystemClock.elapsedRealtime() + budget)
            trace("job_deadline deadline=$deadline")
            Messenger(peer).send(Message.obtain(null, EvaluatorProtocol.JOB, id, EvaluatorProtocol.VERSION).apply {
                replyTo = replies
                data = Bundle().apply {
                    putParcelable("source", input[0])
                    putParcelable("result", output[1])
                    putInt("length", declaredLength)
                    putLong("deadline", deadline)
                    putInt("mode", mode.ordinal)
                    putString("fixture", fixture)
                    program?.let {
                        putInt("prefixLength", it.prefixLength)
                        putString("prefixSha256", it.prefixSha256)
                        putInt("preambleLength", it.preambleLength)
                        putString("preambleSha256", it.preambleSha256)
                    }
                    if (traceLifecycle) putBoolean("traceLifecycle", true)
                }
            })
            input[0].closeQuietly()
            output[1].closeQuietly()
            reader = io.submit<ByteArray> {
                try {
                    ParcelFileDescriptor.AutoCloseInputStream(output[0]).use { stream ->
                        val bytes = ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        val ceiling = EvaluatorProtocol.RESULT_LIMIT + 1
                        while (bytes.size() < ceiling) {
                            val length = stream.read(chunk, 0, minOf(chunk.size, ceiling - bytes.size()))
                            if (length < 0) break
                            bytes.write(chunk, 0, length)
                        }
                        bytes.toByteArray()
                    }
                } finally {
                    trace("result_reader_closed")
                    ioStopped.countDown()
                }
            }
            writer = io.submit {
                try {
                    sourceWriteAt.set(SystemClock.elapsedRealtime())
                    ParcelFileDescriptor.AutoCloseOutputStream(input[1]).use { it.write(source) }
                    sourceWriteDoneAt.set(SystemClock.elapsedRealtime())
                } finally {
                    trace("source_writer_closed")
                    ioStopped.countDown()
                }
            }
            while (true) {
                val left = deadline - SystemClock.elapsedRealtime()
                if (cancellation?.isCanceled == true || left <= 0 || !peer.isBinderAlive) {
                    kernelDeath = death.count == 0L || !peer.isBinderAlive
                    status = when {
                        cancellation?.isCanceled == true -> Status.CANCELLED
                        left <= 0 -> Status.TIMEOUT
                        else -> Status.WORKER_DIED
                    }
                    break
                }
                val pollAt = if (traceLifecycle) SystemClock.elapsedRealtime() else 0
                val event = events.poll(minOf(left, 25), MILLISECONDS)
                if (traceLifecycle) {
                    val waited = SystemClock.elapsedRealtime() - pollAt
                    if (waited > 100) trace("poll_resumed waitMs=$waited")
                }
                if (event == null) continue
                if (SystemClock.elapsedRealtime() >= deadline) {
                    status = Status.TIMEOUT
                    break
                }
                check(event.uid > 0 && event.uid != Process.myUid() && (workerUid == null || event.uid == workerUid))
                workerUid = event.uid
                when (event.kind) {
                    EvaluatorProtocol.ARMED -> {
                        check(workerPid == -1)
                        workerPid = event.data.getInt("pid", -1)
                        check(workerPid > 0 && workerPid != Process.myPid())
                        check(event.data.getString("version") == EvaluatorProtocol.RUNTIME_VERSION)
                        startPss = event.data.getInt("pss", -1)
                        boundary = event.data.getBoolean("boundary")
                        armedAt = SystemClock.elapsedRealtime()
                        if (traceLifecycle) trace("armed_processed workerPid=$workerPid")
                        startup = armedAt - boundAt
                        jni = event.data.getLong("jni", -1)
                        armed?.invoke()
                    }
                    EvaluatorProtocol.RESULT -> {
                        status = Status.entries[event.data.getInt("status", -1)]
                        resultAt = SystemClock.elapsedRealtime()
                        inputMillis = event.data.getLong("read", -1)
                        outputMillis = event.data.getLong("write", -1)
                        if (status == Status.OK) {
                            check(workerPid > 0)
                            resultLength = event.data.getInt("length", -1)
                            check(resultLength in 1..EvaluatorProtocol.RESULT_LIMIT)
                        }
                        evalMillis = event.data.getLong("eval", -1)
                        endPss = event.data.getInt("pss", -1)
                        peak = event.data.getInt("peak", -1)
                        break
                    }
                    else -> error("Invalid evaluator response")
                }
            }
        } catch (_: TimeoutException) {
            status = Status.TIMEOUT
        } catch (error: Exception) {
            report("Evaluator transport error | ${error.javaClass.simpleName}")
            status = Status.PROTOCOL_ERROR
        }

        if (traceLifecycle) trace("decision status=$status deadline=$deadline observedDeath=$kernelDeath")
        // Close Binder control before teardown so any late reply from this job is ignored.
        accepting.set(false)
        val teardownAt = SystemClock.elapsedRealtime()
        trace("retire_start")
        val unbound = try {
            if (bound) context.unbindService(connection)
            true
        } catch (_: IllegalArgumentException) {
            false
        }
        val releasedAt = SystemClock.elapsedRealtime()
        trace("unbind_returned")
        val confirmedDead = if (peer == null) !bound else death.await(2000, MILLISECONDS) && !peer.isBinderAlive
        if (traceLifecycle) trace("death_confirmed value=$confirmedDead")
        // The service can retain a duplicate write end in Binder parcel state until it exits.
        // Finish the bounded drain after confirmed death, then validate the full result.
        if (status == Status.OK && confirmedDead) {
            try {
                writer?.get(maxOf(1, deadline - SystemClock.elapsedRealtime()), MILLISECONDS)
                val bytes = checkNotNull(reader).get(maxOf(1, deadline - SystemClock.elapsedRealtime()), MILLISECONDS)
                check(bytes.size == resultLength)
                val validateAt = SystemClock.elapsedRealtime()
                status = if (validJson(bytes)) Status.OK else Status.BAD_JSON
                validation = SystemClock.elapsedRealtime() - validateAt
                if (SystemClock.elapsedRealtime() >= deadline) status = Status.TIMEOUT
                if (cancellation?.isCanceled == true) status = Status.CANCELLED
                if (status == Status.OK) resultBytes = bytes
            } catch (_: TimeoutException) {
                status = Status.TIMEOUT
            } catch (_: Exception) {
                status = Status.PROTOCOL_ERROR
            }
        }
        descriptors.forEach { it.closeQuietly() }
        if (reader == null) ioStopped.countDown()
        if (writer == null) ioStopped.countDown()
        val drained = ioStopped.await(1000, MILLISECONDS)
        val pipesClosed = drained && noLivePipes(pipeTargets)
        if (traceLifecycle) trace("cleanup_complete pipesClosed=$pipesClosed")
        if (!unbound || !confirmedDead || !pipesClosed) {
            unsafeToRebind.set(true)
            status = Status.TEARDOWN_ERROR
        }
        val completedAt = SystemClock.elapsedRealtime()
        report("Evaluator timing $id | $mode $status pid=$workerPid startMono=$boundAt " +
            "bound=${boundMillis}ms ready=${startup}ms jni=${jni}ms read=${inputMillis}ms " +
            "sourceWriteMono=${sourceWriteAt.get()} sourceDoneMono=${sourceWriteDoneAt.get()} " +
            "eval=${evalMillis}ms write=${outputMillis}ms validate=${validation}ms " +
            "reply=${if (resultAt < 0) -1 else resultAt - boundAt}ms " +
            "release=${releasedAt - teardownAt}ms deathMono=${diedAt.get()} " +
            "deathWait=${if (diedAt.get() < 0) -1 else maxOf(0, diedAt.get() - releasedAt)}ms " +
            "total=${completedAt - boundAt}ms")
        report("Evaluator job $id | $mode $status uid=$workerUid pid=$workerPid bind=${startup}ms eval=${evalMillis}ms " +
            "source=${source.size}B result=${resultBytes.size}B mainPss=${Debug.getPss()}KiB " +
            "workerPss=$startPss/$endPss KiB peakRss=$peak KiB boundary=$boundary " +
            "death=$confirmedDead beforeUnbind=$kernelDeath " +
            "armedToExit=${if (kernelDeath && armedAt >= 0) teardownAt - armedAt else -1}ms " +
            "teardown=${SystemClock.elapsedRealtime() - teardownAt}ms pipesClosed=$pipesClosed")
        if (traceLifecycle) trace("return status=$status")
        return Outcome(status, if (status == Status.OK) resultBytes else byteArrayOf(), workerPid, boundary, kernelDeath)
    }

    override fun close() {
        io.shutdown()
        callbacks.quitSafely()
        callbacks.join(1000)
    }

    private fun noLivePipes(targets: Set<String>): Boolean {
        val fds = File("/proc/self/fd").list() ?: return false
        return fds.none { fd ->
            try {
                Os.readlink("/proc/self/fd/$fd") in targets
            } catch (_: ErrnoException) {
                false // The descriptor can disappear between listing and readlink.
            }
        }
    }

    companion object {
        private val inFlight = AtomicBoolean()
        private val unsafeToRebind = AtomicBoolean()
        private val ids = AtomicInteger()

        private fun validJson(bytes: ByteArray): Boolean = try {
            JsonReader(StringReader(EvaluatorProtocol.utf8(bytes))).use { reader ->
                reader.peek() == JsonToken.BEGIN_OBJECT && readValue(reader, 0) && reader.peek() == JsonToken.END_DOCUMENT
            }
        } catch (_: IOException) {
            false
        } catch (_: IllegalStateException) {
            false
        }

        private fun readValue(reader: JsonReader, depth: Int): Boolean {
            if (depth > 32) return false
            when (reader.peek()) {
                JsonToken.BEGIN_OBJECT -> {
                    reader.beginObject()
                    val keys = mutableSetOf<String>()
                    while (reader.hasNext()) {
                        if (!keys.add(reader.nextName()) || !readValue(reader, depth + 1)) return false
                    }
                    reader.endObject()
                }
                JsonToken.BEGIN_ARRAY -> {
                    reader.beginArray()
                    while (reader.hasNext()) if (!readValue(reader, depth + 1)) return false
                    reader.endArray()
                }
                JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
                JsonToken.BOOLEAN -> reader.nextBoolean()
                JsonToken.NULL -> reader.nextNull()
                else -> return false
            }
            return true
        }
    }
}
