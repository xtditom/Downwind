package me.ditom.downwind.engine

import java.util.concurrent.atomic.AtomicInteger

/**
 * Counts switches between engines. A listing carries the number current when it was read, so a download
 * is never queued from the listing of an engine that has since been replaced. Advanced on the listing
 * thread, which also runs every lookup; read from any thread.
 */
internal class EngineGeneration {
    private val value = AtomicInteger()

    fun current() = value.get()

    fun advance() {
        value.incrementAndGet()
    }

    /** Whether a listing read at [listed] may be queued. [changing] is a change that has not finished. */
    fun admits(listed: Int, changing: Boolean) = !changing && listed == current()
}
