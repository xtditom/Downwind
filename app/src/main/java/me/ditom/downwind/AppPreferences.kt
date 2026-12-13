package me.ditom.downwind

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import me.ditom.downwind.ui.theme.ColorMath

/** How much detail the screens show. Every profile has the same features. */
internal enum class ExperienceProfile {
    SIMPLE, ADVANCED, FULL;

    companion object {
        /** Null means not chosen yet, so the app asks once. */
        fun parse(value: String?) = entries.firstOrNull { it.name == value }
    }
}

/** How a quality is named once the preference and the profile are resolved: friendly badges or plain text. */
internal enum class Terminology { FRIENDLY, TECHNICAL }

/** What the user asked for under Quality presentation. */
internal enum class QualityPresentation {
    AUTOMATIC, FRIENDLY_BADGES, NORMAL_TEXT;

    companion object {
        /**
         * The stored choice, or, where there is none, what the earlier Quality names setting meant ([legacy]):
         * friendly names were badges, technical names normal text. Never chosen, or unreadable, is Automatic.
         */
        fun parse(value: String?, legacy: String?) = entries.firstOrNull { it.name == value } ?: when (legacy) {
            Terminology.FRIENDLY.name -> FRIENDLY_BADGES
            Terminology.TECHNICAL.name -> NORMAL_TEXT
            else -> AUTOMATIC
        }
    }
}

/** What the user asked for. The system's own animation setting still applies on top. */
internal enum class MotionChoice {
    SYSTEM, REDUCED, OFF;

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

/**
 * The app's settings, observable from Compose. They live in `shared_prefs/preferences.xml`, the only file the
 * backup rules include, so nothing private may be stored here. Use from the main thread.
 */
internal class AppPreferences(private val stored: SharedPreferences) {
    private var appearanceState by mutableStateOf(Appearance.read(Reader(stored)))
    private var profileState by mutableStateOf(ExperienceProfile.parse(stored.getString(PROFILE, null)))
    private var presentationState by mutableStateOf(
        Reader(stored).let { QualityPresentation.parse(it.string(PRESENTATION), it.string(LEGACY_TERMINOLOGY)) },
    )
    private var motionState by mutableStateOf(MotionChoice.parse(stored.getString(MOTION, null)))
    private var tipsState by mutableStateOf(stored.getBoolean(TIPS, true))
    private var hapticsState by mutableStateOf(readFlag(HAPTICS, true))
    private var thumbnailsState by mutableStateOf(readFlag(THUMBNAILS, true))

    /** Theme, accent, typography and density. Change it with [changeAppearance]; [resetAppearance] restores defaults. */
    val appearance: Appearance get() = appearanceState

    fun changeAppearance(change: (Appearance) -> Appearance) {
        val old = appearanceState
        val new = change(old)
        if (new == old) return
        appearanceState = new
        stored.edit {
            if (new.theme != old.theme) putString(Appearance.THEME, new.theme.name)
            if (new.accent != old.accent) putString(Appearance.ACCENT, new.accent.name)
            if (new.customAccent != old.customAccent) {
                val custom = new.customAccent
                if (custom == null) remove(Appearance.ACCENT_CUSTOM) else putString(Appearance.ACCENT_CUSTOM, ColorMath.toHex(custom))
            }
            if (new.dynamicColor != old.dynamicColor) putBoolean(Appearance.DYNAMIC_COLOR, new.dynamicColor)
            if (new.gradients != old.gradients) putBoolean(Appearance.GRADIENTS, new.gradients)
            if (new.typography != old.typography) putString(Appearance.TYPOGRAPHY, new.typography.name)
            if (new.density != old.density) putString(Appearance.DENSITY, new.density.name)
        }
    }

    /** Removes only the appearance keys. The profile, quality presentation, motion, tips, queue and history are untouched. */
    fun resetAppearance() {
        appearanceState = Appearance()
        stored.edit { Appearance.KEYS.forEach { remove(it) } }
    }

    /**
     * Restores the experience defaults: Simple (the recommended profile, so onboarding stays complete), Automatic presentation,
     * system motion, haptics, tips and thumbnails on. Only these keys change; appearance, queue, history and the
     * engine are untouched.
     */
    fun resetExperience() {
        profileState = ExperienceProfile.SIMPLE
        presentationState = QualityPresentation.AUTOMATIC
        motionState = MotionChoice.SYSTEM
        tipsState = true
        hapticsState = true
        thumbnailsState = true
        stored.edit {
            putString(PROFILE, ExperienceProfile.SIMPLE.name)
            EXPERIENCE_KEYS.forEach { remove(it) }
        }
    }

    var theme: ThemeChoice
        get() = appearanceState.theme
        set(value) = changeAppearance { it.copy(theme = value) }

    /** Null until the user picks one on the welcome screen. */
    var profile: ExperienceProfile?
        get() = profileState
        set(value) {
            profileState = value
            stored.edit { if (value == null) remove(PROFILE) else putString(PROFILE, value.name) }
        }

    /** Reading migrates the earlier setting without writing; the first choice made here replaces it. */
    var qualityPresentation: QualityPresentation
        get() = presentationState
        set(value) {
            presentationState = value
            stored.edit {
                putString(PRESENTATION, value.name)
                remove(LEGACY_TERMINOLOGY)
            }
        }

    var motion: MotionChoice
        get() = motionState
        set(value) {
            motionState = value
            stored.edit { putString(MOTION, value.name) }
        }

    var tips: Boolean
        get() = tipsState
        set(value) {
            tipsState = value
            stored.edit { putBoolean(TIPS, value) }
        }

    /** Haptic feedback. Android's own touch-feedback setting still decides whether the phone vibrates. */
    var haptics: Boolean
        get() = hapticsState
        set(value) {
            hapticsState = value
            stored.edit { putBoolean(HAPTICS, value) }
        }

    /**
     * Show each video's picture, fetched from YouTube's image server. On by default, in every profile. It is an
     * experience setting, so Reset appearance leaves it alone.
     */
    var thumbnails: Boolean
        get() = thumbnailsState
        set(value) {
            thumbnailsState = value
            stored.edit { putBoolean(THUMBNAILS, value) }
        }

    private fun readFlag(key: String, default: Boolean) = Reader(stored).flag(key, default)

    private class Reader(private val stored: SharedPreferences) : PreferenceReader {
        override fun string(key: String) = try {
            stored.getString(key, null)
        } catch (_: ClassCastException) {
            null
        }

        override fun flag(key: String, default: Boolean) = try {
            stored.getBoolean(key, default)
        } catch (_: ClassCastException) {
            default
        }
    }

    companion object {
        const val FILE = "preferences"
        private const val PROFILE = "profile"
        private const val PRESENTATION = "quality_presentation"
        /** The earlier Quality names setting, only read to migrate it. */
        private const val LEGACY_TERMINOLOGY = "terminology"
        private const val MOTION = "motion"
        private const val TIPS = "tips"
        private const val HAPTICS = "haptics"
        private const val THUMBNAILS = "thumbnails"
        /** What **Reset experience** removes (each returns to its default); the profile is rewritten as Simple instead. */
        val EXPERIENCE_KEYS = listOf(PRESENTATION, LEGACY_TERMINOLOGY, MOTION, TIPS, HAPTICS, THUMBNAILS)
        private var instance: AppPreferences? = null

        fun get(context: Context) = instance ?: AppPreferences(
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE),
        ).also { instance = it }
    }
}
