package me.ditom.downwind.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import me.ditom.downwind.presentation.animates
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.ui.LocalExperience
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens

/**
 * The Settings switch: a rounded-rectangle track and a square, rounded thumb instead of a round one. Off and on differ
 * by position, by colour and by a mark on the thumb (a dash, then a check), so colour is never the only cue. It only
 * draws; the row around it ([me.ditom.downwind.ui.FlowSwitchRow]) carries the switch semantics, the 48 dp target and the
 * haptic cue. The thumb slides in a short time that follows the motion setting, and is read at draw time, so the
 * animation does not recompose anything.
 */
@Composable
internal fun FlowSwitch(checked: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val motion = LocalExperience.current.motion
    val position = animateFloatAsState(
        if (checked) 1f else 0f,
        if (motion.animates) tween(motionMillis(MotionTokens.SWITCH, motion)) else snap(),
        label = "flowSwitch",
    )
    val scheme = MaterialTheme.colorScheme
    val outline = Downwind.colors.outline
    Canvas(modifier.size(TrackWidth, TrackHeight).alpha(if (enabled) 1f else 0.4f)) {
        val t = position.value
        val radius = CornerRadius(9.dp.toPx())
        val offTrack = scheme.onSurface.copy(alpha = 0.08f)
        drawRoundRect(lerp(offTrack, scheme.primary, t), size = size, cornerRadius = radius)
        drawRoundRect(
            lerp(outline, scheme.primary, t), size = size, cornerRadius = radius, style = Stroke(1.5.dp.toPx()),
        )
        val thumb = ThumbSize.toPx()
        val inset = (size.height - thumb) / 2f
        val left = inset + t * (size.width - thumb - 2 * inset)
        drawRoundRect(
            lerp(scheme.onSurfaceVariant, scheme.onPrimary, t), Offset(left, inset), Size(thumb, thumb), CornerRadius(6.dp.toPx()),
        )
        // A check once on, a dash while off: the mark fades from one to the other with the slide.
        val centre = Offset(left + thumb / 2f, size.height / 2f)
        val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (t < 0.5f) {
            val arm = thumb * 0.22f
            val path = Path().apply { moveTo(centre.x - arm, centre.y); lineTo(centre.x + arm, centre.y) }
            drawPath(path, scheme.surface.copy(alpha = 1f - t * 2f), style = stroke)
        } else {
            val check = Path().apply {
                moveTo(centre.x - thumb * 0.22f, centre.y + thumb * 0.02f)
                lineTo(centre.x - thumb * 0.05f, centre.y + thumb * 0.19f)
                lineTo(centre.x + thumb * 0.24f, centre.y - thumb * 0.16f)
            }
            drawPath(check, scheme.primary.copy(alpha = t * 2f - 1f), style = stroke)
        }
    }
}

private val TrackWidth = 52.dp
private val TrackHeight = 30.dp
private val ThumbSize = 22.dp
