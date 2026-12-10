package me.ditom.downwind

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.ditom.downwind.probe.EvaluatorProtocol.Mode
import me.ditom.downwind.probe.EvaluatorProtocol.Status
import me.ditom.downwind.probe.IsolatedEvaluator
import me.ditom.downwind.probe.SolverProgram
import me.ditom.downwind.probe.V8DeviceProbe
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The isolated worker applies the admission rule itself, without relying on its caller. */
@RunWith(AndroidJUnit4::class)
class SolverProgramDeviceTest {
    @Test
    fun workerRunsOnlyTheRegisteredProgram() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(V8DeviceProbe.isPackaged(context))
        val prefix = "var jsc = d => ({count: d.requests.length, network: typeof fetch});\n" +
            "console.log(JSON.stringify(jsc("
        val program = checkNotNull(SolverProgram.of(prefix.encodeToByteArray()))
        val data = """{"type": "player", "player": "while (true) {}", """ +
            """"requests": [{"type": "n", "challenges": ["a"]}], "output_preprocessed": false}"""

        IsolatedEvaluator(context) {}.use { evaluator ->
            fun run(source: String, registered: SolverProgram?) = evaluator.evaluate(
                source.encodeToByteArray(), mode = Mode.V8_LIVE_REFERENCE, program = registered,
            )

            val admitted = run("$prefix$data)));\n", program)
            assertEquals(Status.OK, admitted.status)
            assertEquals("""{"count":1,"network":"undefined"}""", admitted.bytes.decodeToString())
            assertEquals(Status.BAD_INPUT, run("$prefix$data))); for (;;) {}", program).status)
            assertEquals(Status.BAD_INPUT, run("for (;;) {}\n$prefix$data)));", program).status)
            assertEquals(Status.BAD_INPUT, run("$prefix$data)));", null).status)
        }
    }
}
