package me.ditom.downwind.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import me.ditom.downwind.presentation.animates
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.presentation.travels
import me.ditom.downwind.ui.LocalExperience

/**
 * Fades its content in when it first appears, with a small rise under full motion. The content is there at once and
 * is never delayed: only its opacity and position change, and not at all when motion is off.
 */
@Composable
internal fun Appear(token: Int, modifier: Modifier = Modifier, key: Any? = Unit, content: @Composable () -> Unit) {
    val motion = LocalExperience.current.motion
    var on by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) { on = true }
    val progress by animateFloatAsState(
        if (on || !motion.animates) 1f else 0f, tween(motionMillis(token, motion)), label = "appear",
    )
    Box(
        modifier.graphicsLayer {
            alpha = progress
            if (motion.travels) translationY = (1f - progress) * 8.dp.toPx()
        },
    ) { content() }
}
