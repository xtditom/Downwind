package me.ditom.downwind.thumbnails

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal sealed interface FetchResult {
    class Bytes(val data: ByteArray) : FetchResult
    class Failed(val failure: Failure) : FetchResult
}

/** Gets the bytes of one thumbnail. It must stop promptly when its coroutine is cancelled. */
internal interface ThumbnailFetcher {
    suspend fun fetch(source: ThumbnailSource): FetchResult
}

/**
 * Loads thumbnails for the screens that are showing them, and nothing else. It is generic over the decoded image so
 * that its rules can be tested without Android.
 *
 * - A request is made only when a screen asks for an image it is composing. There is no prefetch, refresh or polling.
 * - Concurrent requests for one image share a single fetch; it is cancelled when the last one stops waiting.
 * - Memory is bounded in bytes ([memoryBytes]), disk by [ThumbnailDiskCache], failures by [FailureTracker].
 * - [setEnabled] false stops new requests and cancels those in flight.
 */
internal class ThumbnailStore<T : Any>(
    private val fetcher: ThumbnailFetcher,
    private val disk: ThumbnailDiskCache,
    private val decode: (ByteArray) -> T?,
    private val weigh: (T) -> Int,
    private val scope: CoroutineScope,
    private val memoryBytes: Long,
    clock: () -> Long = System::currentTimeMillis,
) {
    private class Flight<T : Any>(val deferred: Deferred<T?>) {
        var waiters = 0
    }

    private val failures = FailureTracker(clock = clock)
    private val flights = HashMap<String, Flight<T>>()
    private val lock = Any()
    private val memory = object : LinkedHashMap<String, T>(16, 0.75f, true) {}
    private var memoryUsed = 0L

    @Volatile
    var enabled = true
        private set

    fun setEnabled(on: Boolean) {
        enabled = on
        if (!on) synchronized(lock) { flights.values.toList() }.forEach { it.deferred.cancel() }
    }

    /** The app is in the foreground again, so a store-wide pause after repeated failures ends. */
    fun resume() = failures.resume()

    fun cached(key: String): T? = synchronized(lock) { memory[key] }

    fun trimMemory() = synchronized(lock) {
        memory.clear()
        memoryUsed = 0
    }

    /** What the cached pictures take on disk. Reads the disk; call off the main thread. */
    fun cacheBytes() = disk.sizeBytes()

    /**
     * Removes every cached picture, on disk and in memory. Fetches in flight are cancelled and waited for first, so none
     * writes afterwards. Deletes files; call off the main thread.
     */
    suspend fun clear() {
        val running = synchronized(lock) { flights.values.map { it.deferred }.also { flights.clear() } }
        running.forEach { it.cancelAndJoin() }
        disk.clear()
        trimMemory()
    }

    /** The image, or null when there is none to show: switched off, blocked, failed or not available. */
    suspend fun load(source: ThumbnailSource): T? {
        cached(source.key)?.let { return it }
        if (!enabled || !ThumbnailPolicy.allows(source) || failures.blocked(source.key)) return null
        val flight = synchronized(lock) {
            // A fetch cancelled by the switch is not joined again; a fresh one starts.
            if (flights[source.key]?.deferred?.isCancelled == true) flights.remove(source.key)
            flights.getOrPut(source.key) {
                Flight(scope.async(start = CoroutineStart.LAZY) { fetchAndDecode(source) })
            }.also { it.waiters++ }
        }
        flight.deferred.start()
        try {
            return flight.deferred.await()
        } catch (e: CancellationException) {
            // Cancelled by the switch, not by the caller: there is simply no image. Cancelled caller: stop.
            currentCoroutineContext().ensureActive()
            return null
        } finally {
            synchronized(lock) {
                flight.waiters--
                if (flight.waiters == 0) {
                    flight.deferred.cancel()
                    if (flights[source.key] === flight) flights.remove(source.key)
                }
            }
        }
    }

    private suspend fun fetchAndDecode(source: ThumbnailSource): T? {
        disk.read(source.key)?.let { bytes ->
            decodeOrNull(bytes)?.let { return remember(source.key, it) }
            disk.delete(source.key)
        }
        return when (val result = fetcher.fetch(source)) {
            is FetchResult.Failed -> {
                failures.record(source.key, result.failure)
                null
            }
            is FetchResult.Bytes -> {
                val image = decodeOrNull(result.data)
                if (image == null) {
                    failures.record(source.key, Failure.PERMANENT)
                    null
                } else {
                    disk.write(source.key, result.data)
                    remember(source.key, image)
                }
            }
        }
    }

    private fun decodeOrNull(bytes: ByteArray): T? = try {
        decode(bytes)
    } catch (_: Exception) {
        null
    }

    private fun remember(key: String, image: T): T {
        failures.succeeded(key)
        synchronized(lock) {
            memory.put(key, image)?.let { memoryUsed -= weigh(it) }
            memoryUsed += weigh(image)
            val iterator = memory.entries.iterator()
            while (memoryUsed > memoryBytes && iterator.hasNext()) {
                val eldest = iterator.next()
                if (eldest.value === image) continue
                memoryUsed -= weigh(eldest.value)
                iterator.remove()
            }
        }
        return image
    }
}
