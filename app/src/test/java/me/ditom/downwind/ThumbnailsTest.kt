package me.ditom.downwind

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import me.ditom.downwind.engine.YouTubeThumbnails
import me.ditom.downwind.thumbnails.Failure
import me.ditom.downwind.thumbnails.FailureTracker
import me.ditom.downwind.thumbnails.FetchResult
import me.ditom.downwind.thumbnails.ThumbnailDiskCache
import me.ditom.downwind.thumbnails.ThumbnailFetcher
import me.ditom.downwind.thumbnails.ThumbnailPolicy
import me.ditom.downwind.thumbnails.ThumbnailSource
import me.ditom.downwind.thumbnails.ThumbnailStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

private const val HOST = "i.ytimg.com"
private fun source(id: String = "jNQXAC9IVRw") = ThumbnailSource(id, "https://$HOST/vi/$id/mqdefault.jpg", HOST)

class ThumbnailPolicyTest {
    @Test
    fun youtubeRuleBuildsTheImageAddressFromAnElevenCharacterId() {
        val s = YouTubeThumbnails.forVideo("jNQXAC9IVRw")!!
        assertEquals("https://i.ytimg.com/vi/jNQXAC9IVRw/mqdefault.jpg", s.url)
        assertEquals("jNQXAC9IVRw", s.key)
        assertTrue(ThumbnailPolicy.allows(s))
    }

    @Test
    fun youtubeRuleRefusesAnythingThatIsNotAVideoId() {
        listOf(null, "", "short", "jNQXAC9IVRw1", "jNQXAC9IVR/", "../etc/pass", "jNQXAC9 VRw", "jNQXAC9IVR\n").forEach {
            assertNull(it, YouTubeThumbnails.forVideo(it))
        }
    }

    @Test
    fun onlyHttpsOnTheSourcesOwnHostIsAllowed() {
        fun ok(url: String) = ThumbnailPolicy.allows(ThumbnailSource("abc", url, HOST))
        assertTrue(ok("https://i.ytimg.com/vi/abc/mqdefault.jpg"))
        assertTrue(ok("https://I.YTIMG.COM:443/vi/abc/mqdefault.jpg"))
        assertFalse(ok("http://i.ytimg.com/vi/abc/mqdefault.jpg"))
        assertFalse(ok("https://i.ytimg.com:8443/vi/abc/mqdefault.jpg"))
        assertFalse(ok("https://i.ytimg.com.evil.example/vi/abc/mqdefault.jpg"))
        assertFalse(ok("https://i.ytimg.com@evil.example/vi/abc/mqdefault.jpg"))
        assertFalse(ok("https://evil.example/vi/abc/mqdefault.jpg"))
        assertFalse(ok("https://i.ytimg.com/vi/abc/mqdefault.jpg#x"))
        assertFalse(ok("file:///etc/passwd"))
        assertFalse(ok("not a url"))
    }

    @Test
    fun keysBecomeFileNamesSoOnlyPlainCharactersPass() {
        assertTrue(ThumbnailPolicy.validKey("jNQXAC9IVRw"))
        assertTrue(ThumbnailPolicy.validKey("a_b-C1"))
        listOf("", "a/b", "..", "a.b", "a b", "é", "x".repeat(65)).forEach { assertFalse(it, ThumbnailPolicy.validKey(it)) }
    }

    @Test
    fun onlyJpegAndWebpAreAccepted() {
        assertTrue(ThumbnailPolicy.acceptsContentType("image/jpeg"))
        assertTrue(ThumbnailPolicy.acceptsContentType("IMAGE/WEBP; charset=binary"))
        assertFalse(ThumbnailPolicy.acceptsContentType("image/png"))
        assertFalse(ThumbnailPolicy.acceptsContentType("text/html"))
        assertFalse(ThumbnailPolicy.acceptsContentType(null))
    }

    @Test
    fun compressedSizeIsBounded() {
        assertTrue(ThumbnailPolicy.acceptsLength(-1))
        assertTrue(ThumbnailPolicy.acceptsLength(ThumbnailPolicy.MAX_BYTES.toLong()))
        assertFalse(ThumbnailPolicy.acceptsLength(ThumbnailPolicy.MAX_BYTES + 1L))
        assertFalse(ThumbnailPolicy.acceptsLength(0))
    }

