package me.ditom.downwind.ui

import android.animation.ValueAnimator
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.Terminology
import me.ditom.downwind.presentation.Details
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.details
import me.ditom.downwind.presentation.motionLevel
import me.ditom.downwind.presentation.qualityStyle

/** How the screens present themselves: read from one place, so no screen decides on its own. */
internal data class Experience(
    val profile: ExperienceProfile,
    val terminology: Terminology,
    val motion: MotionLevel,
) {
    val details: Details get() = details(profile)
}

internal val LocalExperience = staticCompositionLocalOf {
    Experience(ExperienceProfile.SIMPLE, Terminology.FRIENDLY, MotionLevel.NONE)
}

@Composable
internal fun rememberExperience(activity: ComponentActivity, preferences: AppPreferences): Experience {
    // Android can turn animations off while the app is away, so this is read again on return.
    var animations by remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) animations = ValueAnimator.areAnimatorsEnabled()
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    val profile = preferences.profile ?: ExperienceProfile.SIMPLE
    val terminology = qualityStyle(profile, preferences.qualityPresentation)
    return Experience(profile, terminology, motionLevel(preferences.motion, animations))
}
