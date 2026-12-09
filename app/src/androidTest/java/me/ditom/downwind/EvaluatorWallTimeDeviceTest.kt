package me.ditom.downwind

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import me.ditom.downwind.probe.EvaluatorProtocol
import me.ditom.downwind.probe.EvaluatorProtocol.Mode
import me.ditom.downwind.probe.EvaluatorProtocol.Status
import me.ditom.downwind.probe.IsolatedEvaluator
import me.ditom.downwind.probe.V8DeviceProbe
import me.ditom.downwind.probe.lifecycleEvent
import org.junit.Assume.assumeTrue
import org.junit.Test

class EvaluatorWallTimeDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val qjs = EvaluatorProtocol.QUICKJS_WALL_SOURCE.encodeToByteArray()
    private val v8 = V8DeviceProbe.STARTUP_SOURCE.encodeToByteArray()

    private fun foreground(scenario: ActivityScenario<MainActivity>) {
        check(scenario.state == Lifecycle.State.RESUMED)
        scenario.onActivity { activity ->
            val screen = activity.getSystemService(PowerManager::class.java).isInteractive
            val locked = activity.getSystemService(KeyguardManager::class.java).isKeyguardLocked
            val focused = activity.hasWindowFocus()
            val process = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
            mark("foreground screen=$screen locked=$locked focused=$focused importance=${process.importance}")
            check(screen && !locked && focused)
        }
    }

    private fun inForeground(block: (ActivityScenario<MainActivity>) -> Unit) {
        assumeTrue("Requires the opt-in debug V8 APK", V8DeviceProbe.isPackaged(context))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            instrumentation.waitForIdleSync()
            foreground(scenario)
            val handler = Handler(Looper.getMainLooper())
            val tick = object : Runnable {
                override fun run() {
                    mark("main_heartbeat")
                    handler.postDelayed(this, 500)
                }
            }
            handler.post(tick)
            try {
                block(scenario)
            } finally {
                instrumentation.runOnMainSync { handler.removeCallbacks(tick) }
            }
        }
    }

    @Test
    fun foregroundWall() = inForeground { scenario ->
        val errors = mutableListOf<String>()
        val pids = mutableSetOf<Int>()
        lateinit var evaluator: IsolatedEvaluator
        evaluator = IsolatedEvaluator(context, traceLifecycle = true) { message ->
            markTrace(message)
            if (message.contains(" retire_start ")) {
                val overlap = evaluator.evaluate(qjs)
                mark("retirement_overlap status=${overlap.status}")
                check(overlap.status == Status.BUSY)
            }
        }
        evaluator.use {
            repeat(3) { index ->
                for ((wall, startup) in listOf(Mode.V8_WALL to Mode.V8_STARTUP, Mode.QUICKJS_WALL to Mode.NORMAL)) {
                    foreground(scenario)
                    val input = if (wall.v8) v8 else qjs
                    mark("attempt number=${index + 1} mode=$wall")
                    val terminal = it.evaluate(input, mode = wall, operationDeadline = SystemClock.elapsedRealtime() + 30_000)
                    mark("delivered mode=$wall status=${terminal.status} pid=${terminal.workerPid} beforeUnbind=${terminal.diedBeforeUnbind}")
                    check(terminal.workerPid > 0 && pids.add(terminal.workerPid) && terminal.bytes.isEmpty())
                    check(terminal.status != Status.TEARDOWN_ERROR) { "Worker retirement unconfirmed" }
                    if (terminal.status != Status.WORKER_DIED || !terminal.diedBeforeUnbind) {
                        errors += "$wall attempt ${index + 1} returned ${terminal.status}"
                    }
                    val recovery = it.evaluate(input, mode = startup, operationDeadline = SystemClock.elapsedRealtime() + 30_000)
                    mark("recovery mode=$startup status=${recovery.status} pid=${recovery.workerPid}")
                    check(recovery.workerPid > 0 && pids.add(recovery.workerPid))
                    check(recovery.status == Status.OK && recovery.bytes.decodeToString() == "{\"answer\":42}")
                }
            }
        }
        check(errors.isEmpty()) { errors.joinToString() }
    }

    @Test
    fun foregroundTimeoutAndCancellation() = inForeground { scenario ->
        IsolatedEvaluator(context, traceLifecycle = true, report = ::markTrace).use { evaluator ->
            for ((delayed, input) in listOf(Mode.V8_DELAY to v8, Mode.DELAY to qjs)) {
                foreground(scenario)
                val timed = evaluator.evaluate(input, mode = delayed, budget = 450)
                mark("delivered mode=$delayed case=expiry status=${timed.status}")
                check(timed.status == Status.TIMEOUT && timed.bytes.isEmpty() && timed.workerPid > 0)
                val cancellation = CancellationSignal()
                val cancelled = evaluator.evaluate(input, mode = delayed, cancellation = cancellation,
                    armed = cancellation::cancel)
                mark("delivered mode=$delayed case=cancellation status=${cancelled.status}")
                check(cancelled.status == Status.CANCELLED && cancelled.bytes.isEmpty() && cancelled.workerPid > 0)
            }
            val wrongReply = evaluator.evaluate(v8, mode = Mode.V8_WRONG_REPLY)
            check(wrongReply.status == Status.OK && wrongReply.bytes.decodeToString() == "{\"answer\":42}")
            for ((mode, source) in listOf(Mode.V8_FIXTURE to V8DeviceProbe.CPU, Mode.HARD_CPU to "for (;;) {}")) {
                val cpu = evaluator.evaluate(source.encodeToByteArray(), mode = mode)
                mark("delivered mode=$mode case=cpu status=${cpu.status} beforeUnbind=${cpu.diedBeforeUnbind}")
                check(cpu.status == Status.WORKER_DIED && cpu.diedBeforeUnbind && cpu.bytes.isEmpty())
            }
            val ordinaryWall = evaluator.evaluate(qjs, mode = Mode.HARD_WALL)
            check(ordinaryWall.status == Status.WORKER_DIED && ordinaryWall.diedBeforeUnbind)
            check(evaluator.evaluate(v8, mode = Mode.V8_STARTUP).status == Status.OK)
            check(evaluator.evaluate(qjs).status == Status.OK)
        }
    }

    private fun mark(stage: String) = markTrace(lifecycleEvent("test", 0, stage))

    private fun markTrace(message: String) {
        Log.i("DownwindWall", message)
    }
}
