package me.ditom.downwind.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.animates
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.presentation.travels
import me.ditom.downwind.ui.LocalExperience
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.theme.Radii

/**
 * One choice among a few short options, with a selection marker that slides to the new option. Under reduced motion
 * the marker fades instead; with motion off it changes at once. The selected option is also the bolder label, so
 * colour is not the only cue. A null [selected] marks nothing, for a state none of the options stands for.
 */
@Composable
internal fun <T> SegmentedControl(
    options: List<T>,
    selected: T?,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    /** An optional small icon before the label. It repeats the label, so it is not described. */
    icon: ((T) -> Int)? = null,
) {
    val motion = LocalExperience.current.motion
    val haptics = LocalHaptics.current
    val scheme = MaterialTheme.colorScheme
    val colors = Downwind.colors
    val shape = RoundedCornerShape(Radii.medium)
    val millis = motionMillis(MotionTokens.TAB_INDICATOR, motion)
    val marked = options.indexOf(selected) >= 0
    val slide = animateFloatAsState(
        options.indexOf(selected).coerceAtLeast(0).toFloat(),
        if (motion.travels) tween(millis, easing = FastOutSlowInEasing) else snap(),
        label = "segment",
    )
    val fades = options.map {
        animateFloatAsState(
            if (it == selected) 1f else 0f,
            if (motion == MotionLevel.REDUCED && motion.animates) tween(millis) else snap(),
            label = "segmentFade",
        )
    }
    val inset = 3.dp
    // A segment's press and focus follow the marker: the same inset and the frame's corner less that inset.
    val markerShape = RoundedCornerShape(Radii.medium - inset)
    fun DrawScope.marker(topLeft: Offset, box: Size, alpha: Float) {
        val corner = CornerRadius((Radii.medium - inset).toPx())
        // A neutral lift with a hairline of the accent: the accent marks the choice without filling it.
        drawRoundRect(scheme.onSurface.copy(alpha = 0.10f), topLeft, box, corner, alpha = alpha)
        val edge = scheme.primary.copy(alpha = if (colors.enhanced) 1f else 0.55f)
        drawRoundRect(edge, topLeft, box, corner, style = Stroke((1.dp + colors.selectionBoost).toPx()), alpha = alpha)
    }
    fun Modifier.frame() = this.fillMaxWidth().clip(shape).background(scheme.surfaceVariant)
        .border(Borders.hairline, colors.hairline, shape)
    // At large font sizes the options no longer fit side by side without breaking words, so they stack.
    if (LocalDensity.current.fontScale >= STACK_FROM_FONT_SCALE) {
        Column(modifier.frame().selectableGroup()) {
            options.forEach { option ->
                val on = option == selected
                Box(
                    Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
                        .drawBehind {
                            val pad = inset.toPx()
                            if (on) marker(Offset(pad, pad), Size(size.width - 2 * pad, size.height - 2 * pad), 1f)
                        }
                        .shapedSelectable(on, markerShape, inset, role = Role.RadioButton) {
                            if (!on) haptics.tick()
                            onSelect(option)
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    OptionLabel(
                        label(option), icon?.invoke(option),
                        if (on) scheme.onSurface else scheme.onSurfaceVariant, TextAlign.Start,
                    )
                }
            }
        }
        return
    }
    Row(
        modifier.frame()
            .drawBehind {
                val pad = inset.toPx()
                val width = size.width / options.size
                val box = Size(width - 2 * pad, size.height - 2 * pad)
                if (!marked) Unit
                else if (motion.travels) marker(Offset(slide.value * width + pad, pad), box, 1f)
                else fades.forEachIndexed { index, fade ->
                    if (fade.value > 0f) marker(Offset(index * width + pad, pad), box, fade.value)
                }
            }
            .selectableGroup(),
    ) {
        options.forEach { option ->
            val on = option == selected
            Box(
                Modifier.weight(1f).heightIn(min = MinTouchTarget)
                    .shapedSelectable(on, markerShape, inset, role = Role.RadioButton) {
                        if (!on) haptics.tick()
                        onSelect(option)
                    }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                OptionLabel(
                    label(option), icon?.invoke(option),
                    if (on) scheme.onSurface else scheme.onSurfaceVariant, TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun OptionLabel(text: String, icon: Int?, color: Color, align: TextAlign) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(16.dp), tint = color)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = color, textAlign = align, maxLines = 2)
    }
}

private const val STACK_FROM_FONT_SCALE = 1.5f
