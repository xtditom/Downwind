package me.ditom.downwind

import me.ditom.downwind.ui.theme.ColorMath
import me.ditom.downwind.ui.theme.ENHANCED_HAIRLINE
import me.ditom.downwind.ui.theme.ENHANCED_MUTED
import me.ditom.downwind.ui.theme.ENHANCED_OUTLINE
import me.ditom.downwind.ui.theme.ThemeKind
import me.ditom.downwind.ui.theme.deriveAccent
import me.ditom.downwind.ui.theme.palette
import me.ditom.downwind.ui.theme.resolvePalette
import me.ditom.downwind.ui.theme.swatchSeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every accent on every theme, surface style and contrast keeps what has to be read readable. */
class SurfaceContrastTest {
    /** The presets, plus the extremes a custom or dynamic colour can be. */
    private val seeds = AccentChoice.entries.map { if (it == AccentChoice.MONOCHROME) null else it.swatchSeed(null) } +
        listOf(0xFFFFFF, 0x000000, 0xFFFF00, 0x0000FF, 0xFF0000, 0x00FF00).map { 0xFF000000.toInt() or it }

    private fun assertContrast(what: String, colour: Int, minimum: Double, vararg against: Int) {
        for (other in against) {
            val actual = ColorMath.contrast(colour, other)
            assertTrue("$what: $actual < $minimum", actual >= minimum)
        }
    }

    @Test
    fun everyCombinationKeepsItsContrast() {
        for (seed in seeds) for (kind in ThemeKind.entries) for (surface in SurfaceChoice.entries) {
            for (contrast in ContrastChoice.entries) {
                val p = resolvePalette(kind, surface, contrast, seed)
                val name = "${seed?.let(ColorMath::toHex)} $kind $surface $contrast"
                val surfaces = intArrayOf(p.background, p.surface, p.raised)
                val enhanced = contrast == ContrastChoice.ENHANCED
                assertContrast("$name text", p.text, ColorMath.TEXT_CONTRAST, *surfaces)
                assertContrast("$name muted", p.textMuted, if (enhanced) ENHANCED_MUTED else ColorMath.TEXT_CONTRAST, *surfaces)
                val outline = if (enhanced) ENHANCED_OUTLINE else ColorMath.COMPONENT_CONTRAST
                assertContrast("$name outline", p.outline, outline, *surfaces)
                if (enhanced) assertContrast("$name hairline", p.hairline, ENHANCED_HAIRLINE, p.background, p.surface)
                for (status in listOf(p.success, p.warning, p.error, p.info, p.unknown)) {
                    assertContrast("$name status", status, ColorMath.TEXT_CONTRAST, p.background, p.surface)
                }
                val accent = deriveAccent(seed, p)
                assertContrast("$name strong", accent.strong, ColorMath.TEXT_CONTRAST, *surfaces)
                assertContrast("$name onAccent", accent.onAccent, ColorMath.TEXT_CONTRAST, accent.accent, accent.gradientEnd)
                assertContrast("$name onSubtle", accent.onSubtle, ColorMath.TEXT_CONTRAST, accent.subtle)
                assertContrast("$name fill", accent.accent, ColorMath.COMPONENT_CONTRAST, p.background, p.surface)
            }
        }
    }

    @Test
    fun theDefaultsAreTheUntouchedThemeAndOledStaysBlack() {
        val seed = AccentChoice.AERO_BLUE.swatchSeed(null)
        for (kind in ThemeKind.entries) {
            assertEquals(palette(kind), resolvePalette(kind, SurfaceChoice.NEUTRAL, ContrastChoice.STANDARD, seed))
            // Without a hue there is nothing to tint with.
            assertEquals(palette(kind), resolvePalette(kind, SurfaceChoice.TINTED, ContrastChoice.STANDARD, null))
        }
        val oled = resolvePalette(ThemeKind.OLED, SurfaceChoice.TINTED, ContrastChoice.ENHANCED, seed)
        assertEquals(0xFF000000.toInt(), oled.background)
        assertEquals(0xFF000000.toInt(), oled.surface)
    }
}
