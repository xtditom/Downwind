package me.ditom.downwind.probe

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.system.ErrnoException
import android.system.Os
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

internal object IsolationIpc {
    const val LIMIT = 1024
    const val PAYLOAD = "payload"
    const val INFO = 1
    const val CHECK = 2
    const val ECHO = 3
    const val DELAY = 4
    const val STALL = 5
    const val CPU = 6
    const val FAIL = 7
    const val OVERFLOW = 8
    const val STOP = 9
    const val STARTED = 10
    const val RESULT = 11
    const val REJECT = 12
    const val ARMED = 13
    const val ERROR = 14
    const val BLOCK_CONTROL = 15
    const val WALL_TIMER = 16

    fun pathProof(first: File, second: File): String = MessageDigest.getInstance("SHA-256")
        .digest("${first.path}\n${second.path}".toByteArray())
        .joinToString("") { "%02x".format(it) }

    fun mountNamespace(): String = try {
        Os.readlink("/proc/self/ns/mnt")
    } catch (_: ErrnoException) {
        "unavailable"
    }
}

class IsolationProbeService : Service() {
    private val jobs = Executors.newSingleThreadExecutor()
    private val control = Handler(Looper.getMainLooper(), ::receive)
    private val messenger = Messenger(control)
    private var busy = false
    private val fixtureName = Regex("isolation-[a-f0-9]{32}")

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        jobs.shutdownNow()
        super.onDestroy()
    }

    private external fun inspectBoundary(root: String, privatePath: String, cachePath: String, port: Int): String
    private external fun armCpuLimit(): Int
    private external fun armWallLimit(): Int
    private external fun runNativeWork(burnCpu: Boolean)

    private fun receive(message: Message): Boolean {
        val reply = message.replyTo ?: return true
        if (message.sendingUid != applicationInfo.uid) return true
        val id = message.arg1
        val command = message.what
        val bytes = message.data.getByteArray(IsolationIpc.PAYLOAD)
        if (id <= 0 || bytes == null || bytes.size > IsolationIpc.LIMIT) {
            send(reply, IsolationIpc.REJECT, id, "invalid envelope or input limit")
            return true
        }
        val payload = bytes.toString(Charsets.UTF_8)
        val fields = payload.split(' ')
        val port = fields.getOrNull(1)?.toIntOrNull()
        val valid = when (command) {
            IsolationIpc.CHECK -> fields.size == 2 && fixtureName.matches(fields[0]) && port != null && port in 1024..65535
            IsolationIpc.ECHO -> bytes.isNotEmpty() && bytes.all { it in 32..126 }
            IsolationIpc.INFO, IsolationIpc.DELAY, IsolationIpc.STALL, IsolationIpc.CPU,
            IsolationIpc.FAIL, IsolationIpc.OVERFLOW, IsolationIpc.STOP, IsolationIpc.BLOCK_CONTROL,
            IsolationIpc.WALL_TIMER -> bytes.isEmpty()
            else -> false
        }
        if (!valid) {
            send(reply, IsolationIpc.REJECT, id, "invalid request")
            return true
        }
        if (command == IsolationIpc.STOP) {
            // The control looper can terminate this UID even while its worker is inside JNI.
            Process.killProcess(Process.myPid())
            return true
        }
        if (busy) {
            send(reply, IsolationIpc.REJECT, id, "worker busy")
            return true
        }
        if (command == IsolationIpc.BLOCK_CONTROL || command == IsolationIpc.WALL_TIMER) {
            // Exercise a control-path stall, distinct from the worker-thread cancellation test.
            try {
                System.loadLibrary("downwind_isolation_probe")
                if (command == IsolationIpc.WALL_TIMER) {
                    val errno = armWallLimit()
                    check(errno == 0) { "POSIX wall timer failed, errno=$errno" }
                }
                send(reply, IsolationIpc.ARMED, id, "entering fixed 4 s native sleep on control looper")
                runNativeWork(false)
                send(reply, IsolationIpc.RESULT, id, "native wall guard returned")
            } catch (error: Exception) {
                send(reply, IsolationIpc.ERROR, id, error.message.orEmpty())
            } catch (error: LinkageError) {
                send(reply, IsolationIpc.ERROR, id, error.message.orEmpty())
            }
            return true
        }
        busy = true
        jobs.execute {
            try {
                System.loadLibrary("downwind_isolation_probe")
                send(reply, IsolationIpc.STARTED, id, "")
                val result = when (command) {
                    IsolationIpc.INFO -> "uid=${Process.myUid()} pid=${Process.myPid()} pssKiB=${Debug.getPss()} jni=loaded"
                    IsolationIpc.CHECK -> {
                        val base = File(applicationInfo.dataDir)
                        val privateFile = File(base, "files/${fields[0]}")
                        val cacheFile = File(base, "cache/${fields[0]}")
                        val internet = checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED
                        val detail = inspectBoundary(base.path, privateFile.path, cacheFile.path, checkNotNull(port))
                        "$detail internet=$internet paths=${IsolationIpc.pathProof(privateFile, cacheFile)} mnt=${IsolationIpc.mountNamespace()}"
                    }
                    IsolationIpc.ECHO -> payload
                    IsolationIpc.DELAY -> {
                        Thread.sleep(1200)
                        "late synthetic result"
                    }
                    IsolationIpc.STALL -> {
                        runNativeWork(false)
                        "native sleep returned"
                    }
                    IsolationIpc.CPU -> {
                        val errno = armCpuLimit()
                        check(errno == 0) { "RLIMIT_CPU failed, errno=$errno" }
                        send(reply, IsolationIpc.ARMED, id, "soft=1 hard=1 CPU seconds")
                        runNativeWork(true)
                        error("native loop reached its wall guard without kernel termination")
                    }
                    IsolationIpc.FAIL -> error("controlled failure")
                    IsolationIpc.OVERFLOW -> "x".repeat(IsolationIpc.LIMIT + 1)
                    else -> error("unrecognized operation")
                }
                control.post {
                    busy = false
                    send(reply, IsolationIpc.RESULT, id, result)
                }
            } catch (error: Exception) {
                reportFailure(reply, id, error.message)
            } catch (error: LinkageError) {
                reportFailure(reply, id, error.message)
            }
        }
        return true
    }

    private fun reportFailure(reply: Messenger, id: Int, detail: String?) {
        control.post {
            busy = false
            send(reply, IsolationIpc.ERROR, id, detail.orEmpty())
        }
    }

    private fun send(reply: Messenger, kind: Int, id: Int, text: String) {
        val bytes = text.toByteArray()
        val allowed = bytes.size <= IsolationIpc.LIMIT
        val response = Message.obtain(null, if (allowed) kind else IsolationIpc.REJECT, id, 0)
        response.data = Bundle().apply {
            putByteArray(IsolationIpc.PAYLOAD, if (allowed) bytes else "output limit".toByteArray())
        }
        try {
            reply.send(response)
        } catch (_: RemoteException) {
            Process.killProcess(Process.myPid())
        }
    }
}
