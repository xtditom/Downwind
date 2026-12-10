package me.ditom.downwind

import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.webkit.WebView
import androidx.javascriptengine.JavaScriptSandbox
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import me.ditom.downwind.engine.ChallengeRuntime
import me.ditom.downwind.engine.SandboxRuntime
import me.ditom.downwind.engine.UnsupportedRuntimeException
import me.ditom.downwind.probe.EvaluatorProtocol
import me.ditom.downwind.probe.EvaluatorProtocol.Mode
import me.ditom.downwind.probe.EvaluatorProtocol.Status
import me.ditom.downwind.probe.IsolatedEvaluator
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.probe.SolverProgram
import me.ditom.downwind.probe.V8DeviceProbe
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Offline qualification of the WebView JavaScript sandbox against the former isolated V8 worker. */
@RunWith(AndroidJUnit4::class)
class SandboxQualificationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    // A visible activity keeps vendor battery managers from freezing the test process.
    @get:Rule
    val visible = ActivityScenarioRule(MainActivity::class.java)

    private class Answer(val status: Status, val text: String)

    private fun note(message: String) {
        Log.i(TAG, message)
    }

    private fun SandboxRuntime.run(
        source: ByteArray, cancellation: CancellationSignal = CancellationSignal(),
        deadline: Long = SystemClock.elapsedRealtime() + 30_000,
    ): Answer {
        val frame = evaluate(source, null, cancellation, deadline)
        return Answer(Status.entries[frame[0].toInt()], frame.decodeToString(1, frame.size))
    }

    private fun SandboxRuntime.run(source: String) = run(source.encodeToByteArray())

    private fun sandbox(heapBytes: Long = SandboxRuntime.HEAP_BYTES, evaluationMillis: Long = 14_000) =
        SandboxRuntime(context, ::note, heapBytes, evaluationMillis)

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    /** The sandbox service's processes, as (pid, name). */
    private fun sandboxProcesses(): List<Pair<Int, String>> = shell("ps -A -o PID,NAME").lines()
        .map { it.trim().split(Regex("\\s+"), 2) }
        .filter { it.size == 2 && it[1].contains("js_sandbox", ignoreCase = true) }
        .map { it[0].toInt() to it[1] }

    private fun awaitNoProcess(pid: Int): Long {
        val started = SystemClock.elapsedRealtime()
        while (sandboxProcesses().any { it.first == pid }) {
            check(SystemClock.elapsedRealtime() - started < 5_000) { "Sandbox process $pid survived" }
            SystemClock.sleep(50)
        }
        return SystemClock.elapsedRealtime() - started
    }

    private fun memory(pid: Int): String {
        val status = shell("cat /proc/$pid/status")
        fun field(name: String) = Regex("$name:\\s+(\\d+)").find(status)?.groupValues?.get(1) ?: "?"
        val pss = Regex("TOTAL PSS:\\s+(\\d+)").find(shell("dumpsys meminfo $pid"))?.groupValues?.get(1) ?: "?"
        return "peak_rss_kib=${field("VmHWM")} rss_kib=${field("VmRSS")} pss_kib=$pss"
    }

    @Test
    fun providerSupportsRequiredFeatures() {
        val provider = checkNotNull(WebView.getCurrentWebViewPackage())
        note("webview package=${provider.packageName} version=${provider.versionName}")
        assertTrue(JavaScriptSandbox.isSupported())
        val sandbox = JavaScriptSandbox.createConnectedInstanceAsync(context).get()
        try {
            val features = JavaScriptSandbox::class.java.fields
                .filter { it.name.startsWith("JS_FEATURE_") }
                .associate { it.name to sandbox.isFeatureSupported(it.get(null) as String) }
            features.forEach { (name, supported) -> note("feature $name=$supported") }
            SandboxRuntime.REQUIRED_FEATURES.forEach { assertTrue(it, sandbox.isFeatureSupported(it)) }
        } finally {
            sandbox.close()
        }
    }

    /** A device without a capable WebView is refused before the job does anything. */
    @Test
    fun unsupportedProviderIsRefused() {
        // The reviewed catalog is packaged only in the V8 build, and a missing catalog is refused first.
        assumeTrue(V8DeviceProbe.isPackaged(context))
        var evaluated = false
        val unsupported = object : ChallengeRuntime {
            override fun prepare(cancellation: CancellationSignal, deadline: Long) {
                throw UnsupportedRuntimeException("no_sandbox")
            }
            override fun evaluate(
                source: ByteArray, program: SolverProgram?, cancellation: CancellationSignal, deadline: Long,
            ): ByteArray {
                evaluated = true
                return byteArrayOf(0)
            }
            override fun close() = Unit
        }
        val report = PythonProbe.engine.worker.submit(Callable {
            PythonProbe.engine.readMetadata(context, "internal_youtube.py", "invalid", CancellationSignal(),
                admitPlayers = true, runtime = { unsupported })
        }).get(30, TimeUnit.SECONDS)
        assertEquals("Metadata preflight FAIL | webview_unsupported", report)
        assertTrue(!evaluated)
    }

    @Test
    fun resultContractAndSurface() = sandbox().use { runtime ->
        fun expect(source: String, status: Status, text: String = "") {
            val answer = runtime.run(source)
            assertEquals(source.take(60), status, answer.status)
            assertEquals(source.take(60), text, answer.text)
        }
        runtime.prepare(CancellationSignal(), SystemClock.elapsedRealtime() + 15_000)
        expect("console.log(JSON.stringify({ready:true}));", Status.OK, "{\"ready\":true}")
        val surface = runtime.run(
            "console.log(JSON.stringify({fetch:typeof fetch, xhr:typeof XMLHttpRequest, socket:typeof WebSocket," +
                "require:typeof require, process:typeof process, android:typeof android," +
                "wasm:typeof WebAssembly, document:typeof document," +
                "intl:new Intl.NumberFormat('de-DE').format(1234.5)}));",
        )
        note("surface ${surface.status} ${surface.text}")
        val globals = JSONObject(surface.text)
        for (name in listOf("fetch", "xhr", "socket", "require", "process", "document", "wasm")) {
            assertEquals(name, "undefined", globals.getString(name))
        }
        // One isolate per evaluation: nothing survives from one job into the next.
        expect("globalThis.kept = 1; console.log('{}');", Status.OK, "{}")
        expect("console.log(JSON.stringify({kept:typeof kept}));", Status.OK, "{\"kept\":\"undefined\"}")
        expect("console.log('{}'); console.log('{}');", Status.EVALUATION_ERROR)
        // The upstream solver relies on ordinary script semantics, which the sandbox does not default to.
        expect(
            "if(1){function polyfill(){}} console.log(JSON.stringify({block:typeof polyfill}));",
            Status.OK, "{\"block\":\"function\"}",
        )
        expect("40 + 2", Status.NO_OUTPUT)
        expect("console.log(42);", Status.EVALUATION_ERROR)
        expect("throw new Error('x');", Status.EVALUATION_ERROR)
        expect("console.log('{}'); throw 1;", Status.EVALUATION_ERROR)
        expect("(", Status.EVALUATION_ERROR)
        expect("console.log('x'.repeat(262145));", Status.OUTPUT_LIMIT)
        expect("console.log('\\u20ac'.repeat(100000));", Status.OUTPUT_LIMIT)
        expect("console.log('{\"x\":1,\"x\":2}');", Status.BAD_JSON)
        expect(
            "var l=false; try{(function d(n){return n+d(n+1)})(1)}catch(e){l=e instanceof RangeError}" +
                "console.log(JSON.stringify({limited:l}));",
            Status.OK, "{\"limited\":true}",
        )
        assertEquals(Status.BAD_INPUT, runtime.run(byteArrayOf()).status)
        assertEquals(Status.BAD_INPUT, runtime.run(byteArrayOf(0xC3.toByte(), 0x28)).status)
        assertEquals(Status.BAD_INPUT, runtime.run(ByteArray(EvaluatorProtocol.SOURCE_LIMIT + 1) { 32 }).status)
        // The largest admitted source crosses the process boundary whole.
        val head = "console.log('{}');//".encodeToByteArray()
        val large = ByteArray(EvaluatorProtocol.SOURCE_LIMIT) { if (it < head.size) head[it] else 'x'.code.toByte() }
        assertEquals(Status.OK, runtime.run(large).status)
        // Only one sandbox may be connected in a process. A second runtime fails closed.
        assertEquals(Status.LOAD_ERROR, sandbox().use { it.run("console.log('{}');").status })
        expect("console.log('{}');", Status.OK, "{}")
    }

    @Test
    fun deadlineAndCancellationEndTheSandboxProcess() {
        val loop = "for (;;) {}".encodeToByteArray()
        val ok = "console.log('{}');"
        sandbox(evaluationMillis = 2_000).use { runtime ->
            assertEquals(Status.OK, runtime.run(ok).status)
            val timedOut = sandboxProcesses().single()
            note("sandbox process name=${timedOut.second}")
            // The isolated process has a UID of its own, not the app's.
            val uid = Regex("Uid:\\s+(\\d+)").find(shell("cat /proc/${timedOut.first}/status"))?.groupValues?.get(1)
            note("sandbox uid=$uid app uid=${context.applicationInfo.uid}")
            assertTrue(uid != null && uid.toInt() != context.applicationInfo.uid)
            var started = SystemClock.elapsedRealtime()
            assertEquals(Status.TIMEOUT, runtime.run(loop).status)
            val expired = SystemClock.elapsedRealtime() - started
            assertTrue("expired after $expired", expired in 1_900..3_000)
            note("timeout returned_ms=$expired exit_ms=${awaitNoProcess(timedOut.first)}")

            // The same runtime reconnects for the next evaluation.
            assertEquals(Status.OK, runtime.run(ok).status)
            val cancelled = sandboxProcesses().single()
            val cancellation = CancellationSignal()
            val handler = Handler(Looper.getMainLooper())
            handler.postDelayed({ cancellation.cancel() }, 500)
            started = SystemClock.elapsedRealtime()
            assertEquals(Status.CANCELLED, runtime.run(loop, cancellation).status)
            val stopped = SystemClock.elapsedRealtime() - started
            assertTrue("cancelled after $stopped", stopped in 400..1_500)
            note("cancel returned_ms=$stopped exit_ms=${awaitNoProcess(cancelled.first)}")

            // A job that stops before the sandbox connects must not leave a connection that blocks the next.
            assertEquals(Status.TIMEOUT, runtime.run(loop).status)
            val already = CancellationSignal().apply { cancel() }
            assertEquals(Status.CANCELLED, runtime.run(ok.encodeToByteArray(), already).status)
            assertEquals(Status.TIMEOUT, runtime.run(ok.encodeToByteArray(), deadline = 0).status)
            assertEquals(Status.OK, runtime.run(ok).status)
        }
        // Closing the runtime leaves no sandbox process behind.
        sandboxProcesses().forEach { awaitNoProcess(it.first) }
    }

    @Test
    fun heapLimitContainsAllocationAndRecovers() {
        val ok = "console.log('{}');"
        sandbox().use { runtime ->
            assertEquals(Status.OK, runtime.run(ok).status)
            val pid = sandboxProcesses().single().first
            var started = SystemClock.elapsedRealtime()
            val bomb = runtime.run("var a=[]; for(;;) a.push(new Array(100000).fill({}));")
            note("heap bomb status=${bomb.status} ms=${SystemClock.elapsedRealtime() - started}")
            assertEquals(Status.WORKER_DIED, bomb.status)
            awaitNoProcess(pid)
            assertEquals(Status.OK, runtime.run(ok).status)
            // ArrayBuffer storage is outside the V8 heap. This stops at 512 MiB, to record the behavior.
            val external = sandboxProcesses().single().first
            started = SystemClock.elapsedRealtime()
            val buffers = runtime.run(
                "var a=[], n=0; try { for(;n<32;n++){var b=new Uint8Array(16777216); b.fill(1); a.push(b)} } " +
                    "catch(e) {} console.log(JSON.stringify({buffers:n}));",
            )
            note("external bomb status=${buffers.status} text=${buffers.text} " +
                "ms=${SystemClock.elapsedRealtime() - started} " +
                if (sandboxProcesses().any { it.first == external }) memory(external) else "process_gone")
        }
        sandbox().use { assertEquals(Status.OK, it.run(ok).status) }
    }

    private class Fixture(
        val name: String, val source: ByteArray, val mode: Mode, val answers: JSONObject? = null,
        val program: SolverProgram? = null,
    )

    private fun fixtures(): List<Fixture> {
        val test = instrumentation.context.assets
        val list = listOf("small", "packed-table", "object-records", "structured").map { name ->
            Fixture(name, context.assets.open("v8-device-fixtures/$name.js").use { it.readBytes() }, Mode.V8_FIXTURE)
        }.toMutableList()
        val available = test.list("").orEmpty()
        fun read(name: String) = test.open(name).use { it.readBytes() }
        if ("listing-mixed.js" in available) {
            list += Fixture("listing-mixed", read("listing-mixed.js"), Mode.V8_BOUNDED_FIXTURE)
        }
        if ("e16-player-input.js" in available) {
            list += Fixture("player-98ec7f09", read("e16-player-input.js"), Mode.V8_BOUNDED_FIXTURE,
                JSONObject(read("expected-n.json").decodeToString()).getJSONObject("answers"))
        }
        if ("reviewed-player-input.js" in available) {
            list += Fixture("player-b6fad11a", read("reviewed-player-input.js"), Mode.V8_LIVE_REFERENCE,
                JSONObject(read("reviewed-player-answers.json").decodeToString()).getJSONObject("answers"))
        }
        // The same player assembled by the downloaded engine (yt-dlp 2026.12.06, EJS 0.9.0). It has
        // no reviewed record, so the V8 worker admits it through the registered program.
        if ("updated-engine-input.js" in available) {
            val source = read("updated-engine-input.js")
            val text = source.decodeToString()
            val prefix = text.substring(0, text.lastIndexOf("{\"type\": \"player\""))
            list += Fixture("player-b6fad11a-ejs090", source, Mode.V8_LIVE_REFERENCE,
                JSONObject(read("reviewed-player-answers.json").decodeToString()).getJSONObject("answers"),
                checkNotNull(SolverProgram.of(prefix.encodeToByteArray())))
        }
        return list
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()

    /** Fixtures that time their own phases carry the answer under `result`. */
    private fun answerOf(text: String): String {
        val root = JSONObject(text)
        return root.optJSONObject("result")?.toString() ?: text
    }

    private fun verifyAnswers(text: String, answers: JSONObject) {
        val data = JSONObject(text).getJSONArray("responses").getJSONObject(0).getJSONObject("data")
        assertEquals(answers.length(), data.length())
        for (input in data.keys()) {
            assertEquals(
                answers.getString(digest(input.encodeToByteArray())),
                digest(data.getString(input).encodeToByteArray()),
            )
        }
    }

    /** Needs the opt-in V8 build. Both runtimes must return the same answer for every fixture. */
    @Test
    fun fixtureAnswersMatchTheFormerV8Backend() {
        assumeTrue(V8DeviceProbe.isPackaged(context))
        val fixtures = fixtures()
        assumeTrue("Requires the private replay fixtures", fixtures.size == 8)
        for (fixture in fixtures) {
            var reference: String? = null
            IsolatedEvaluator(context) { line -> if (line.startsWith("Evaluator job ")) note("v8 ${fixture.name} $line") }
                .use { evaluator ->
                    repeat(SAMPLES) { sample ->
                        val started = SystemClock.elapsedRealtime()
                        val outcome = evaluator.evaluate(fixture.source, mode = fixture.mode,
                            operationDeadline = started + 30_000, program = fixture.program)
                        assertEquals(fixture.name, Status.OK, outcome.status)
                        note("v8 fixture=${fixture.name} sample=$sample total_ms=${SystemClock.elapsedRealtime() - started}")
                        reference = answerOf(outcome.bytes.decodeToString())
                        fixture.answers?.let { verifyAnswers(outcome.bytes.decodeToString(), it) }
                    }
                }
            sandbox().use { runtime ->
                repeat(SAMPLES) { sample ->
                    val started = SystemClock.elapsedRealtime()
                    val answer = runtime.run(fixture.source)
                    assertEquals(fixture.name, Status.OK, answer.status)
                    note("sandbox fixture=${fixture.name} sample=$sample total_ms=${SystemClock.elapsedRealtime() - started}")
                    assertEquals(fixture.name, reference, answerOf(answer.text))
                    fixture.answers?.let { verifyAnswers(answer.text, it) }
                }
                note("sandbox fixture=${fixture.name} bytes=${fixture.source.size} ${memory(sandboxProcesses().single().first)}")
            }
            note("parity fixture=${fixture.name} answer_sha256=${digest(checkNotNull(reference).encodeToByteArray())}")
        }
    }

    /** Records how much heap headroom the largest real player has below the configured limit. */
    @Test
    fun playerHeapFloor() {
        val players = fixtures().filter { it.answers != null }
        assumeTrue(players.isNotEmpty())
        for (mib in listOf(256, 128, 96, 64, 48, 32)) {
            val statuses = players.map { fixture -> sandbox(mib * 1024L * 1024).use { it.run(fixture.source).status } }
            note("heap_floor limit_mib=$mib statuses=$statuses")
            if (mib >= 128) assertTrue(statuses.all { it == Status.OK })
        }
    }

    private companion object {
        const val TAG = "DownwindSandbox"
        const val SAMPLES = 3
    }
}
