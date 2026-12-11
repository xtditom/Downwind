package me.ditom.downwind

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.ViewModelProvider
import me.ditom.downwind.ui.theme.DownwindTheme
import me.ditom.downwind.ui.theme.ThemeKind
import me.ditom.downwind.ui.theme.palette
import me.ditom.downwind.ui.theme.resolveThemeKind

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val requests = ViewModelProvider(this)[LaunchRequests::class.java]
        // A recreated activity, and one reopened from Recents, still holds the intent that first started it.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            requests.offer(intent)
        }
        addOnNewIntentListener { requests.offer(it) }
        val preferences = AppPreferences.get(this)
        enableEdgeToEdge()
        setContent {
            val appearance = preferences.appearance
            val systemDark = isSystemInDarkTheme()
            val kind = resolveThemeKind(appearance.theme, systemDark)
            // The bar icons and the window behind the first frame follow the app's theme, which can differ from the system's.
            DisposableEffect(kind) {
                window.setBackgroundDrawable(ColorDrawable(palette(kind).background))
                val dark = kind != ThemeKind.LIGHT
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(
                        LIGHT_SCRIM, if (kind == ThemeKind.OLED) OLED_SCRIM else DARK_SCRIM,
                    ) { dark },
                )
                onDispose {}
            }
            DownwindTheme(appearance, systemDark) { DownwindContent(this) }
        }
    }

    private companion object {
        val LIGHT_SCRIM = Color.argb(0xe6, 0xff, 0xff, 0xff)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
        val OLED_SCRIM = Color.argb(0xe6, 0x00, 0x00, 0x00)
    }
}
