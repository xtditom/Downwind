package me.ditom.downwind.probe

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import android.system.OsConstants
import android.util.Log
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal object IsolationProbe {
    private const val TAG = "DownwindIsolation"
    private val worker = Executors.newSingleThreadExecutor()
    private var runs = 0

    fun run(context: Context, onResult: (String) -> Unit) {
        worker.execute {
            val lines = mutableListOf("Isolation run ${++runs} | main uid=${Process.myUid()} pid=${Process.myPid()}")
            val token = "isolation-${UUID.randomUUID().toString().replace("-", "")}"
            val base = File(context.applicationInfo.dataDir)
            val privateFile = File(base, "files/$token")
            val cacheFile = File(base, "cache/$token")
            var passed = false
            try {
                val pids = mutableSetOf<Int>()
                check(privateFile.parentFile?.canonicalFile == context.filesDir.canonicalFile)
                check(cacheFile.parentFile?.canonicalFile == context.cacheDir.canonicalFile)
                privateFile.writeText("synthetic private fixture")
                cacheFile.writeText("synthetic cache fixture")
                check(privateFile.readText() == "synthetic private fixture" && cacheFile.readText() == "synthetic cache fixture")
                val mainMount = IsolationIpc.mountNamespace()
                check(context.checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED)
                val loopback = InetAddress.getByName("127.0.0.1")
                ServerSocket(0, 1, loopback).use { listener ->
                    listener.soTimeout = 1000
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress(loopback, listener.localPort), 1000)
                        listener.accept().use { peer -> check(peer.inetAddress.isLoopbackAddress) }
                    }
                    lines += "Main control PASS | private and cache fixtures readable, INTERNET granted, loopback TCP connected, mnt=$mainMount"
                    Session(context).use { session ->
                        val pid = session.describe(lines, pids)
                        val boundary = session.call(IsolationIpc.CHECK, "$token ${listener.localPort}")
                        check(privateFile.readText() == "synthetic private fixture" && cacheFile.readText() == "synthetic cache fixture")
                        val fileBoundary = verifyBoundary(boundary, IsolationIpc.pathProof(privateFile, cacheFile), mainMount)
                        lines += "OS boundary PASS | $fileBoundary, exact paths matched | ${boundary.text.substringBefore(" paths=")}"
                        exerciseIpc(session, lines)
                        val sleeping = session.send(IsolationIpc.STALL)
                        session.expect(sleeping, IsolationIpc.STARTED)
                        Thread.sleep(150)
                        val cancelledAt = SystemClock.elapsedRealtime()
                        session.send(IsolationIpc.STOP)
                        val elapsed = session.requireDeath(cancelledAt, 3000)
                        lines += "Native cancellation PASS | pid=$pid Binder death and service disconnection in ${elapsed} ms"
                    }
                }
                Session(context).use { session ->
                    val pid = session.describe(lines, pids)
                    val cpu = session.send(IsolationIpc.CPU)
                    session.expect(cpu, IsolationIpc.STARTED)
                    val limit = session.expect(cpu, IsolationIpc.ARMED)
                    val elapsed = session.requireDeath(SystemClock.elapsedRealtime(), 4500)
                    lines += "Kernel CPU limit PASS | pid=$pid ${limit.text}, Binder death and service disconnection in ${elapsed} ms"
                }
                exerciseWallClock(context, token, pids, lines)
                Session(context).use { session ->
                    val pid = session.describe(lines, pids)
                    check(session.call(IsolationIpc.ECHO, "fresh worker").text == "fresh worker")
                    session.send(IsolationIpc.STOP)
                    session.requireDeath(SystemClock.elapsedRealtime(), 3000)
                    lines += "Fresh worker recovery PASS | pid=$pid replied and terminated"
                }
                passed = true
            } catch (error: Exception) {
                lines += "Isolation check FAIL | ${error.message ?: error.javaClass.simpleName}"
            } finally {
                val privateClean = !privateFile.exists() || privateFile.delete()
                val cacheClean = !cacheFile.exists() || cacheFile.delete()
                lines += "Fixture cleanup ${if (privateClean && cacheClean) "PASS" else "FAIL"}"
                passed = passed && privateClean && cacheClean
            }
            lines += "Isolation probe ${if (passed) "PASS" else "FAIL"}"
            lines.forEach { Log.i(TAG, it) }
            onResult(lines.drop(1).joinToString("\n"))
        }
    }

    private fun verifyBoundary(event: Event, pathProof: String, mainMount: String): String {
        val fields = event.text.split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }
        fun denied(key: String) = fields[key]?.toIntOrNull() in setOf(OsConstants.EACCES, OsConstants.EPERM)
        check(fields["paths"] == pathProof) { "Worker did not address the exact main app fixture paths" }
        val differentMount = fields["mnt"] != null && fields["mnt"] != "unavailable" && mainMount != "unavailable" && fields["mnt"] != mainMount
        val hidden = listOf("root", "private", "cache").all { fields[it]?.toIntOrNull() == OsConstants.ENOENT }
        check(denied("private") && denied("cache") || hidden) { "Expected both existing fixtures to be inaccessible | ${event.text}" }
        check(fields["internet"] == "false" && denied("tcp4") && denied("tcp6") && denied("udp4")) {
            "Expected INTERNET and IP socket permission denial | ${event.text}"
        }
        val mount = "worker mnt=${fields["mnt"]}, distinct readable namespaces=$differentMount"
        return if (hidden) "app-data directory hidden in worker view ($mount)" else "private-file permission denied ($mount)"
    }

    private fun exerciseIpc(session: Session, lines: MutableList<String>) {
        val echo = "e".repeat(IsolationIpc.LIMIT)
        val before = SystemClock.elapsedRealtimeNanos()
        check(session.call(IsolationIpc.ECHO, echo).text == echo)
        val echoUs = (SystemClock.elapsedRealtimeNanos() - before) / 1000
        check(session.expect(session.send(IsolationIpc.ECHO, echo + "e"), IsolationIpc.REJECT).text.contains("input limit"))
        check(session.expect(session.send(1000), IsolationIpc.REJECT).text == "invalid request")
        check(session.expect(session.send(IsolationIpc.CHECK, "invalid 1234"), IsolationIpc.REJECT).text == "invalid request")
        val overflow = session.send(IsolationIpc.OVERFLOW)
        session.expect(overflow, IsolationIpc.STARTED)
        check(session.expect(overflow, IsolationIpc.REJECT).text == "output limit")
        lines += "IPC limits PASS | 1024-byte echo in $echoUs µs, 1025-byte input/output rejected, malformed commands and fixture rejected"

        val delay = session.send(IsolationIpc.DELAY)
        session.expect(delay, IsolationIpc.STARTED)
        check(session.expect(session.send(IsolationIpc.ECHO, "overlap"), IsolationIpc.REJECT).text == "worker busy")
        session.rejectOnTimeout(delay)
        lines += "Single job, timeout and late result PASS | overlapping job rejected, 125 ms deadline expired, late reply discarded"
        val fail = session.send(IsolationIpc.FAIL)
        session.expect(fail, IsolationIpc.STARTED)
        check(session.expect(fail, IsolationIpc.ERROR).text == "controlled failure")
        check(session.call(IsolationIpc.ECHO, "recovered").text == "recovered")
        lines += "Controlled failure recovery PASS | next request completed in the same worker"
    }

    private fun exerciseWallClock(context: Context, token: String, pids: MutableSet<Int>, lines: MutableList<String>) {
        val cases = listOf("Named unbind" to IsolationIpc.BLOCK_CONTROL, "Kernel wall timer" to IsolationIpc.WALL_TIMER)
        for ((label, command) in cases) {
            try {
                Session(context, "${token.replace('-', '_')}_$command").use { session ->
                    val pid = session.describe(lines, pids)
                    session.expect(session.send(command), IsolationIpc.ARMED)
                    val armedAt = SystemClock.elapsedRealtime()
                    session.confirmControlStall()
                    val deathTime = if (command == IsolationIpc.BLOCK_CONTROL) {
                        session.unbindAndRequireDeath()
                    } else {
                        session.requireDeath(armedAt, 2500)
                    }
                    lines += "$label PASS | pid=$pid Binder death in $deathTime ms before 4 s native wall guard"
                }
            } catch (error: Exception) {
                lines += "$label UNRESOLVED | ${error.message ?: error.javaClass.simpleName}"
            }
        }
    }

    private data class Event(val kind: Int, val id: Int = 0, val text: String = "", val uid: Int = -1)

    private class Session(private val context: Context, instance: String? = null) : Closeable {
        private val binder = CompletableFuture<IBinder>()
        private val events = LinkedBlockingQueue<Event>()
        private val abandoned = AtomicInteger()
        private val callbacks = HandlerThread("downwind-isolation-replies").apply { start() }
        private val replies = Messenger(Handler(callbacks.looper) { message ->
            val bytes = message.data.getByteArray(IsolationIpc.PAYLOAD)
            val kind = when {
                bytes == null || bytes.size > IsolationIpc.LIMIT -> BAD_REPLY
                message.what == IsolationIpc.RESULT && abandoned.get() == message.arg1 -> LATE_REPLY
                else -> message.what
            }
            events.offer(Event(kind, message.arg1, if (kind == LATE_REPLY || kind == BAD_REPLY) "" else bytes!!.toString(Charsets.UTF_8), message.sendingUid))
            true
        })
        private val death = IBinder.DeathRecipient { events.offer(Event(DEATH)) }
        private val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                binder.complete(service)
            }

            override fun onServiceDisconnected(name: ComponentName) {
                events.offer(Event(DISCONNECTED))
            }

            override fun onNullBinding(name: ComponentName) {
                binder.completeExceptionally(IllegalStateException("Isolated service returned no Binder"))
            }
        }
        private val submittedAt = SystemClock.elapsedRealtime()
        private var bound = false
        private var remote: IBinder? = null
        private var linked = false
        private var nextId = 0
        private var workerUid: Int? = null
        private var observedDeath = false

        init {
            try {
                val intent = Intent(context, IsolationProbeService::class.java)
                bound = if (instance == null) {
                    context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                } else {
                    context.bindIsolatedService(intent, Context.BIND_AUTO_CREATE, instance, context.mainExecutor, connection)
                }
                check(bound) { "Isolated service bind rejected" }
                remote = binder.get(5, TimeUnit.SECONDS)
                checkNotNull(remote).linkToDeath(death, 0)
                linked = true
            } catch (error: Exception) {
                close()
                throw IllegalStateException("Isolated service did not bind: ${error.message}", error)
            }
        }

        private val bindMillis = SystemClock.elapsedRealtime() - submittedAt

        fun describe(lines: MutableList<String>, pids: MutableSet<Int>): Int {
            val info = call(IsolationIpc.INFO)
            val totals = Regex("uid=(\\d+) pid=(\\d+) pssKiB=(\\d+) jni=loaded").matchEntire(info.text)
            checkNotNull(totals) { "Missing JNI and process identity" }
            val (_, uid, pid, pss) = totals.groupValues
            check(uid.toInt() == info.uid && info.uid != Process.myUid() && pid.toInt() != Process.myPid()) {
                "Expected distinct process and Binder caller UID"
            }
            check(pids.add(pid.toInt())) { "Expected a fresh isolated worker PID" }
            workerUid = info.uid
            lines += "Isolated JNI PASS | uid=$uid pid=$pid bind=${bindMillis}ms mainPss=${Debug.getPss()}KiB workerPss=${pss}KiB"
            return pid.toInt()
        }

        fun send(command: Int, payload: String = ""): Int {
            val id = ++nextId
            val request = Message.obtain(null, command, id, 0)
            request.replyTo = replies
            request.data = Bundle().apply { putByteArray(IsolationIpc.PAYLOAD, payload.toByteArray()) }
            Messenger(checkNotNull(remote)).send(request)
            return id
        }

        fun call(command: Int, payload: String = ""): Event {
            val id = send(command, payload)
            expect(id, IsolationIpc.STARTED)
            return expect(id, IsolationIpc.RESULT)
        }

        fun expect(id: Int, kind: Int): Event {
            val event = checkNotNull(events.poll(5, TimeUnit.SECONDS)) { "Timed out waiting for reply $id/$kind" }
            check(event.id == id && event.kind == kind && (workerUid == null || event.uid == workerUid)) {
                "Unexpected reply ${event.id}/${event.kind} while waiting for $id/$kind: ${event.text}"
            }
            return event
        }

        fun rejectOnTimeout(id: Int) {
            check(events.poll(125, TimeUnit.MILLISECONDS) == null) { "Delayed job replied before the expected timeout" }
            abandoned.set(id)
            expect(id, LATE_REPLY)
        }

        fun confirmControlStall() {
            send(IsolationIpc.ECHO, "control check")
            check(events.poll(125, TimeUnit.MILLISECONDS) == null) { "Control replied or worker exited before the stall check" }
        }

        fun unbindAndRequireDeath(): Long {
            val since = SystemClock.elapsedRealtime()
            context.unbindService(connection)
            bound = false
            val event = events.poll(2000, TimeUnit.MILLISECONDS)
            check(event?.kind == DEATH && checkNotNull(remote).isBinderAlive.not()) { "No Binder death within 2 s of unbinding" }
            return SystemClock.elapsedRealtime() - since
        }

        fun requireDeath(since: Long, budget: Long): Long {
            var disconnected = false
            while (!observedDeath || !disconnected) {
                val remaining = since + budget - SystemClock.elapsedRealtime()
                check(remaining > 0) { "Isolated termination deadline expired" }
                val event = checkNotNull(events.poll(remaining, TimeUnit.MILLISECONDS)) { "Isolated termination not observed" }
                when (event.kind) {
                    DEATH -> observedDeath = true
                    DISCONNECTED -> disconnected = true
                    else -> error("Unexpected reply instead of worker termination: ${event.text}")
                }
            }
            check(checkNotNull(remote).isBinderAlive.not()) { "Worker Binder is still alive" }
            return SystemClock.elapsedRealtime() - since
        }

        override fun close() {
            val service = remote
            if (service != null && service.isBinderAlive) {
                try { send(IsolationIpc.STOP) } catch (_: android.os.RemoteException) { }
            }
            if (linked) service?.unlinkToDeath(death, 0)
            if (bound) context.unbindService(connection)
            callbacks.quitSafely()
            callbacks.join(1000)
        }

        companion object {
            private const val DEATH = -1
            private const val DISCONNECTED = -2
            private const val LATE_REPLY = -3
            private const val BAD_REPLY = -4
        }
    }
}
