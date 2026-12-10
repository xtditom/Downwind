package me.ditom.downwind.engine

import android.os.CancellationSignal
import java.io.Closeable
import me.ditom.downwind.probe.SolverProgram

/** Runs the extraction job's JavaScript. One instance serves one job, on the Python dispatcher. */
internal interface ChallengeRuntime : Closeable {
    /** Fails fast, before the job uses the network, when this device cannot run challenge code. */
    fun prepare(cancellation: CancellationSignal, deadline: Long) {}

    /**
     * Runs one admitted [source], which writes a single JSON object with `console.log`. Returns an
     * `EvaluatorProtocol.Status` byte followed, when the status is `OK`, by that output.
     */
    fun evaluate(source: ByteArray, program: SolverProgram?, cancellation: CancellationSignal, deadline: Long): ByteArray
}

/** The installed WebView cannot isolate, limit and stop challenge code. There is no in-app fallback. */
internal class UnsupportedRuntimeException(val reason: String) : Exception(reason)
