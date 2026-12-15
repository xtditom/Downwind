package me.ditom.downwind

import androidx.compose.ui.unit.dp
import me.ditom.downwind.ui.theme.AERO_BLUE_SEED
import me.ditom.downwind.ui.theme.AccentSource
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.theme.Spacing
import me.ditom.downwind.ui.theme.ThemeKind
import me.ditom.downwind.ui.theme.resolveAccent
import me.ditom.downwind.ui.theme.resolveThemeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which colour wins, how a theme is chosen, and that density never shrinks a touch target. */
class AccentResolutionTest {
    private val custom = 0xFF112233.toInt()
    private val dynamic = 0xFF445566.toInt()

    @Test
    fun dynamicColourBeatsEveryChoiceWhenOnAndAvailable() {
        for (choice in AccentChoice.entries) {
            val seed = resolveAccent(choice, custom, dynamicEnabled = true, dynamicColor = dynamic)
            assertEquals(choice.name, dynamic, seed.color)
            assertEquals(AccentSource.DYNAMIC, seed.source)
        }
    }

    @Test
    fun dynamicColourOffOrUnavailableFallsThroughToTheChoice() {
        assertEquals(AccentSource.PRESET, resolveAccent(AccentChoice.CYAN, null, false, dynamic).source)
        // On, but this Android has no dynamic colour (no colour could be read).
        val unsupported = resolveAccent(AccentChoice.VIOLET, null, dynamicEnabled = true, dynamicColor = null)
        assertEquals(0xFF8B5CF6.toInt(), unsupported.color)
        assertEquals(AccentSource.PRESET, unsupported.source)
    }

    @Test
    fun customUsesTheStoredColourOrFallsBackToAeroBlue() {
        val chosen = resolveAccent(AccentChoice.CUSTOM, custom, false, null)
        assertEquals(custom, chosen.color)
        assertEquals(AccentSource.CUSTOM, chosen.source)
        val missing = resolveAccent(AccentChoice.CUSTOM, null, false, null)
        assertEquals(AERO_BLUE_SEED, missing.color)
        assertEquals(AccentSource.DEFAULT, missing.source)
    }

    @Test
    fun monochromeHasNoHue() {
        assertNull(resolveAccent(AccentChoice.MONOCHROME, custom, false, null).color)
    }

    @Test
    fun presetsUseTheApprovedSeeds() {
        assertEquals(0xFF2583F8.toInt(), resolveAccent(AccentChoice.AERO_BLUE, null, false, null).color)
        assertEquals(0xFF06B6D4.toInt(), resolveAccent(AccentChoice.CYAN, null, false, null).color)
        assertEquals(0xFF10B981.toInt(), resolveAccent(AccentChoice.EMERALD, null, false, null).color)
        assertEquals(0xFF8B5CF6.toInt(), resolveAccent(AccentChoice.VIOLET, null, false, null).color)
        assertEquals(0xFFF59E0B.toInt(), resolveAccent(AccentChoice.AMBER, null, false, null).color)
        assertEquals(0xFF84CC16.toInt(), resolveAccent(AccentChoice.LIME, null, false, null).color)
        assertEquals(0xFFEC4899.toInt(), resolveAccent(AccentChoice.ROSE, null, false, null).color)
    }

    @Test
    fun anExplicitThemeWinsAndSystemNeverMeansOled() {
        assertEquals(ThemeKind.OLED, resolveThemeKind(ThemeChoice.OLED, systemDark = false))
        assertEquals(ThemeKind.LIGHT, resolveThemeKind(ThemeChoice.LIGHT, systemDark = true))
        assertEquals(ThemeKind.DARK, resolveThemeKind(ThemeChoice.DARK, systemDark = false))
        assertEquals(ThemeKind.DARK, resolveThemeKind(ThemeChoice.SYSTEM, systemDark = true))
        assertEquals(ThemeKind.LIGHT, resolveThemeKind(ThemeChoice.SYSTEM, systemDark = false))
    }

    @Test
    fun theSystemThemeMayBeOledInTheDarkOnly() {
        assertEquals(ThemeKind.OLED, resolveThemeKind(ThemeChoice.SYSTEM, systemDark = true, SystemDarkChoice.OLED))
        assertEquals(ThemeKind.LIGHT, resolveThemeKind(ThemeChoice.SYSTEM, systemDark = false, SystemDarkChoice.OLED))
        assertEquals(ThemeKind.DARK, resolveThemeKind(ThemeChoice.DARK, systemDark = true, SystemDarkChoice.OLED))
    }

    @Test
    fun densityScalesGapsInWholeDpAndOrdersThem() {
        val compact = Spacing(DensityChoice.COMPACT)
        val balanced = Spacing(DensityChoice.BALANCED)
        val spacious = Spacing(DensityChoice.SPACIOUS)
        assertEquals(16.dp, balanced.l)
        assertTrue(compact.l < balanced.l && balanced.l < spacious.l)
        for (s in listOf(compact, balanced, spacious)) {
            for (v in listOf(s.xs, s.s, s.m, s.l, s.xl, s.xxl)) assertEquals(v.value, Math.rint(v.value.toDouble()).toFloat(), 0f)
            assertTrue(s.xs.value >= 3f)
        }
        // Touch targets are not a spacing token and do not scale.
        assertEquals(48.dp, MinTouchTarget)
    }
}
