package me.ditom.downwind.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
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
    contentPadding: PaddingValues = PaddingValues(horizontal = Downwind.spacing.xl, vertical = Downwind.spacing.m),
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
        !enabled -> Brush.linearGradient(listOf(scheme.surfaceVariant, scheme.surfaceVariant))
        colors.gradients -> Brush.horizontalGradient(listOf(scheme.primary, colors.accentGradientEnd))
        else -> Brush.linearGradient(listOf(scheme.primary, scheme.primary))
    }
    Box(
        modifier.heightIn(min = MinTouchTarget)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(fill)
            .clickable(source, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant,
        )
    }
}
