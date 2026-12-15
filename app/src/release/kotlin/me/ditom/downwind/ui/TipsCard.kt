package me.ditom.downwind.ui

import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import me.ditom.downwind.R
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.Tip
import me.ditom.downwind.presentation.tipAt
import me.ditom.downwind.presentation.tipMayRotate
import me.ditom.downwind.presentation.tipsFor
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens

private const val ROTATE_MILLIS = 8_000L

/**
 * One quiet tip at the bottom of Home. It wraps, keeps the height of the longest tip so nothing moves when it changes,
 * and has no controls: whether tips show at all is a setting. It changes by itself only while [tipMayRotate] allows,
 * and is not announced. With a screen reader exploring, it does not change on its own.
 */
@Composable
internal fun HomeTip(
    activity: ComponentActivity, typing: Boolean, lookupActive: Boolean, listingShown: Boolean,
    modifier: Modifier = Modifier,
) {
    val experience = LocalExperience.current
    val spacing = Downwind.spacing
    val tips = tipsFor(experience.profile)
    // Only the saved-files tip has a placeholder: the folder the publisher writes to.
    val texts = tips.map { stringResource(it.text, MediaPublisher.FOLDER) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var pressed by remember { mutableStateOf(false) }
    val exploring = rememberTouchExploration()
    val shown = tipAt(tips, index)
    val rotating = tipMayRotate(
        typing, lookupActive, listingShown, resumed = true, pressed = pressed,
        motionOff = experience.motion == MotionLevel.NONE, touchExploration = exploring,
    )
    LaunchedEffect(rotating, tips.size) {
        if (!rotating) return@LaunchedEffect
        // Only while Home is in front; the loop is cancelled when the app stops and starts over when it is back.
        activity.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(ROTATE_MILLIS)
                index = (index + 1).mod(tips.size)
            }
        }
    }
    val bar = MaterialTheme.colorScheme.outlineVariant
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .pointerInput(Unit) { detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }) },
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Box(Modifier.width(2.dp).fillMaxHeight().background(bar))
        Box(Modifier.padding(vertical = spacing.xs)) {
            // The longest tip, invisible, fixes the height for all of them.
            Text(
                texts.maxBy { it.length }, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.alpha(0f).clearAndSetSemantics {},
            )
            Crossfade(
                targetState = shown,
                animationSpec = if (experience.motion == MotionLevel.NONE) snap() else tween(
                    me.ditom.downwind.presentation.motionMillis(MotionTokens.TIP_CROSSFADE, experience.motion),
                ),
                label = "tip",
            ) { tip ->
                // The outgoing side of a fade may belong to another profile's list, so it reads only its own tip.
                Text(stringResource(tip.text, MediaPublisher.FOLDER), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun rememberTouchExploration(): Boolean {
    val manager = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    var on by remember { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return on
}

private val Tip.text
    get() = when (this) {
        Tip.SHARE -> R.string.tip_share
        Tip.PASTE -> R.string.tip_paste
        Tip.CHECK_FIRST -> R.string.tip_check
        Tip.SAVED_IN -> R.string.tip_saved
        Tip.PROFILES -> R.string.tip_profiles
        Tip.ALL_FORMATS -> R.string.tip_all_formats
        Tip.TERMINOLOGY -> R.string.tip_terminology
        Tip.STREAM_DETAILS -> R.string.tip_streams
        Tip.QUEUE_CONTROLS -> R.string.tip_queue
        Tip.HISTORY -> R.string.tip_history
        Tip.ENGINE_UPDATES -> R.string.tip_engine
    }
