package me.ditom.downwind.probe

import android.content.Context
import android.os.CancellationSignal
import me.ditom.downwind.engine.ChallengeRuntime
import me.ditom.downwind.probe.EvaluatorProtocol.Mode
import me.ditom.downwind.probe.EvaluatorProtocol.Status

/**
 * The former runtime, kept in the debug build as a development reference: Downwind's own isolated
 * service with the experimental V8 ([v8]) or the QuickJS-NG diagnostic engine. The internal build
 * uses `SandboxRuntime`.
 */
internal class IsolatedRuntime(
    context: Context,
    private val v8: Boolean,
    traceLifecycle: Boolean = false,
    report: (String) -> Unit = {},
) : ChallengeRuntime {
    private val evaluator = IsolatedEvaluator(context, traceLifecycle, report)

    override fun evaluate(
        source: ByteArray, program: SolverProgram?, cancellation: CancellationSignal, deadline: Long,
    ): ByteArray {
        // The V8 worker checks readiness with its own constant and answers for the host's script.
        val startup = v8 && source.contentEquals(READY_SOURCE)
        val outcome = evaluator.evaluate(
            if (startup) V8DeviceProbe.STARTUP_SOURCE.encodeToByteArray() else source,
            mode = when {
                startup -> Mode.V8_BOUNDED_STARTUP
                v8 -> Mode.V8_LIVE_REFERENCE
                else -> Mode.NORMAL
            },
            cancellation = cancellation, operationDeadline = deadline, program = program,
        )
        val bytes = if (startup && outcome.status == Status.OK) {
            check(outcome.bytes.contentEquals("{\"answer\":42}".encodeToByteArray()))
            "{\"ready\":true}".encodeToByteArray()
        } else outcome.bytes
        return byteArrayOf(outcome.status.ordinal.toByte()) + bytes
    }

    override fun close() = evaluator.close()

    private companion object {
        val READY_SOURCE = "console.log(JSON.stringify({ready:true}));".encodeToByteArray()
    }
}
