package me.ditom.downwind

import me.ditom.downwind.probe.ReviewedReferencePlayers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReviewedReferencePlayersTest {
    private val header = "downwind-reference-players-v1"
    private val prefix = """fixture({"requests": [{"type": "n", "challenges": ["""
    private val suffix = "]}], \"output_preprocessed\": false})));\n        "

    @Test
    fun catalogCanAddReviewedProfilesAndRejectsBadRecordsAsAUnit() {
        val first = "1".repeat(64)
        val second = "2".repeat(64)
        val catalog = checkNotNull(ReviewedReferencePlayers.parse("$header\n01234567-tv $first\n89abcdef-tv $second\n"))
        assertEquals("01234567-tv", catalog.profile(first))
        assertEquals("89abcdef-tv", catalog.profile(second))
        assertNull(catalog.profile("0".repeat(64)))
        assertNull(ReviewedReferencePlayers.parse("$header\n01234567-tv $first\n89abcdef-tv $first"))
        assertNull(ReviewedReferencePlayers.parse("$header\n01234567-tv $first\n01234567-tv $second"))
        assertNull(ReviewedReferencePlayers.parse("$header\n01234567-tv $first\nremote https://example.invalid"))
        assertNull(ReviewedReferencePlayers.parse("unrecognized\n01234567-tv $first"))
    }

    @Test
    fun onlyCanonicalDistinctNValuesAreExcludedFromExecutableDigest() {
        fun digest(values: String, code: String = prefix, end: String = suffix) =
            ReviewedReferencePlayers.executableDigest("$code$values$end".encodeToByteArray())

        val original = checkNotNull(digest("\"x\""))
        assertEquals(original, digest("\"fresh-1\", \"fresh.2~\""))
        assertNotEquals(original, digest("\"x\"", "modified$prefix"))
        assertNull(digest("\"x\", \"x\""))
        assertNull(digest("\"x\\u0022\", \"y\""))
        assertNull(digest("\"x\"];other();[\"y\""))
        assertNull(digest((1..9).joinToString(", ") { "\"n$it\"" }))
        assertNull(digest("\"x\"", end = suffix.replace("false", "true")))
    }
}
