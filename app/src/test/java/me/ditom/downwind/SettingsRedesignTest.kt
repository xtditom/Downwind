package me.ditom.downwind

import android.content.SharedPreferences
import androidx.compose.ui.unit.dp
import me.ditom.downwind.presentation.SettingsCategory
import me.ditom.downwind.presentation.DirectoryLine
import me.ditom.downwind.presentation.collapsesColourOptions
import me.ditom.downwind.presentation.directoryLines
import me.ditom.downwind.presentation.forProfile
import me.ditom.downwind.presentation.showsColourValue
import me.ditom.downwind.presentation.SettingsNav
import me.ditom.downwind.ui.theme.ColorMath
import me.ditom.downwind.ui.theme.Spacing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** In-memory SharedPreferences, enough for [AppPreferences]. */
internal class FakeStore(initial: Map<String, Any> = emptyMap()) : SharedPreferences {
    val values = initial.toMutableMap()
    override fun getAll() = values.toMap()
    // Like Android's own, a value of another type throws.
    override fun getString(key: String, default: String?) = values[key] as String? ?: default
    override fun getStringSet(key: String, default: MutableSet<String>?) = default
    override fun getInt(key: String, default: Int) = values[key] as Int? ?: default
    override fun getLong(key: String, default: Long) = values[key] as Long? ?: default
    override fun getFloat(key: String, default: Float) = values[key] as Float? ?: default
    override fun getBoolean(key: String, default: Boolean) = values[key] as Boolean? ?: default
    override fun contains(key: String) = key in values
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        private var wipe = false
        override fun putString(key: String, value: String?) = apply { pending[key] = value }
        override fun putStringSet(key: String, value: MutableSet<String>?) = apply { pending[key] = value }
        override fun putInt(key: String, value: Int) = apply { pending[key] = value }
        override fun putLong(key: String, value: Long) = apply { pending[key] = value }
        override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
        override fun remove(key: String) = apply { pending[key] = null }
        override fun clear() = apply { wipe = true }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            if (wipe) values.clear()
            pending.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }
        }
    }
}

class SettingsRedesignTest {
    private val everything = mapOf<String, Any>(
        "theme" to "OLED", "accent" to "VIOLET", "accentCustom" to "#8B5CF6", "dynamicColor" to true,
        "gradients" to false, "typography" to "SYSTEM", "density" to "SPACIOUS",
        "profile" to "FULL", "terminology" to "TECHNICAL", "motion" to "OFF",
        "tips" to false, "haptics" to false, "thumbnails" to false,
        // Something that is neither appearance nor experience, to prove it is left alone.
        "unrelated" to "kept",
    )

    @Test
    fun resetExperienceRestoresOnlyExperienceDefaultsAndKeepsSimpleChosen() {
        val store = FakeStore(everything)
        val preferences = AppPreferences(store)
        val appearance = preferences.appearance
        preferences.resetExperience()
        assertEquals(ExperienceProfile.SIMPLE, preferences.profile)
        assertEquals(QualityPresentation.AUTOMATIC, preferences.qualityPresentation)
        assertEquals(MotionChoice.SYSTEM, preferences.motion)
        assertTrue(preferences.tips && preferences.haptics && preferences.thumbnails)
        // Onboarding stays complete: the profile is stored, not removed.
        assertEquals("SIMPLE", store.values["profile"])
        // Nothing outside experience moved.
        assertEquals(appearance, preferences.appearance)
        assertEquals("OLED", store.values["theme"])
        assertEquals("#8B5CF6", store.values["accentCustom"])
        assertEquals("kept", store.values["unrelated"])
        // The stored file reads back as the same defaults.
        val reopened = AppPreferences(store)
        assertEquals(ExperienceProfile.SIMPLE, reopened.profile)
        assertTrue(reopened.tips && reopened.haptics && reopened.thumbnails)
        assertEquals(MotionChoice.SYSTEM, reopened.motion)
    }

    @Test
    fun resetAppearanceLeavesEveryExperiencePreference() {
        val store = FakeStore(everything)
        val preferences = AppPreferences(store)
        preferences.resetAppearance()
        assertEquals(Appearance(), preferences.appearance)
        assertEquals(ExperienceProfile.FULL, preferences.profile)
        assertEquals(QualityPresentation.NORMAL_TEXT, preferences.qualityPresentation)
        assertEquals(MotionChoice.OFF, preferences.motion)
        assertFalse(preferences.tips || preferences.haptics || preferences.thumbnails)
        assertEquals("kept", store.values["unrelated"])
        assertTrue(Appearance.KEYS.none { it in store.values })
    }

    @Test
    fun changingTheProfileKeepsEveryStoredPreference() {
        val store = FakeStore(everything)
        val preferences = AppPreferences(store)
        for (profile in ExperienceProfile.entries) preferences.profile = profile
        assertEquals(QualityPresentation.NORMAL_TEXT, preferences.qualityPresentation)
        assertEquals("TECHNICAL", store.values["terminology"])
        assertEquals("VIOLET", store.values["accent"])
        assertEquals(true, store.values["dynamicColor"])
        assertEquals(false, store.values["gradients"])
    }

