package me.ditom.downwind

import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.animates
import me.ditom.downwind.presentation.motionLevel
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.presentation.stripVisible
import me.ditom.downwind.presentation.travels
import me.ditom.downwind.ui.theme.MotionTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionSpecTest {
    @Test
    fun fullMotionKeepsTheDesignedDuration() {
        assertEquals(220, motionMillis(MotionTokens.NAVIGATION_INDICATOR, MotionLevel.FULL))
    }

    @Test
    fun reducedMotionIsShorterAndNeverZero() {
        assertEquals(132, motionMillis(220, MotionLevel.REDUCED))
        assertEquals(60, motionMillis(100, MotionLevel.REDUCED))
    }

    @Test
    fun noMotionIsInstant() {
        assertEquals(0, motionMillis(380, MotionLevel.NONE))
    }

    @Test
    fun onlyFullMotionTravels() {
        assertTrue(MotionLevel.FULL.travels)
        assertFalse(MotionLevel.REDUCED.travels)
        assertFalse(MotionLevel.NONE.travels)
        assertTrue(MotionLevel.REDUCED.animates)
        assertFalse(MotionLevel.NONE.animates)
    }

    @Test
    fun androidAnimationsOffOverridesAnyAppChoice() {
        MotionChoice.entries.forEach { assertEquals(MotionLevel.NONE, motionLevel(it, systemAnimations = false)) }
    }

    @Test
    fun everyDesignedDurationIsPositiveAndShortEnoughToFeelImmediate() {
        val all = listOf(
            MotionTokens.WELCOME_ENTRANCE, MotionTokens.PROFILE_SELECTION, MotionTokens.NAVIGATION_INDICATOR,
            MotionTokens.SCREEN_TRANSITION, MotionTokens.EXTRAS_SLIDE, MotionTokens.BUTTON_PRESS,
            MotionTokens.STATUS_CENTER, MotionTokens.METADATA_APPEAR, MotionTokens.FORMAT_SELECTION,
            MotionTokens.EXPANDABLE, MotionTokens.DOWNLOAD_CONFIRMATION, MotionTokens.TAB_INDICATOR,
            MotionTokens.DOWNLOAD_COMPLETION, MotionTokens.TIP_CROSSFADE, MotionTokens.THEME_TRANSITION,
        )
        all.forEach { assertTrue(it in 1..450) }
    }

    @Test
    fun theDownloadStripPointsAtTheQueueSoItHidesWhileTheQueueIsShown() {
        assertTrue(stripVisible(hasActive = true, destinationsShown = true, queueOnScreen = false))
        assertFalse(stripVisible(hasActive = true, destinationsShown = true, queueOnScreen = true))
        assertFalse(stripVisible(hasActive = true, destinationsShown = false, queueOnScreen = false))
        assertFalse(stripVisible(hasActive = false, destinationsShown = true, queueOnScreen = false))
    }
}
