package me.ditom.downwind.thumbnails

/** Why a request did not give an image. A permanent failure will not change by trying again. */
internal enum class Failure { PERMANENT, TEMPORARY }

/**
 * Remembers failures so that a broken image or a lost connection never turns into a storm of retries, and never
 * blocks loading for the rest of the session either.
 *
 * - Permanent failures (not found, wrong type, too large, undecodable) are remembered and not tried again.
 * - Temporary failures back off per item: 30 seconds, then 2 minutes, then 10 minutes between tries.
 * - After [PAUSE_AFTER] temporary failures in a row, with no success between, the whole store pauses. It resumes
 *   after [PAUSE_MILLIS] or when [resume] is called, which the app does when it returns to the foreground.
 * - At most [capacity] items are remembered; the least recently used is forgotten first.
 */
internal class FailureTracker(private val capacity: Int = 64, private val clock: () -> Long) {
    private class Entry(var permanent: Boolean, var attempts: Int, var retryAt: Long)

    private val entries = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>) = size > capacity
    }
    private var consecutive = 0
    private var pausedUntil = 0L

    @Synchronized
    fun blocked(key: String): Boolean {
        val now = clock()
        if (now < pausedUntil) return true
        val entry = entries[key] ?: return false
        return entry.permanent || now < entry.retryAt
    }

    @Synchronized
    fun record(key: String, failure: Failure) {
        val now = clock()
        val entry = entries.getOrPut(key) { Entry(false, 0, 0) }
        if (failure == Failure.PERMANENT) {
            entry.permanent = true
            return
        }
        entry.attempts++
        entry.retryAt = now + BACKOFF_MILLIS[minOf(entry.attempts, BACKOFF_MILLIS.size) - 1]
        if (++consecutive >= PAUSE_AFTER) pausedUntil = now + PAUSE_MILLIS
    }

    @Synchronized
    fun succeeded(key: String) {
        entries.remove(key)
        consecutive = 0
        pausedUntil = 0
    }

    /** The app came back to the foreground: a store-wide pause ends. Per-item waits are left as they are. */
    @Synchronized
    fun resume() {
        pausedUntil = 0
        consecutive = 0
    }

    @Synchronized
    fun remembered() = entries.size

    companion object {
        val BACKOFF_MILLIS = longArrayOf(30_000, 120_000, 600_000)
        const val PAUSE_AFTER = 5
        const val PAUSE_MILLIS = 300_000L
    }
}
