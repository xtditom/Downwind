package me.ditom.downwind

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

internal enum class ThemeChoice {
    SYSTEM, LIGHT, DARK;

    companion object {
        /** A missing or unknown value follows the system. */
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

/** How much detail the screens show. Every profile has the same features. */
internal enum class ExperienceProfile {
    SIMPLE, ADVANCED, FULL;

    companion object {
        /** Null means not chosen yet, so the app asks once. */
        fun parse(value: String?) = entries.firstOrNull { it.name == value }
    }
}

/** Quality names for the Advanced and Full profiles. Simple always uses [FRIENDLY]. */
internal enum class Terminology {
    FRIENDLY, TECHNICAL;

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: FRIENDLY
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
    private var themeState by mutableStateOf(ThemeChoice.parse(stored.getString(THEME, null)))
    private var profileState by mutableStateOf(ExperienceProfile.parse(stored.getString(PROFILE, null)))
    private var terminologyState by mutableStateOf(Terminology.parse(stored.getString(TERMINOLOGY, null)))
    private var motionState by mutableStateOf(MotionChoice.parse(stored.getString(MOTION, null)))
    private var tipsState by mutableStateOf(stored.getBoolean(TIPS, true))

    var theme: ThemeChoice
        get() = themeState
        set(value) {
            themeState = value
            stored.edit { putString(THEME, value.name) }
        }

    /** Null until the user picks one on the welcome screen. */
    var profile: ExperienceProfile?
        get() = profileState
        set(value) {
            profileState = value
            stored.edit { if (value == null) remove(PROFILE) else putString(PROFILE, value.name) }
        }

    var terminology: Terminology
        get() = terminologyState
        set(value) {
            terminologyState = value
            stored.edit { putString(TERMINOLOGY, value.name) }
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

    companion object {
        const val FILE = "preferences"
        private const val THEME = "theme"
        private const val PROFILE = "profile"
        private const val TERMINOLOGY = "terminology"
        private const val MOTION = "motion"
        private const val TIPS = "tips"
        private var instance: AppPreferences? = null

        fun get(context: Context) = instance ?: AppPreferences(
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE),
        ).also { instance = it }
    }
}