    @Test
    fun theExperienceKeysAreDisjointFromAppearanceAndTheProfile() {
        assertTrue(AppPreferences.EXPERIENCE_KEYS.none { it in Appearance.KEYS || it == "profile" })
        val experience = setOf("quality_presentation", "terminology", "motion", "tips", "haptics", "thumbnails")
        val navigation = setOf("startScreen", "downloadsOpensOn", "afterAdd", "homeStrip", "navLabels", "lastScreen")
        assertEquals(experience + navigation, AppPreferences.EXPERIENCE_KEYS.toSet())
    }

    @Test
    fun densityGivesSettingsThreeDistinctRhythms() {
        val compact = Spacing(DensityChoice.COMPACT)
        val balanced = Spacing(DensityChoice.BALANCED)
        val spacious = Spacing(DensityChoice.SPACIOUS)
        assertEquals(listOf(12.dp, 16.dp, 20.dp), listOf(compact.page, balanced.page, spacious.page))
        assertEquals(listOf(12.dp, 20.dp, 28.dp), listOf(compact.group, balanced.group, spacious.group))
        assertEquals(listOf(0.dp, 4.dp, 8.dp), listOf(compact.rowExtra, balanced.rowExtra, spacious.rowExtra))
    }

    @Test
    fun backFromAPageOpenedInTheDirectoryReturnsThere() {
        val directory = SettingsNav().opened(null)
        val page = directory.enter(SettingsCategory.APPEARANCE)
        assertEquals(SettingsCategory.APPEARANCE, page.page)
        assertEquals(directory, page.back())
        // From the directory, Back leaves Settings.
        assertNull(directory.back())
    }

    @Test
    fun aPageOpenedFromExtrasOrTheStatusCenterLeavesSettingsOnBack() {
        for (category in SettingsCategory.entries) assertNull(SettingsNav().opened(category).back())
        // Opening again from outside discards a previous trip through the directory.
        val reopened = SettingsNav().enter(SettingsCategory.ENGINE).opened(SettingsCategory.ENGINE)
        assertNull(reopened.back())
    }

    @Test
    fun theHueRampIsSeamlessAndCoversTheSpectrum() {
        val ramp = ColorMath.hueRamp()
        assertEquals(7, ramp.size)
        assertEquals(ramp.first(), ramp.last())
        assertEquals(ColorMath.fromHsl(0f, 0.72f, 0.5f), ramp.first())
        assertEquals(6, ramp.distinct().size)
        // Every stop is as saturated as the slider's own colours.
        for (c in ramp) assertEquals(0.72f, ColorMath.toHsl(c).s, 0.02f)
    }

    @Test
    fun everySettingsCategoryIsListedOnce() {
        assertEquals(listOf("APPEARANCE", "PREFERENCES", "EXPERIENCE", "FILES", "ENGINE", "SUPPORT"), SettingsCategory.entries.map { it.name })
        // Engine and Support are reached through the directory, not from Extras.
        assertEquals(listOf("APPEARANCE", "PREFERENCES", "EXPERIENCE", "FILES"), SettingsCategory.entries.filter { it.inExtras }.map { it.name })
    }

    @Test
    fun simpleReadsOneDirectoryLineAndTheOthersTwo() {
        val simple = ExperienceProfile.SIMPLE
        assertEquals(listOf(DirectoryLine.SUMMARY), directoryLines(simple, SettingsCategory.APPEARANCE, false))
        assertEquals(listOf(DirectoryLine.DESCRIPTION), directoryLines(simple, SettingsCategory.EXPERIENCE, false))
        assertEquals(listOf(DirectoryLine.DESCRIPTION), directoryLines(simple, SettingsCategory.ENGINE, false))
        assertEquals(listOf(DirectoryLine.UPDATE_NOTICE), directoryLines(simple, SettingsCategory.ENGINE, true))
        // A found engine update changes the engine row only.
        assertEquals(listOf(DirectoryLine.SUMMARY), directoryLines(simple, SettingsCategory.APPEARANCE, true))
        for (profile in listOf(ExperienceProfile.ADVANCED, ExperienceProfile.FULL)) {
            for (category in SettingsCategory.entries) for (update in listOf(false, true)) {
                assertEquals(listOf(DirectoryLine.DESCRIPTION, DirectoryLine.SUMMARY), directoryLines(profile, category, update))
            }
        }
    }

    @Test
    fun theNamedControlRulesBelongToTheRightProfiles() {
        for (profile in ExperienceProfile.entries) {
            val simple = profile == ExperienceProfile.SIMPLE
            assertEquals(simple, collapsesColourOptions(profile))
            assertEquals(!simple, showsColourValue(profile))
        }
    }

    @Test
    fun profile_text_falls_back_to_the_previous_level() {
        assertEquals("s", forProfile(ExperienceProfile.SIMPLE, "s", "a", "f"))
        assertEquals("a", forProfile(ExperienceProfile.ADVANCED, "s", "a", "f"))
        assertEquals("f", forProfile(ExperienceProfile.FULL, "s", "a", "f"))
        assertEquals("a", forProfile(ExperienceProfile.FULL, "s", "a"))
        assertEquals("s", forProfile(ExperienceProfile.FULL, "s"))
    }
}
