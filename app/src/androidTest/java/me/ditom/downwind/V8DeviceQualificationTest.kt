package me.ditom.downwind

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.CancellationSignal
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import me.ditom.downwind.probe.EvaluatorProtocol.Mode
import me.ditom.downwind.probe.EvaluatorProtocol.Status
import me.ditom.downwind.probe.IsolatedEvaluator
import me.ditom.downwind.probe.V8DeviceProbe
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.json.JSONObject

class V8DeviceQualificationTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun requireOptIn() = assumeTrue("Requires the opt-in debug V8 APK", V8DeviceProbe.isPackaged(context))

    private fun withEvaluator(block: (IsolatedEvaluator) -> Unit) {
        requireOptIn()
        IsolatedEvaluator(context) { Log.i("DownwindV8", it) }.use(block)
    }

    private fun expect(outcome: IsolatedEvaluator.Outcome, status: Status): IsolatedEvaluator.Outcome {
        check(outcome.status == status) { "Expected $status, got ${outcome.status}" }
        return outcome
    }

    @Test
    fun guardedStartup() {
        requireOptIn()
        val token = "evaluator-" + UUID.randomUUID().toString().replace("-", "")
        val markers = listOf(File(context.filesDir, token), File(context.cacheDir, token))
        try {
            markers.forEach { marker ->
                marker.writeText("trusted offline boundary fixture")
                check(marker.readText() == "trusted offline boundary fixture")
            }
            withEvaluator { evaluator ->
                val result = evaluator.evaluate(
                    V8DeviceProbe.STARTUP_SOURCE.encodeToByteArray(), mode = Mode.V8_STARTUP,
                    fixture = token, operationDeadline = SystemClock.elapsedRealtime() + 30_000,
                )
                check(result.status == Status.OK) { "Guarded V8 startup returned ${result.status}" }
                check(result.workerPid > 0 && !result.diedBeforeUnbind && result.boundary)
                check(result.bytes.decodeToString(throwOnInvalidSequence = true) == "{\"answer\":42}")
            }
        } finally {
            markers.forEach { marker -> check(!marker.exists() || marker.delete()) }
        }
    }

    @Test
    fun guardedControls() = withEvaluator { evaluator ->
        runGuardedControls(evaluator)
    }

    internal fun runGuardedControls(
        evaluator: IsolatedEvaluator,
        recordWallTimeout: Boolean = false,
    ): Pair<IsolatedEvaluator.Outcome, IsolatedEvaluator.Outcome> {
        val pids = mutableSetOf<Int>()
        val deadline = SystemClock.elapsedRealtime() + 30_000
        fun run(source: String, status: Status, mode: Mode = Mode.V8_FIXTURE): IsolatedEvaluator.Outcome {
            val outcome = expect(evaluator.evaluate(source.encodeToByteArray(), mode = mode,
                operationDeadline = deadline), status)
            check(outcome.workerPid > 0 && pids.add(outcome.workerPid))
            return outcome
        }

        run("40 + 2", Status.BAD_INPUT)
        expect(evaluator.evaluate(byteArrayOf(0xC3.toByte(), 0x28), mode = Mode.V8_FIXTURE,
            operationDeadline = deadline), Status.BAD_INPUT)
        val startup = V8DeviceProbe.STARTUP_SOURCE.encodeToByteArray()
        expect(evaluator.evaluate(startup, mode = Mode.V8_STARTUP, declaredLength = startup.size + 1,
            operationDeadline = deadline), Status.BAD_INPUT)
        expect(evaluator.evaluate(ByteArray(8 * 1024 * 1024 + 1), mode = Mode.V8_FIXTURE,
            operationDeadline = deadline), Status.BAD_INPUT)
        run(V8DeviceProbe.OUTPUT_LIMIT, Status.OUTPUT_LIMIT)
        run(V8DeviceProbe.BAD_JSON, Status.BAD_JSON)
        run(V8DeviceProbe.DOUBLE_RESULT, Status.EVALUATION_ERROR)
        val external = run(V8DeviceProbe.EXTERNAL_LIMIT, Status.OK)
        check(external.bytes.decodeToString() == "{\"size\":8388608,\"refused\":true}")
        val stack = run(V8DeviceProbe.STACK, Status.OK)
        check(stack.bytes.decodeToString() == "{\"limited\":true}")
        run(V8DeviceProbe.STARTUP_SOURCE, Status.OK, Mode.V8_WRONG_REPLY)

        val cancellation = CancellationSignal()
        expect(evaluator.evaluate(startup, mode = Mode.V8_DELAY, cancellation = cancellation,
            operationDeadline = deadline, armed = cancellation::cancel), Status.CANCELLED)
        expect(evaluator.evaluate(startup, mode = Mode.V8_DELAY, budget = 450,
            operationDeadline = deadline), Status.TIMEOUT)

        check(run(V8DeviceProbe.CPU, Status.WORKER_DIED).diedBeforeUnbind)
        run(V8DeviceProbe.STARTUP_SOURCE, Status.OK, Mode.V8_STARTUP)
        val wall = evaluator.evaluate(startup, mode = Mode.V8_WALL, operationDeadline = deadline)
        check(wall.workerPid > 0 && pids.add(wall.workerPid))
        if (!recordWallTimeout || wall.status != Status.TIMEOUT) {
            check(expect(wall, Status.WORKER_DIED).diedBeforeUnbind)
        }
        val recovery = if (wall.status == Status.TIMEOUT) {
            // The original sequence shares its budget. Measure recovery separately after an expired replay.
            expect(evaluator.evaluate(startup, mode = Mode.V8_STARTUP,
                operationDeadline = SystemClock.elapsedRealtime() + 30_000), Status.OK)
        } else {
            run(V8DeviceProbe.STARTUP_SOURCE, Status.OK, Mode.V8_STARTUP)
        }
        return wall to recovery
    }

    @Test
    fun compareTrustedFixtures() {
        requireOptIn()
        val cancellation = CancellationSignal()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val lifecycle = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) cancellation.cancel()
            }
            val focus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
                if (!focused) cancellation.cancel()
            }
            val screen = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = cancellation.cancel()
            }
            scenario.onActivity { it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                activity.lifecycle.addObserver(lifecycle)
                activity.window.decorView.viewTreeObserver.addOnWindowFocusChangeListener(focus)
            }
            ContextCompat.registerReceiver(context, screen, IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            cancellation.setOnCancelListener { Log.w("DownwindCompare", "Foreground lost") }
            fun checkForeground() {
                check(!cancellation.isCanceled) { "Foreground lost during the comparison" }
                check(scenario.state == Lifecycle.State.RESUMED) { "Comparison activity paused" }
                scenario.onActivity { activity ->
                    val awake = activity.getSystemService(PowerManager::class.java).isInteractive
                    val locked = activity.getSystemService(KeyguardManager::class.java).isKeyguardLocked
                    val focused = activity.hasWindowFocus()
                    Log.i("DownwindCompare", "foreground awake=$awake locked=$locked focused=$focused")
                    check(awake && !locked && focused) { "Comparison requires an awake, focused caller" }
                }
                check(!cancellation.isCanceled) { "Foreground lost during the comparison" }
            }
            try {
                compareInForeground(cancellation, ::checkForeground)
            } finally {
                context.unregisterReceiver(screen)
                scenario.onActivity { activity ->
                    activity.window.decorView.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
                    activity.lifecycle.removeObserver(lifecycle)
                }
            }
        }
    }

    private fun compareInForeground(cancellation: CancellationSignal, checkForeground: () -> Unit) {
        val fixtures = mapOf("small" to "fixture-xyz", "packed-table" to "119-clip-xyz",
            "object-records" to "g17-17-xyz", "structured" to "")
        val pids = mutableSetOf<Int>()
        var deadline = 0L
        IsolatedEvaluator(context, traceLifecycle = true) { message ->
            if (message.contains(" job_deadline deadline=")) {
                deadline = message.substringAfter(" job_deadline deadline=").substringBefore(' ').toLong()
            }
            Log.i("DownwindCompare", message)
        }.use { evaluator ->
            for ((name, nAnswer) in fixtures) {
                val source = context.assets.open("v8-device-fixtures/$name.js").use { it.readBytes() }
                var firstResult: ByteArray? = null
                repeat(3) { iteration ->
                    val modes = if (iteration % 2 == 0) listOf(Mode.NORMAL, Mode.V8_FIXTURE)
                        else listOf(Mode.V8_FIXTURE, Mode.NORMAL)
                    for (mode in modes) {
                        checkForeground()
                        deadline = 0
                        Log.i("DownwindCompare", "compare fixture=$name sample=${iteration + 1} mode=$mode")
                        val output = evaluator.evaluate(source, mode = mode, cancellation = cancellation,
                            operationDeadline = SystemClock.elapsedRealtime() + 30_000)
                        val returned = SystemClock.elapsedRealtime()
                        checkForeground()
                        expect(output, Status.OK)
                        check(returned < deadline) { "$name $mode retired after the job deadline" }
                        check(output.workerPid > 0 && pids.add(output.workerPid) && !output.diedBeforeUnbind)
                        if (firstResult == null) firstResult = output.bytes
                        check(output.bytes.contentEquals(firstResult)) { "$name result bytes differed" }
                        val json = JSONObject(output.bytes.decodeToString(throwOnInvalidSequence = true))
                        if (name == "structured") {
                            check(json.length() == 1 && json.getInt("answer") == 225791)
                        } else {
                            val responses = json.getJSONArray("responses")
                            check(json.getString("type") == "result" && responses.length() == 2)
                            check(responses.getJSONObject(0).getJSONObject("data").getString("xyz") == nAnswer)
                            check(responses.getJSONObject(1).getJSONObject("data").getString("abcd") == "dcba")
                        }
                        val digest = MessageDigest.getInstance("SHA-256").digest(output.bytes).toHexString()
                        Log.i("DownwindCompare", "verified fixture=$name mode=$mode sha256=$digest " +
                            "deadlineMarginMs=${deadline - returned}")
                    }
                }
            }
        }
    }
}
