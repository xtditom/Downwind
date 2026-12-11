package me.ditom.downwind

import me.ditom.downwind.engine.EngineGeneration
import me.ditom.downwind.engine.LookupGate
import me.ditom.downwind.engine.ShareArrival
import me.ditom.downwind.engine.SharedLink
import me.ditom.downwind.engine.shareArrival
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntakeTest {
    private val first = "dQw4w9WgXcQ"
    private val second = "aqz-KE-bpKQ"
    private val accepted = SharedLink.Accepted(first)

    @Test
    fun acceptsTheSupportedLinkForms() {
        listOf(
            "https://www.youtube.com/watch?v=$first&list=PL123&t=4s",
            "https://youtu.be/$first?si=tracking",
            "https://m.youtube.com/watch?v=$first",
            "https://music.youtube.com/watch?v=$first&feature=share",
            "https://youtube.com/shorts/$first?feature=share",
            "youtu.be/$first",
        ).forEach { assertEquals(it, accepted, SharedLink.parse(it)) }
        assertEquals("https://www.youtube.com/watch?v=$first", accepted.url)
    }

    @Test
    fun findsALinkInOrdinaryText() {
        assertEquals(accepted, SharedLink.parse("Watch this: https://youtu.be/$first."))
        assertEquals(accepted, SharedLink.parse("Title\nhttps://youtu.be/$first\n"))
        assertEquals(accepted, SharedLink.parse("(see <https://youtu.be/$first>)"))
        // The same video twice is not ambiguous.
        assertEquals(accepted, SharedLink.parse("https://youtu.be/$first or https://www.youtube.com/watch?v=$first"))
    }

    @Test
    fun refusesEmptyUnsupportedAndAmbiguousText() {
        assertEquals(SharedLink.Empty, SharedLink.parse(null))
        assertEquals(SharedLink.Empty, SharedLink.parse("  \n "))
        assertEquals(
            SharedLink.Several, SharedLink.parse("https://youtu.be/$first https://youtu.be/$second"),
        )
        listOf(
            "just some words",
            "https://example.com/watch?v=$first",
            "https://youtube.com.example.org/watch?v=$first",
            "https://user@youtube.com/watch?v=$first",
            "https://youtube.com:8443/watch?v=$first",
            "ftp://youtube.com/watch?v=$first",
            "javascript:alert(1)",
            "https://www.youtube.com/playlist?list=PL123",
            "https://youtu.be/short",
            "https://youtu.be/$first " + "x".repeat(SharedLink.MAX_LENGTH),
        ).forEach { assertEquals(it, SharedLink.Unsupported, SharedLink.parse(it)) }
    }

    @Test
    fun sharedLinkReplacesOtherInputOnlyAfterAsking() {
        assertEquals(ShareArrival.FILL, shareArrival("", first))
        assertEquals(ShareArrival.KEEP, shareArrival("https://youtu.be/$first", first))
        assertEquals(ShareArrival.ASK, shareArrival("https://youtu.be/$second", first))
        assertEquals(ShareArrival.ASK, shareArrival("half typed", first))
    }

    @Test
    fun onlyTheNewestLookupIsAdmittedAndOnlyOnce() {
        val gate = LookupGate()
        var cancelled = 0
        val old = gate.start { cancelled++ }
        val current = gate.start { cancelled++ }
        assertEquals(1, cancelled)
        assertFalse(gate.admits(old))
        assertTrue(gate.admits(current))
        assertFalse(gate.admits(current))
        // A finished lookup has nothing left to cancel.
        gate.supersede()
        assertEquals(1, cancelled)
        val abandoned = gate.start { cancelled++ }
        gate.supersede()
        assertEquals(2, cancelled)
        assertFalse(gate.admits(abandoned))
    }

    @Test
    fun listingOfAReplacedEngineIsNotAdmitted() {
        val generation = EngineGeneration()
        val listed = generation.current()
        assertTrue(generation.admits(listed, changing = false))
        assertFalse(generation.admits(listed, changing = true))
        generation.advance()
        assertFalse(generation.admits(listed, changing = false))
        assertTrue(generation.admits(generation.current(), changing = false))
    }

    @Test
    fun unknownThemeFollowsTheSystem() {
        assertEquals(ThemeChoice.DARK, ThemeChoice.parse("DARK"))
        assertEquals(ThemeChoice.LIGHT, ThemeChoice.parse("LIGHT"))
        assertEquals(ThemeChoice.OLED, ThemeChoice.parse("OLED"))
        assertEquals(ThemeChoice.SYSTEM, ThemeChoice.parse(null))
        assertEquals(ThemeChoice.SYSTEM, ThemeChoice.parse("ULTRA"))
        assertEquals(ThemeChoice.SYSTEM, ThemeChoice.parse("oled"))
    }
}
