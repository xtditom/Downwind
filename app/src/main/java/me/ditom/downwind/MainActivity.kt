package me.ditom.downwind

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.ViewModelProvider
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.DownwindTheme
import me.ditom.downwind.ui.theme.ThemeKind

class MainActivity : ComponentActivity() {
    /**
     * The app's text size is applied to the whole activity, so that sheets, dialogs and layout rules all see it. Nothing
     * is changed while it follows the system.
     */
    override fun attachBaseContext(newBase: Context) {
        val choice = AppPreferences.get(newBase).appearance.textSize
        if (choice == TextSizeChoice.FOLLOW_SYSTEM) return super.attachBaseContext(newBase)
        val scaled = Configuration().apply { fontScale = appFontScale(newBase.resources.configuration.fontScale, choice) }
        super.attachBaseContext(newBase.createConfigurationContext(scaled))
    }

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
        // Downwind's own animation clock, so that Normal motion can run while Android's animations are off.
        val motion = AppMotionScale(contentResolver) { preferences.motion }.also { it.follow(lifecycle) }
        setContent(window.decorView.createLifecycleAwareWindowRecomposer(motion, lifecycle)) {
            val appearance = preferences.appearance
            DownwindTheme(appearance, isSystemInDarkTheme()) {
                val kind = Downwind.colors.kind
                val background = MaterialTheme.colorScheme.background.toArgb()
                // The bar icons and the window behind the first frame follow the app's theme, which can differ from the system's.
                DisposableEffect(kind, background) {
                    window.setBackgroundDrawable(ColorDrawable(background))
                    val dark = kind != ThemeKind.LIGHT
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                        navigationBarStyle = SystemBarStyle.auto(
                            LIGHT_SCRIM, if (kind == ThemeKind.OLED) OLED_SCRIM else DARK_SCRIM,
                        ) { dark },
                    )
                    onDispose {}
                }
                DownwindContent(this)
            }
        }
    }

    private companion object {
        val LIGHT_SCRIM = Color.argb(0xe6, 0xff, 0xff, 0xff)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
        val OLED_SCRIM = Color.argb(0xe6, 0x00, 0x00, 0x00)
    }
}
