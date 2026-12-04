package me.ditom.downwind.probe

import android.content.Context
import android.os.CancellationSignal
import java.io.File
import java.util.UUID
import org.json.JSONObject
import me.ditom.downwind.probe.EvaluatorProtocol.Mode
import me.ditom.downwind.probe.EvaluatorProtocol.Status

internal object IsolatedEvaluatorProbe {
    private const val SIMPLE = """if (globalThis.probeMarker) throw Error("runtime reused");
        globalThis.probeMarker = true; console.log(JSON.stringify({answer:6*7, text:"é雪😀"}))"""
    private const val LOOP = "let total=0; for(let i=0;i<2000000000;i++) total+=i; console.log(JSON.stringify({total}));"

    fun verify(context: Context, evaluator: IsolatedEvaluator, report: MutableList<String>) {
        val pids = mutableSetOf<Int>()
        fun expect(outcome: IsolatedEvaluator.Outcome, status: Status): IsolatedEvaluator.Outcome {
            check(outcome.status == status) { "Expected $status, received ${outcome.status}" }
            if (outcome.workerPid > 0) check(pids.add(outcome.workerPid)) { "Reused isolated worker PID" }
            return outcome
        }
        fun evaluate(source: String, status: Status = Status.OK): JSONObject? {
            val output = expect(evaluator.evaluate(source.toByteArray()), status)
            return if (status == Status.OK) JSONObject(EvaluatorProtocol.utf8(output.bytes)) else null
        }

        val token = "evaluator-" + UUID.randomUUID().toString().replace("-", "")
        val fixtures = listOf(File(context.filesDir, token), File(context.cacheDir, token))
        try {
            fixtures.forEach { it.writeText("debug isolation fixture") }
            val output = expect(evaluator.evaluate(SIMPLE.toByteArray(), fixture = token), Status.OK)
            check(output.boundary) { "Private files, cache, or network socket boundary failed" }
            val json = JSONObject(EvaluatorProtocol.utf8(output.bytes))
            check(json.getInt("answer") == 42 && json.getString("text") == "é雪😀")
        } finally {
            fixtures.forEach { check(!it.exists() || it.delete()) { "Fixture cleanup failed" } }
        }
        report += "Classic JavaScript, UTF-8 and boundary PASS | distinct UID/PID, private files/cache and AF_INET denied"

        val absent = evaluate("""console.log(JSON.stringify({ok:[typeof std,typeof os,typeof bjson,
            typeof require,typeof loadScript,typeof fetch,typeof Worker,typeof process].every(x=>x==="undefined")}))""")
        check(absent?.getBoolean("ok") == true)
        evaluate("import 'qjs:std';", Status.EVALUATION_ERROR)
        expect(evaluator.evaluate(byteArrayOf(0xC3.toByte(), 0x28)), Status.BAD_INPUT)
        expect(evaluator.evaluate(byteArrayOf(5, 0, 1, 2)), Status.BAD_INPUT)
        val longComment = "/*" + "a".repeat(8189)
        check(evaluate(longComment + "😀雪*/" + SIMPLE)?.getInt("answer") == 42)
        expect(evaluator.evaluate(longComment.toByteArray() + byteArrayOf(0xF0.toByte(), 0x9F.toByte())), Status.BAD_INPUT)
        expect(evaluator.evaluate(SIMPLE.toByteArray(), declaredLength = SIMPLE.toByteArray().size + 1), Status.BAD_INPUT)
        expect(evaluator.evaluate(SIMPLE.toByteArray(), declaredLength = SIMPLE.toByteArray().size - 1), Status.BAD_INPUT)
        expect(evaluator.evaluate(ByteArray(EvaluatorProtocol.SOURCE_LIMIT + 1)), Status.BAD_INPUT)
        expect(evaluator.evaluate(SIMPLE.toByteArray(), declaredLength = EvaluatorProtocol.SOURCE_LIMIT + 1), Status.BAD_INPUT)
        evaluate("""console.log(JSON.stringify({text:"a".repeat(262144)}));""", Status.OUTPUT_LIMIT)
        evaluate("""console.log("[]");""", Status.BAD_JSON)
        evaluate("""console.log('{"x":1,"x":2}');""", Status.BAD_JSON)
        evaluate("""console.log('{"x":' + "[".repeat(34) + '0' + "]".repeat(34) + "}");""", Status.BAD_JSON)
        evaluate("""console.log("{}"); console.log("{}");""", Status.EVALUATION_ERROR)
        evaluate("6*7;", Status.NO_OUTPUT)
        val backpressure = evaluate("/*" + "x".repeat(131072) +
            "*/ console.log(JSON.stringify({text:'a'.repeat(200000)}));")
        check(backpressure?.getString("text")?.length == 200000)
        report += "Source, JSON, host capabilities and pipe limits PASS | 131132 B input and 200011 B output through separate pipes"

        fun heap(mebibytes: Int) = "console.log(JSON.stringify({size:new ArrayBuffer($mebibytes * 1024 * 1024).byteLength}));"
        check(evaluate(heap(32))?.getInt("size") == 32 * 1024 * 1024)
        // This pin treats its out-of-memory InternalError as uncatchable.
        evaluate(heap(80), Status.EVALUATION_ERROR)
        evaluate("function recurse() { return 1 + recurse(); } recurse();", Status.EVALUATION_ERROR)
        evaluate("const invalid = ;", Status.EVALUATION_ERROR)
        evaluate("throw null;", Status.EVALUATION_ERROR)
        val stack = evaluate("""try { function recurse(n) { return n + recurse(n + 1); } recurse(0); }
            catch(e) { console.log(JSON.stringify({error:e.message})); }""")
        check(stack?.optString("error")?.contains("stack", ignoreCase = true) == true) { "Stack ceiling did not report overflow" }
        expect(evaluator.evaluate(LOOP.toByteArray(), mode = Mode.INTERRUPT), Status.INTERRUPTED)
        for (mode in listOf(Mode.HARD_CPU, Mode.HARD_WALL)) {
            val source = if (mode == Mode.HARD_CPU) LOOP else SIMPLE
            val stopped = expect(evaluator.evaluate(source.toByteArray(), mode = mode), Status.WORKER_DIED)
            check(stopped.workerPid > 0 && stopped.diedBeforeUnbind) { "$mode did not kill an armed worker independently" }
            check(evaluate(SIMPLE)?.getInt("answer") == 42)
        }
        val cancellation = CancellationSignal()
        val cancelled = evaluator.evaluate(SIMPLE.toByteArray(), mode = Mode.DELAY, cancellation = cancellation) {
            expect(evaluator.evaluate(SIMPLE.toByteArray()), Status.BUSY)
            cancellation.cancel()
        }
        check(expect(cancelled, Status.CANCELLED).workerPid > 0)
        val late = expect(evaluator.evaluate(SIMPLE.toByteArray(), mode = Mode.DELAY, budget = 450), Status.TIMEOUT)
        check(late.workerPid > 0 && late.bytes.isEmpty() && !late.diedBeforeUnbind)
        check(evaluate(SIMPLE)?.getInt("answer") == 42)
        report += "Resource and lifecycle PASS | heap, stack, interrupt, hard CPU/wall, overlap, cancellation, deadline and recovery"
    }

