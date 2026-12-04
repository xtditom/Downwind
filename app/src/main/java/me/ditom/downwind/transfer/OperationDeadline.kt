package me.ditom.downwind.transfer

import java.util.concurrent.TimeUnit.MILLISECONDS

/** One elapsed-time budget shared by the stages of an admitted job. */
internal class OperationDeadline(timeoutMillis: Long, private val nanoTime: () -> Long) {
    private val started = nanoTime()
    private val budget = MILLISECONDS.toNanos(timeoutMillis)

    fun expired() = nanoTime() - started >= budget
}
