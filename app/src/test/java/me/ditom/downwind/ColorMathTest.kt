package me.ditom.downwind

import me.ditom.downwind.ui.theme.AccentRoles
import me.ditom.downwind.ui.theme.ColorMath
import me.ditom.downwind.ui.theme.Palette
import me.ditom.downwind.ui.theme.ThemeKind
import me.ditom.downwind.ui.theme.deriveAccent
import me.ditom.downwind.ui.theme.palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Colour maths and the contrast every theme and accent pair must keep. Values are provisional; the minimums are not. */
class ColorMathTest {
    private val presets = mapOf(
        "Aero Blue" to 0xFF2583F8.toInt(), "Cyan" to 0xFF06B6D4.toInt(), "Emerald" to 0xFF10B981.toInt(),
        "Violet" to 0xFF8B5CF6.toInt(), "Amber" to 0xFFF59E0B.toInt(),
    )
    private val extremes = mapOf(
        "yellow" to 0xFFFFFF00.toInt(), "black" to 0xFF000000.toInt(), "white" to 0xFFFFFFFF.toInt(),
        "pure red" to 0xFFFF0000.toInt(), "mid grey" to 0xFF777777.toInt(), "navy" to 0xFF000080.toInt(),
    )
    private val kinds = ThemeKind.entries.map { palette(it) }

    private fun surfaces(p: Palette) = listOf(p.background, p.surface, p.raised)

    @Test
    fun contrastRatiosMatchTheDefinition() {
        assertEquals(21.0, ColorMath.contrast(ColorMath.BLACK, ColorMath.WHITE), 0.001)
        assertEquals(1.0, ColorMath.contrast(0xFF123456.toInt(), 0xFF123456.toInt()), 0.001)
        assertEquals(ColorMath.contrast(ColorMath.WHITE, ColorMath.BLACK), ColorMath.contrast(ColorMath.BLACK, ColorMath.WHITE), 0.0)
    }

    @Test
    fun oledIsTrulyBlack() {
        assertEquals(0xFF000000.toInt(), palette(ThemeKind.OLED).background)
        assertNotEquals(0xFF000000.toInt(), palette(ThemeKind.DARK).background)
    }

    @Test
    fun textAndStatusColoursReadOnEverySurface() {
        for (p in kinds) for (s in surfaces(p)) {
            assertTrue("${p.kind} text", ColorMath.contrast(p.text, s) >= ColorMath.TEXT_CONTRAST)
            assertTrue("${p.kind} muted text", ColorMath.contrast(p.textMuted, s) >= ColorMath.TEXT_CONTRAST)
            for ((name, c) in mapOf("success" to p.success, "warning" to p.warning, "error" to p.error, "info" to p.info, "unknown" to p.unknown)) {
                assertTrue("${p.kind} $name on ${Integer.toHexString(s)}", ColorMath.contrast(c, s) >= ColorMath.TEXT_CONTRAST)
            }
            // A control's border must be visible; a hairline is decoration only.
            assertTrue("${p.kind} outline", ColorMath.contrast(p.outline, s) >= ColorMath.COMPONENT_CONTRAST)
        }
    }

    private fun checkRoles(label: String, seed: Int?, p: Palette, roles: AccentRoles) {
        for (s in surfaces(p)) {
            assertTrue("$label ${p.kind} strong on surface", ColorMath.contrast(roles.strong, s) >= ColorMath.TEXT_CONTRAST)
        }
        for (s in listOf(p.background, p.surface)) {
            assertTrue("$label ${p.kind} fill vs surface", ColorMath.contrast(roles.accent, s) >= ColorMath.COMPONENT_CONTRAST)
        }
        assertTrue("$label ${p.kind} label on fill", ColorMath.contrast(roles.onAccent, roles.accent) >= ColorMath.TEXT_CONTRAST)
        assertTrue("$label ${p.kind} label on gradient end", ColorMath.contrast(roles.onAccent, roles.gradientEnd) >= ColorMath.TEXT_CONTRAST)
        assertTrue("$label ${p.kind} selected content", ColorMath.contrast(roles.onSubtle, roles.subtle) >= ColorMath.TEXT_CONTRAST)
        if (seed != null) {
            // The accent stays recognisably the chosen hue family: only lightness is adjusted.
            val before = ColorMath.toHsl(seed)
            val after = ColorMath.toHsl(roles.accent)
            if (before.s > 0.2f && after.s > 0.2f) {
                val diff = Math.abs(before.h - after.h).let { if (it > 180) 360 - it else it }
                assertTrue("$label ${p.kind} hue drift $diff", diff < 6f)
            }
        }
    }