    @Test
    fun decodedSizeIsBoundedBySideAndByPixelCount() {
        assertTrue(ThumbnailPolicy.sourceSizeAllowed(320, 180))
        assertTrue(ThumbnailPolicy.sourceSizeAllowed(2048, 1500))
        assertFalse(ThumbnailPolicy.sourceSizeAllowed(2049, 100))
        assertFalse(ThumbnailPolicy.sourceSizeAllowed(2048, 2048))
        assertFalse(ThumbnailPolicy.sourceSizeAllowed(0, 100))
        assertFalse(ThumbnailPolicy.sourceSizeAllowed(-1, -1))
    }

    @Test
    fun targetSizeShrinksToTheLimitsAndNeverGrows() {
        assertEquals(Pair(320, 180), ThumbnailPolicy.targetSize(320, 180))
        assertEquals(Pair(480, 270), ThumbnailPolicy.targetSize(1920, 1080))
        assertEquals(Pair(270, 270), ThumbnailPolicy.targetSize(1000, 1000))
        val (w, h) = ThumbnailPolicy.targetSize(2000, 10)
        assertTrue(w <= 480 && h >= 1)
    }
}

class FailureTrackerTest {
    private var now = 0L
    private fun tracker(capacity: Int = 64) = FailureTracker(capacity) { now }

    @Test
    fun aPermanentFailureIsNeverRetried() {
        val t = tracker()
        t.record("a", Failure.PERMANENT)
        now += 24 * 3_600_000L
        assertTrue(t.blocked("a"))
        assertFalse(t.blocked("b"))
    }

    @Test
    fun temporaryFailuresBackOffThenAllowAnotherTry() {
        val t = tracker()
        t.record("a", Failure.TEMPORARY)
        now += 29_999
        assertTrue(t.blocked("a"))
        now += 1
        assertFalse(t.blocked("a"))
        t.record("a", Failure.TEMPORARY)
        now += 119_999
        assertTrue(t.blocked("a"))
        now += 1
        assertFalse(t.blocked("a"))
        t.record("a", Failure.TEMPORARY)
        now += 599_999
        assertTrue(t.blocked("a"))
        now += 1
        assertFalse(t.blocked("a"))
        // The wait stops growing at ten minutes.
        t.record("a", Failure.TEMPORARY)
        now += 600_000
        assertFalse(t.blocked("a"))
    }

    @Test
    fun successForgetsTheItem() {
        val t = tracker()
        t.record("a", Failure.TEMPORARY)
        t.succeeded("a")
        assertFalse(t.blocked("a"))
        assertEquals(0, t.remembered())
    }

    @Test
    fun repeatedTemporaryFailuresPauseTheWholeStoreUntilItResumesOrTimesOut() {
        val t = tracker()
        repeat(FailureTracker.PAUSE_AFTER) { t.record("item$it", Failure.TEMPORARY) }
        assertTrue(t.blocked("fresh"))
        t.resume()
        assertFalse(t.blocked("fresh"))
        repeat(FailureTracker.PAUSE_AFTER) { t.record("other$it", Failure.TEMPORARY) }
        assertTrue(t.blocked("fresh"))
        now += FailureTracker.PAUSE_MILLIS
        assertFalse(t.blocked("fresh"))
    }

    @Test
    fun aSuccessBreaksTheRunOfFailures() {
        val t = tracker()
        repeat(FailureTracker.PAUSE_AFTER - 1) { t.record("i$it", Failure.TEMPORARY) }
        t.succeeded("ok")
        t.record("last", Failure.TEMPORARY)
        assertFalse(t.blocked("fresh"))
    }

    @Test
    fun theRecordOfFailuresIsBounded() {
        val t = tracker(capacity = 8)
        repeat(100) { t.record("k$it", Failure.PERMANENT) }
        assertEquals(8, t.remembered())
        // The oldest were forgotten, so they may be tried again; the newest are still remembered.
        assertFalse(t.blocked("k0"))
        assertTrue(t.blocked("k99"))
    }
}

class ThumbnailDiskCacheTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun writesAndReadsBack() {
        val cache = ThumbnailDiskCache(folder.newFolder())
        cache.write("abc", byteArrayOf(1, 2, 3))
        assertEquals(listOf<Byte>(1, 2, 3), cache.read("abc")!!.toList())
        assertNull(cache.read("missing"))
    }

    @Test
    fun refusesKeysThatCouldEscapeTheFolder() {
        val dir = folder.newFolder()
        val cache = ThumbnailDiskCache(dir)
        cache.write("../escape", byteArrayOf(1))
        assertNull(cache.read("../escape"))
        assertEquals(0, folder.root.listFiles { f -> f.isFile }!!.size)
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun anOversizedImageIsNotStored() {
        val cache = ThumbnailDiskCache(folder.newFolder())
        cache.write("big", ByteArray(ThumbnailPolicy.MAX_BYTES + 1))
        assertNull(cache.read("big"))
    }

    @Test
    fun staysWithinItsLimitByRemovingTheLeastRecentlyUsed() {
        val dir = folder.newFolder()
        val cache = ThumbnailDiskCache(dir, maxBytes = 2500)
        cache.write("old", ByteArray(1000))
        File(dir, "old.img").setLastModified(1_000)
        cache.write("mid", ByteArray(1000))
        File(dir, "mid.img").setLastModified(2_000)
        cache.write("new", ByteArray(1000))
        assertNull(cache.read("old"))
        assertNotNull(cache.read("mid"))
        assertNotNull(cache.read("new"))
        assertTrue(cache.sizeBytes() <= 2500)
    }

    @Test
    fun readingRefreshesRecency() {
        val dir = folder.newFolder()
        val cache = ThumbnailDiskCache(dir, maxBytes = 2500)
        cache.write("a", ByteArray(1000))
        File(dir, "a.img").setLastModified(1_000)
        cache.write("b", ByteArray(1000))
        File(dir, "b.img").setLastModified(2_000)
        cache.read("a")
        cache.write("c", ByteArray(1000))
        assertNotNull(cache.read("a"))
        assertNull(cache.read("b"))
    }
}

class ThumbnailStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private var now = 0L
    private val scopeJob = SupervisorJob()
    private val scope = CoroutineScope(scopeJob + Dispatchers.Default)

    private class Fetcher(val respond: suspend (ThumbnailSource) -> FetchResult) : ThumbnailFetcher {
        val calls = AtomicInteger()
        val cancelled = AtomicInteger()
        override suspend fun fetch(source: ThumbnailSource): FetchResult {
            calls.incrementAndGet()
            try {
                return respond(source)
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelled.incrementAndGet()
                throw e
            }
        }
    }

    private fun image(text: String = "x") = FetchResult.Bytes(text.toByteArray())

    private fun store(
        fetcher: Fetcher,
        memory: Long = 1_000,
        decode: (ByteArray) -> String? = { String(it) },
    ) = ThumbnailStore(
        fetcher, ThumbnailDiskCache(folder.newFolder()), decode, { it.length }, scope, memory, clock = { now },
    )

    @Test
    fun loadsDecodesAndRemembersAnImage() = runBlocking {
        val fetcher = Fetcher { image("picture") }
        val store = store(fetcher)
        assertEquals("picture", store.load(source()))
        assertEquals("picture", store.cached("jNQXAC9IVRw"))
        assertEquals("picture", store.load(source()))
        assertEquals(1, fetcher.calls.get())
    }

    @Test
    fun concurrentRequestsShareOneFetch() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val fetcher = Fetcher { gate.await(); image("shared") }
        val store = store(fetcher)
        val a = async { store.load(source()) }
        val b = async { store.load(source()) }
        yield()
        gate.complete(Unit)
        assertEquals("shared", a.await())
        assertEquals("shared", b.await())
        assertEquals(1, fetcher.calls.get())
    }

    @Test
    fun theDiskCacheServesALaterStoreWithoutTheNetwork() = runBlocking {
        val dir = folder.newFolder()
        val first = Fetcher { image("kept") }
        ThumbnailStore<String>(first, ThumbnailDiskCache(dir), { String(it) }, { it.length }, scope, 1_000).load(source())
        val second = Fetcher { error("must not be called") }
        val store = ThumbnailStore<String>(second, ThumbnailDiskCache(dir), { String(it) }, { it.length }, scope, 1_000)
        assertEquals("kept", store.load(source()))
        assertEquals(0, second.calls.get())
    }

    @Test
    fun aCorruptDiskEntryIsDiscardedAndFetchedAgain() = runBlocking {
        val dir = folder.newFolder()
        ThumbnailDiskCache(dir).write("jNQXAC9IVRw", "BAD".toByteArray())
        val fetcher = Fetcher { image("good") }
        val store = ThumbnailStore<String>(
            fetcher, ThumbnailDiskCache(dir), { if (String(it) == "BAD") null else String(it) }, { it.length }, scope, 1_000,
        )
        assertEquals("good", store.load(source()))
        assertEquals(1, fetcher.calls.get())
    }

    @Test
    fun memoryIsBoundedByWeightAndKeepsTheNewest() = runBlocking {
        val fetcher = Fetcher { image("12345") }
        val store = store(fetcher, memory = 10)
        store.load(source("aaaaaaaaaaa"))
        store.load(source("bbbbbbbbbbb"))
        store.load(source("ccccccccccc"))
        assertNull(store.cached("aaaaaaaaaaa"))
        assertNotNull(store.cached("bbbbbbbbbbb"))
        assertNotNull(store.cached("ccccccccccc"))
    }

    @Test
    fun aPermanentFailureIsNotRequestedAgain() = runBlocking {
        val fetcher = Fetcher { FetchResult.Failed(Failure.PERMANENT) }
        val store = store(fetcher)
        assertNull(store.load(source()))
        now += 3_600_000
        assertNull(store.load(source()))
        assertEquals(1, fetcher.calls.get())
    }

    @Test
    fun anUndecodableImageCountsAsPermanent() = runBlocking {
        val fetcher = Fetcher { image("junk") }
        val store = store(fetcher, decode = { null })
        assertNull(store.load(source()))
        assertNull(store.load(source()))
        assertEquals(1, fetcher.calls.get())
    }

    @Test
    fun aTemporaryFailureIsRetriedOnlyAfterItsBackoff() = runBlocking {
        var fail = true
        val fetcher = Fetcher { if (fail) FetchResult.Failed(Failure.TEMPORARY) else image("back") }
        val store = store(fetcher)
        assertNull(store.load(source()))
        assertNull(store.load(source()))
        assertEquals(1, fetcher.calls.get())
        fail = false
        now += 30_000
        assertEquals("back", store.load(source()))
        assertEquals(2, fetcher.calls.get())
    }

    @Test
    fun aWholeSessionIsNeverBlockedForGood() = runBlocking {
        val fetcher = Fetcher { FetchResult.Failed(Failure.TEMPORARY) }
        val store = store(fetcher)
        repeat(FailureTracker.PAUSE_AFTER) { store.load(source("item${it}xxxxxxx".take(11))) }
        val before = fetcher.calls.get()
        assertNull(store.load(source("freshxxxxxx")))
        assertEquals(before, fetcher.calls.get())
        store.resume()
        assertNull(store.load(source("freshxxxxxx")))
        assertEquals(before + 1, fetcher.calls.get())
    }

    @Test
    fun anAddressOffTheAllowedHostIsNeverRequested() = runBlocking {
        val fetcher = Fetcher { image("x") }
        val store = store(fetcher)
        assertNull(store.load(ThumbnailSource("abc", "https://evil.example/x.jpg", HOST)))
        assertEquals(0, fetcher.calls.get())
    }

    @Test
    fun switchingOffRefusesNewRequests() = runBlocking {
        val fetcher = Fetcher { image("x") }
        val store = store(fetcher)
        store.setEnabled(false)
        assertNull(store.load(source()))
        assertEquals(0, fetcher.calls.get())
        store.setEnabled(true)
        assertEquals("x", store.load(source()))
    }

    @Test
    fun switchingOffCancelsAFetchInFlight() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val fetcher = Fetcher { started.complete(Unit); awaitCancellation() }
        val store = store(fetcher)
        val waiting = async { store.load(source()) }
        started.await()
        store.setEnabled(false)
        assertNull(waiting.await())
        assertEquals(1, fetcher.cancelled.get())
    }

    @Test
    fun aFetchIsCancelledWhenItsLastWaiterLeaves() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val fetcher = Fetcher { started.complete(Unit); awaitCancellation() }
        val store = store(fetcher)
        val first = async { store.load(source()) }
        val second = async { store.load(source()) }
        started.await()
        yield()
        first.cancelAndJoin()
        assertEquals(0, fetcher.cancelled.get())
        second.cancelAndJoin()
        // The fetch is in another coroutine; give its cancellation a moment to arrive.
        repeat(100) { if (fetcher.cancelled.get() == 0) kotlinx.coroutines.delay(10) }
        assertEquals(1, fetcher.cancelled.get())
        assertEquals(1, fetcher.calls.get())
    }
}
