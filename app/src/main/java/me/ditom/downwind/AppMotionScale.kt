package me.ditom.downwind

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import me.ditom.downwind.presentation.motionScale

/**
 * The duration scale of every Compose animation in the window, sheets and dialogs included. It is Android's own scale,
 * followed as it changes, except while [chosen] is Normal. Android's setting is only read.
 */
internal class AppMotionScale(
    private val resolver: ContentResolver,
    private val chosen: () -> MotionChoice,
) : MotionDurationScale {
    private var system by mutableFloatStateOf(read())

    override val scaleFactor: Float get() = motionScale(chosen(), system)

    fun follow(lifecycle: Lifecycle) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                system = read()
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) = resolver.unregisterContentObserver(observer)
        })
    }

    private fun read() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
}
