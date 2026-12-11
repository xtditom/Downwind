package me.ditom.downwind

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

internal enum class ThemeChoice(val label: String) {
    SYSTEM("Follow system"), LIGHT("Light"), DARK("Dark");

    companion object {
        /** A missing or unknown value follows the system. */
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

/**
 * The app's settings, observable from Compose. They live in `shared_prefs/preferences.xml`, the only file the
 * backup rules include, so nothing private may be stored here. Use from the main thread.
 */
internal class AppPreferences(private val stored: SharedPreferences) {
    private var themeState by mutableStateOf(ThemeChoice.parse(stored.getString(THEME, null)))

    var theme: ThemeChoice
        get() = themeState
        set(value) {
            themeState = value
            stored.edit { putString(THEME, value.name) }
        }

    companion object {
        const val FILE = "preferences"
        private const val THEME = "theme"
        private var instance: AppPreferences? = null

        fun get(context: Context) = instance ?: AppPreferences(
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE),
        ).also { instance = it }
    }
}
