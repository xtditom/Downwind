package me.ditom.downwind

import java.io.File
import me.ditom.downwind.download.REFUSED_REASON
import me.ditom.downwind.engine.LastFailure
import me.ditom.downwind.engine.LastFailureStore
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.presentation.FailureCodes
import me.ditom.downwind.presentation.ProblemCause
import me.ditom.downwind.presentation.listingFailure
import me.ditom.downwind.presentation.notStarted
import me.ditom.downwind.presentation.parseReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a failed link check is called, how it ends a queued job and what is kept of it across restarts. */
class LookupFailureTest {
    @Test
    fun aRefusalIsItsOwnKindOfFailure() {
        listOf("player_request_refused", "upstream_rate_limited", "traffic_check_redirect").forEach {
            assertEquals(ListingFailure.REFUSED, listingFailure(it))
        }
        assertEquals(ListingFailure.ACCESS, listingFailure("player_access_denied"))
        assertEquals(ListingFailure.ACCESS, listingFailure("public_video_required"))
        assertEquals(ListingFailure.NETWORK, listingFailure("upstream_http_error"))
        assertEquals(ListingFailure.EXTRACTION, listingFailure("redirect_denied"))
        assertEquals(ProblemCause.REFUSED, parseReason(REFUSED_REASON).cause)
    }

    @Test
    fun onlyAVideoOrLinkFailureLetsTheQueueGoOn() {
        assertEquals(REFUSED_REASON, ListingFailure.REFUSED.notStarted().reason)
        assertEquals(
            setOf(ListingFailure.ACCESS, ListingFailure.UNSUPPORTED_URL),
            ListingFailure.entries.filter { it.notStarted().jobSpecific }.toSet(),
        )
    }

    @Test
    fun theRecordSurvivesANewInstanceAndTheNewestFailureReplacesIt() {
        val stored = FakeStore()
        LastFailureStore(stored).failed(ListingFailure.REFUSED, "watch.login_required", 1_000)
        assertEquals(LastFailure(ListingFailure.REFUSED, "watch.login_required", 1_000), LastFailureStore(stored).read())
        LastFailureStore(stored).failed(ListingFailure.NETWORK, "network_error", 2_000)
        assertEquals(LastFailure(ListingFailure.NETWORK, "network_error", 2_000), LastFailureStore(stored).read())
    }

    @Test
    fun aLaterSuccessMarksTheRecordAndKeepsIt() {
        val stored = FakeStore()
        LastFailureStore(stored).succeeded()
        assertTrue(stored.values.isEmpty())
        LastFailureStore(stored).failed(ListingFailure.REFUSED, "tv_samsung.http_429", 1_000)
        LastFailureStore(stored).succeeded()
        assertEquals(
            LastFailure(ListingFailure.REFUSED, "tv_samsung.http_429", 1_000, laterSuccess = true),
            LastFailureStore(stored).read(),
        )
        LastFailureStore(stored).failed(ListingFailure.ACCESS, "visionos.error", 2_000)
        assertFalse(LastFailureStore(stored).read()!!.laterSuccess)
    }

    @Test
    fun onlyTheFourListedFieldsAreStoredAndNeverOtherText() {
        val stored = FakeStore()
        val store = LastFailureStore(stored)
        store.failed(ListingFailure.EXTRACTION, "watch.login_required", 1_000)
        store.succeeded()
        assertEquals(setOf("lookupFailure", "lookupCode", "lookupAt", "lookupLaterSuccess"), stored.values.keys)
        listOf(
            "https://www.youtube.com/watch?v=DwFixture01", "DwFixture01", "Sign in to confirm", "watch.DwFixture01",
            "DwFixture01.error", "watch.", ".error", "watch.error.more", "ExtractorError",
        ).forEach {
            store.failed(ListingFailure.EXTRACTION, it, 2_000)
            assertNull(store.read()!!.code)
            assertEquals(setOf("lookupFailure", "lookupAt"), stored.values.keys)
        }
    }

    @Test
    fun unknownStoredValuesAreIgnored() {
        assertNull(LastFailureStore(FakeStore()).read())
        assertNull(LastFailureStore(FakeStore(mapOf("lookupFailure" to "https://media.invalid"))).read())
        val hostile = FakeStore(mapOf("lookupFailure" to "ACCESS", "lookupCode" to "a private title", "lookupAt" to 5L))
        assertEquals(LastFailure(ListingFailure.ACCESS, null, 5), LastFailureStore(hostile).read())
    }

    @Test
    fun theCodeIsTheEvidenceWhenThereIsSome() {
        assertEquals("watch.login_required", FailureCodes.of("player_request_refused", "watch.login_required"))
        assertEquals("network_error", FailureCodes.of("network_error", null))
        assertEquals("redirect_denied", FailureCodes.of("redirect_denied", "somewhere.else"))
        assertNull(FailureCodes.of("ExtractorError", null))
    }

    @Test
    fun everyStatusAndClientTheScriptCanNameIsKnown() {
        val script = repoFile("app/src/engine/assets/youtube_metadata.py").readText()
        fun words(name: String) = Regex("^$name = \\(([^)]*)\\)", RegexOption.MULTILINE).find(script)!!
            .groupValues[1].let { Regex("\"([A-Za-z0-9_]+)\"").findAll(it).map { match -> match.groupValues[1] }.toList() }
        val statuses = words("PLAYABILITY")
        val clients = words("CLIENTS")
        assertTrue(statuses.size >= 7 && clients.size >= 10)
        statuses.forEach { assertTrue(it, FailureCodes.isEvidence("watch.${it.lowercase()}")) }
        clients.forEach { assertTrue(it, FailureCodes.isEvidence("$it.http_429")) }
    }

    private fun repoFile(path: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, path)
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("$path not found above ${File("").absolutePath}")
    }
}
