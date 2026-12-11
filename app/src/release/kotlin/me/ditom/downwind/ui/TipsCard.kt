package me.ditom.downwind.ui

import androidx.activity.ComponentActivity
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import me.ditom.downwind.R
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.Tip
import me.ditom.downwind.presentation.tipsFor

private const val ROTATE_MILLIS = 8_000L

/**
 * One local tip at a time. It moves on by itself only while Home is in front, the user is not typing and has
 * not stepped through the tips by hand, and motion is allowed. Changes are not announced.
 */
@Composable
internal fun TipsCard(activity: ComponentActivity, interacting: Boolean, onHide: () -> Unit) {
    val experience = LocalExperience.current
    val tips = tipsFor(experience.profile)
    var index by rememberSaveable { mutableIntStateOf(0) }
    var manual by remember { mutableStateOf(false) }
    val shown = index.mod(tips.size)
    val rotating = !interacting && !manual && experience.motion != MotionLevel.NONE
    LaunchedEffect(rotating, tips.size) {
        if (!rotating) return@LaunchedEffect
        activity.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(ROTATE_MILLIS)
                index = (index + 1).mod(tips.size)
            }
        }
    }
    val step = { by: Int ->
        manual = true
        index = (shown + by).mod(tips.size)
    }
    ItemCard {
        SectionTitle(stringResource(R.string.tips_title))
        Crossfade(
            targetState = tips[shown],
            animationSpec = if (experience.motion == MotionLevel.FULL) tween(300) else snap(),
            label = "tip",
        ) { Text(stringResource(it.text)) }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onHide) { Text(stringResource(R.string.tips_hide)) }
            Spacer(Modifier.weight(1f))
            Hint(stringResource(R.string.tips_position, shown + 1, tips.size))
            IconButton(onClick = { step(-1) }) {
                Icon(painterResource(R.drawable.ic_expand), stringResource(R.string.tips_previous), Modifier.rotate(90f))
            }
            IconButton(onClick = { step(1) }) {
                Icon(painterResource(R.drawable.ic_expand), stringResource(R.string.tips_next), Modifier.rotate(-90f))
            }
        }
    }
}

private val Tip.text
    get() = when (this) {
        Tip.SHARE -> R.string.tip_share
        Tip.PASTE -> R.string.tip_paste
        Tip.CHECK_FIRST -> R.string.tip_check
        Tip.SAVED_IN -> R.string.tip_saved
        Tip.PROFILES -> R.string.tip_profiles
        Tip.MORE_OPTIONS -> R.string.tip_more_options
        Tip.ALTERNATIVES -> R.string.tip_alternatives
        Tip.TERMINOLOGY -> R.string.tip_terminology
        Tip.STREAM_DETAILS -> R.string.tip_streams
        Tip.QUEUE_CONTROLS -> R.string.tip_queue
        Tip.HISTORY -> R.string.tip_history
        Tip.ENGINE_UPDATES -> R.string.tip_engine
    }
