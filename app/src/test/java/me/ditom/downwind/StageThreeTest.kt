package me.ditom.downwind

import me.ditom.downwind.engine.AudioCodec
import me.ditom.downwind.engine.VideoCodec
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeThumbnails
import me.ditom.downwind.engine.cleanChannel
import me.ditom.downwind.presentation.SizeKind
import me.ditom.downwind.presentation.sizeKind
import me.ditom.downwind.presentation.tipMayRotate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TipRotationTest {
    private fun may(
        typing: Boolean = false, lookup: Boolean = false, listing: Boolean = false, resumed: Boolean = true,
        pressed: Boolean = false, motionOff: Boolean = false, exploring: Boolean = false,
    ) = tipMayRotate(typing, lookup, listing, resumed, pressed, motionOff, exploring)

    @Test
    fun movesOnWhenNothingIsHappening() = assertTrue(may())

    @Test
    fun everyPauseConditionStopsIt() {
        assertFalse(may(typing = true))
        assertFalse(may(lookup = true))
        assertFalse(may(listing = true))
        assertFalse(may(resumed = false))
        assertFalse(may(pressed = true))
        assertFalse(may(motionOff = true))
        assertFalse(may(exploring = true))
    }
}

class SizeKindTest {
    private val merged = YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.H264, 1080, 30, bytes = 145_000_000)

    @Test
    fun aMergedFileIsAboutNeverExact() = assertEquals(SizeKind.ABOUT, sizeKind(merged))

    @Test
    fun audioIsRewrappedSoItIsAboutToo() = assertEquals(SizeKind.ABOUT, sizeKind(YouTubeFormat(AudioCodec.OPUS, bytes = 3_000_000)))

    @Test
    fun noSizeIsNeverShownAsANumber() {
        assertEquals(SizeKind.UNKNOWN, sizeKind(merged.copy(bytes = 0)))
        assertEquals(SizeKind.UNKNOWN, sizeKind(merged.copy(bytes = -1)))
    }
}

class ChannelNameTest {
    @Test
    fun plainNamesPass() = assertEquals("jawed", cleanChannel("jawed"))

    @Test
    fun missingOrBlankIsNull() {
        assertNull(cleanChannel(null))
        assertNull(cleanChannel(""))
        assertNull(cleanChannel("  \n\t "))
    }

    @Test
    fun controlAndDirectionCharactersBecomeSpacesAndWhitespaceCollapses() {
        assertEquals("a b c", cleanChannel("a\u0000b\u202Ec\n"))
        assertEquals("a b", cleanChannel("a \u200B  b"))
    }

    @Test
    fun longNamesAreCutAtOneHundredCharacters() = assertEquals(100, cleanChannel("x".repeat(500))!!.length)
}

class ThumbnailAddressTest {
    @Test
    fun onlyAnExactVideoIdMakesAnAddress() {
        val source = YouTubeThumbnails.forVideo("jNQXAC9IVRw")
        assertNotNull(source)
        assertEquals("https://i.ytimg.com/vi/jNQXAC9IVRw/mqdefault.jpg", source!!.url)
        assertNull(YouTubeThumbnails.forVideo("short"))
        assertNull(YouTubeThumbnails.forVideo("jNQXAC9IVRw/../x"))
        assertNull(YouTubeThumbnails.forVideo(null))
    }

    @Test
    fun thumbnailAndHapticSettingsAreNotAppearanceSettings() {
        // Reset appearance must leave them alone.
        assertFalse("thumbnails" in Appearance.KEYS)
        assertFalse("haptics" in Appearance.KEYS)
    }
}