    fun measureWorkloads(evaluator: IsolatedEvaluator, report: MutableList<String>) {
        val pids = mutableSetOf<Int>()
        fun run(label: String, source: String, answer: Int) {
            val bytes = source.toByteArray(Charsets.UTF_8)
            val outcome = evaluator.evaluate(bytes)
            check(outcome.workerPid > 0 && pids.add(outcome.workerPid)) { "Missing or reused workload worker" }
            check(outcome.status != Status.TEARDOWN_ERROR) { "Workload teardown failed" }
            val correct = outcome.status == Status.OK &&
                JSONObject(EvaluatorProtocol.utf8(outcome.bytes)).getInt("answer") == answer
            check(outcome.status != Status.OK || correct) { "Incorrect workload result" }
            report += "Evaluator workload | $label source=${bytes.size}B pid=${outcome.workerPid} " +
                "status=${outcome.status} correct=$correct"
        }

        run("small", SIMPLE, 42)
        val block = """total += (function (seed) {
            const record = { category: "local", values: [seed, seed + 2, seed * 2] };
            function score(item) { return item.values.reduce((sum, value) => sum + value, 0); }
            return score(record) + record.category.length;
        })(4);
        """
        val start = "let total = 0;\n"
        val end = "\nconsole.log(JSON.stringify({answer:total}));"
        val leaf = "console.log(JSON.stringify({answer:42}));"
        for (size in listOf(256 * 1024, 1024 * 1024, 2_866_721, 4 * 1024 * 1024)) {
            run("transfer", "/*" + "x".repeat(size - leaf.length - 4) + "*/" + leaf, 42)
            val count = (size - start.length - end.length) / block.length
            val padding = size - start.length - end.length - count * block.length
            run("structured", start + block.repeat(count) + " ".repeat(padding) + end, count * 23)
        }
        run("recovery", SIMPLE, 42)
    }
}
