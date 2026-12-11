package me.ditom.downwind.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Short haptic cues for selection, switches and confirmation. They go through the view's own haptic feedback, so
 * Android's touch-feedback setting still decides whether anything is felt, and no permission is needed. The app's
 * haptics switch is separate from the motion setting: turning animations off leaves haptics as they were.
 */
internal class Haptics(private val feedback: HapticFeedback?, private val enabled: Boolean) {
    fun tick() = perform(HapticFeedbackType.SegmentTick)

    fun toggle(on: Boolean) = perform(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)

    fun confirm() = perform(HapticFeedbackType.Confirm)

    private fun perform(type: HapticFeedbackType) {
        if (enabled) feedback?.performHapticFeedback(type)
    }
}

internal val LocalHaptics = staticCompositionLocalOf { Haptics(null, false) }

@Composable
internal fun rememberHaptics(enabled: Boolean): Haptics {
    val feedback = LocalHapticFeedback.current
    return remember(feedback, enabled) { Haptics(feedback, enabled) }
}
