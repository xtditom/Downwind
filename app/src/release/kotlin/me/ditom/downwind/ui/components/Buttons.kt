package me.ditom.downwind.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.presentation.travels
import me.ditom.downwind.ui.LocalExperience
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.theme.Radii

/**
 * The main action of a screen. The fill is the accent, with a subtle second stop when gradient accents are on; the
 * label's contrast is checked against both stops. It presses in by 3% when motion allows.
 */
@Composable
internal fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** Real work is under way: the button keeps its colour, shows a spinner beside [busyText] and ignores taps. */
    busy: Boolean = false,
    busyText: String = text,
    /** A calmer neutral fill, for an action that is no longer the main one on the screen. */
    quiet: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = Downwind.spacing.xl, vertical = Downwind.spacing.m),
    /** A picture of the button (the appearance preview): not clickable, not focusable, no press effect. */
    decorative: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = Downwind.colors
    val motion = LocalExperience.current.motion
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && enabled && motion.travels) 0.97f else 1f,
        if (motion.travels) tween(motionMillis(MotionTokens.BUTTON_PRESS, motion)) else snap(),
        label = "press",
    )
    val shape = RoundedCornerShape(Radii.medium)
    val fill = when {
        !enabled && !busy -> Brush.linearGradient(listOf(scheme.surfaceVariant, scheme.surfaceVariant))
        quiet -> Brush.linearGradient(listOf(scheme.surfaceVariant, scheme.surfaceVariant))
        colors.gradients -> Brush.horizontalGradient(listOf(scheme.primary, colors.accentGradientEnd))
        else -> Brush.linearGradient(listOf(scheme.primary, scheme.primary))
    }
    Box(
        modifier.heightIn(min = MinTouchTarget)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(fill)
            .then(
                if (decorative) Modifier
                else Modifier.clickable(
                    source, Feedback(shape, ring = scheme.onPrimary.takeIf { !quiet && enabled } ?: Color.Unspecified),
                    enabled = enabled && !busy, role = Role.Button, onClick = onClick,
                ),
            )
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        val content = if (quiet) scheme.onSurface else if (enabled || busy) scheme.onPrimary else scheme.onSurfaceVariant
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s)) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = content, strokeWidth = 2.dp)
            Text(if (busy) busyText else text, style = MaterialTheme.typography.labelLarge, color = content)
        }
    }
}
