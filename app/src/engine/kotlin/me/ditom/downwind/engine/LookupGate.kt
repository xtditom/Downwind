package me.ditom.downwind.engine

/**
 * Admits the result of the newest lookup only. Starting another one, or anything else that makes the
 * running one irrelevant, cancels it and turns its result away. Use from one thread.
 */
internal class LookupGate {
    private var ticket = 0
    private var cancelRunning: (() -> Unit)? = null

    /** The ticket to present to [admits] with the result. [cancel] stops the lookup. */
    fun start(cancel: () -> Unit): Int {
        supersede()
        cancelRunning = cancel
        return ticket
    }

    fun supersede() {
        ticket++
        cancelRunning?.also { cancelRunning = null }?.invoke()
    }

    /** True once, for the result of the lookup that is still wanted. */
    fun admits(presented: Int): Boolean {
        if (presented != ticket || cancelRunning == null) return false
        cancelRunning = null
        return true
    }
}