    @Test
    fun everyPresetKeepsItsContrastInEveryTheme() {
        for (p in kinds) for ((name, seed) in presets) checkRoles(name, seed, p, deriveAccent(seed, p))
    }

    @Test
    fun extremeCustomColoursAreAdjustedForReadability() {
        for (p in kinds) for ((name, seed) in extremes) checkRoles(name, seed, p, deriveAccent(seed, p))
    }

    @Test
    fun monochromeUsesTheThemesOwnInk() {
        for (p in kinds) {
            val roles = deriveAccent(null, p)
            checkRoles("monochrome", null, p, roles)
            assertEquals(p.text, roles.accent)
            assertEquals(roles.accent, roles.gradientEnd)
        }
    }

    @Test
    fun statusColoursDoNotDependOnTheAccent() {
        // The palette holds the status colours; the accent is derived separately and cannot alter them.
        val p = palette(ThemeKind.DARK)
        val before = listOf(p.success, p.warning, p.error, p.info, p.unknown)
        deriveAccent(0xFFF59E0B.toInt(), p)
        deriveAccent(0xFFFF0000.toInt(), p)
        assertEquals(before, listOf(p.success, p.warning, p.error, p.info, p.unknown))
    }

    @Test
    fun aeroBlueKeepsAWhiteLabelOnADeeperFill() {
        val light = deriveAccent(0xFF2583F8.toInt(), palette(ThemeKind.LIGHT))
        assertEquals(ColorMath.WHITE, light.onAccent)
        // The fill is deeper than the seed so that the white label reads, in both themes.
        assertTrue(ColorMath.luminance(light.accent) < ColorMath.luminance(0xFF2583F8.toInt()))
        assertEquals(ColorMath.WHITE, deriveAccent(0xFF2583F8.toInt(), palette(ThemeKind.DARK)).onAccent)
    }

    @Test
    fun lightHuesStayInTheirHueWithASofterFillAndABlackLabelOnDarkSurfaces() {
        val amber = 0xFFF59E0B.toInt()
        for (kind in listOf(ThemeKind.DARK, ThemeKind.OLED)) {
            val roles = deriveAccent(amber, palette(kind))
            // The fill is calmer than the seed (less saturated) but keeps the hue and the lightness.
            val seedHsl = ColorMath.toHsl(amber)
            val fillHsl = ColorMath.toHsl(roles.accent)
            assertTrue(fillHsl.s < seedHsl.s)
            assertTrue(kotlin.math.abs(fillHsl.h - seedHsl.h) < 3f)
            assertEquals(ColorMath.BLACK, roles.onAccent)
        }
        // On a light surface the same amber must first be deepened to stay visible as a fill (3:1).
        val light = deriveAccent(amber, palette(ThemeKind.LIGHT))
        assertTrue(ColorMath.luminance(light.accent) < ColorMath.luminance(amber))
    }

    @Test
    fun hexParsingIsStrict() {
        assertEquals(0xFF2583F8.toInt(), ColorMath.parseHex("#2583F8"))
        assertEquals(0xFF2583F8.toInt(), ColorMath.parseHex("2583f8"))
        assertEquals(0xFF2583F8.toInt(), ColorMath.parseHex("  #2583F8 "))
        assertNull(ColorMath.parseHex(null))
        assertNull(ColorMath.parseHex(""))
        assertNull(ColorMath.parseHex("#FFF"))
        assertNull(ColorMath.parseHex("#2583F8AA"))
        assertNull(ColorMath.parseHex("#GGGGGG"))
        assertNull(ColorMath.parseHex("-12345"))
        assertEquals("#2583F8", ColorMath.toHex(0xFF2583F8.toInt()))
    }

    @Test
    fun hslRoundTripsWithinRounding() {
        for (c in presets.values + extremes.values) {
            val hsl = ColorMath.toHsl(c)
            val back = ColorMath.fromHsl(hsl.h, hsl.s, hsl.l)
            assertTrue(Math.abs(ColorMath.red(c) - ColorMath.red(back)) <= 1)
            assertTrue(Math.abs(ColorMath.green(c) - ColorMath.green(back)) <= 1)
            assertTrue(Math.abs(ColorMath.blue(c) - ColorMath.blue(back)) <= 1)
        }
    }
}
