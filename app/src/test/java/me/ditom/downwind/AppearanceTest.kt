package me.ditom.downwind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The appearance preferences: defaults, unknown-safe parsing, and what a reset may touch. */
class AppearanceTest {
    private class Fake(
        private val strings: Map<String, String> = emptyMap(),
        private val flags: Map<String, Boolean> = emptyMap(),
    ) : PreferenceReader {
        override fun string(key: String) = strings[key]
        override fun flag(key: String, default: Boolean) = flags[key] ?: default
    }

    @Test
    fun anInstallationWithoutNewKeysGetsTheDefaults() {
        // An E30A preferences file holds only theme, profile, terminology, motion and tips.
        val appearance = Appearance.read(Fake(mapOf("theme" to "DARK", "profile" to "FULL")))
        assertEquals(Appearance(theme = ThemeChoice.DARK), appearance)
        assertEquals(AccentChoice.AERO_BLUE, appearance.accent)
        assertNull(appearance.customAccent)
        assertFalse(appearance.dynamicColor)
        assertTrue(appearance.gradients)
        assertEquals(TypographyChoice.DOWNWIND, appearance.typography)
        assertEquals(DensityChoice.BALANCED, appearance.density)
    }

    @Test
    fun unknownValuesFromAnotherVersionBecomeDefaults() {
        val appearance = Appearance.read(
            Fake(
                mapOf(
                    "theme" to "AMOLED_PLUS", "accent" to "MAGENTA", "accentCustom" to "red",
                    "typography" to "SERIF", "density" to "TINY",
                ),
            ),
        )
        assertEquals(Appearance(), appearance)
    }

    @Test
    fun storedChoicesAreRead() {
        val appearance = Appearance.read(
            Fake(
                mapOf(
                    "theme" to "OLED", "accent" to "CUSTOM", "accentCustom" to "#1a2B3c",
                    "typography" to "SYSTEM", "density" to "SPACIOUS",
                ),
                mapOf("dynamicColor" to true, "gradients" to false),
            ),
        )
        assertEquals(ThemeChoice.OLED, appearance.theme)
        assertEquals(AccentChoice.CUSTOM, appearance.accent)
        assertEquals(0xFF1A2B3C.toInt(), appearance.customAccent)
        assertTrue(appearance.dynamicColor)
        assertFalse(appearance.gradients)
        assertEquals(TypographyChoice.SYSTEM, appearance.typography)
        assertEquals(DensityChoice.SPACIOUS, appearance.density)
    }

    @Test
    fun theLaterChoicesAreReadAndDefaultToTheEarlierLook() {
        assertEquals(SystemDarkChoice.DARK, Appearance().systemDark)
        assertEquals(SurfaceChoice.NEUTRAL, Appearance().surface)
        assertEquals(ContrastChoice.STANDARD, Appearance().contrast)
        assertEquals(TextSizeChoice.FOLLOW_SYSTEM, Appearance().textSize)
        val stored = Appearance.read(
            Fake(mapOf("systemDark" to "OLED", "surfaceStyle" to "TINTED", "contrast" to "ENHANCED", "textSize" to "LARGER")),
        )
        assertEquals(SystemDarkChoice.OLED, stored.systemDark)
        assertEquals(SurfaceChoice.TINTED, stored.surface)
        assertEquals(ContrastChoice.ENHANCED, stored.contrast)
        assertEquals(TextSizeChoice.LARGER, stored.textSize)
    }

    @Test
    fun textSizeOnlyEverEnlargesAndStopsAtTheCeiling() {
        for (system in listOf(0.85f, 1f, 1.3f, 1.8f, 2f, 2.3f)) {
            assertEquals(system, appFontScale(system, TextSizeChoice.FOLLOW_SYSTEM), 0f)
            for (choice in TextSizeChoice.entries) assertTrue(appFontScale(system, choice) >= system)
        }
        assertEquals(1.15f, appFontScale(1f, TextSizeChoice.LARGER), 0.001f)
        assertEquals(1.3f, appFontScale(1f, TextSizeChoice.EXTRA_LARGE), 0.001f)
        assertEquals(MAX_FONT_SCALE, appFontScale(1.8f, TextSizeChoice.EXTRA_LARGE), 0f)
    }

    @Test
    fun aCustomColourIsKeptEvenWhileAnotherAccentIsSelected() {
        val appearance = Appearance.read(Fake(mapOf("accent" to "EMERALD", "accentCustom" to "#8B5CF6")))
        assertEquals(AccentChoice.EMERALD, appearance.accent)
        assertEquals(0xFF8B5CF6.toInt(), appearance.customAccent)
    }

    @Test
    fun resetRemovesOnlyAppearanceKeys() {
        val appearanceKeys = setOf(
            "theme", "accent", "accentCustom", "dynamicColor", "gradients", "typography", "density",
            "systemDark", "surfaceStyle", "contrast", "textSize",
        )
        assertEquals(appearanceKeys, Appearance.KEYS.toSet())
        // The profile, terminology, motion and tips are not appearance, and neither are later settings.
        val other = setOf("profile", "terminology", "motion", "tips", "haptics", "thumbnails")
        assertTrue(Appearance.KEYS.none { it in other })
    }

    @Test
    fun otherEnumsStillParseSafely() {
        assertEquals(ExperienceProfile.SIMPLE, ExperienceProfile.parse("SIMPLE"))
        assertNull(ExperienceProfile.parse("Simple"))
        assertEquals(AccentChoice.AERO_BLUE, AccentChoice.parse(null))
        assertEquals(DensityChoice.COMPACT, DensityChoice.parse("COMPACT"))
        assertEquals(TypographyChoice.SYSTEM, TypographyChoice.parse("SYSTEM"))
    }
}
