package me.ditom.downwind.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.ui.LocalExperience
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.LocalDownwindColors
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.theme.Radii

/**
 * The one interaction feedback of the app, in place of Material's ripple. It exists because the ripple paints its press,
 * hover and focus layers over the whole rectangle of whatever it is attached to, which ignores a row's, a segment's or the
 * dock's rounded shape, and because it paints a hover layer for a mouse pointer (and for any pointer a phone reports
 * as hovering after a touch). The rules, once, for every component:
 *
 * - **Press:** a soft layer of the content colour in the component's own [shape], faded in and out at the Motion
 *   setting's pace (instant under Off). This is the only feedback a pointer gives.
 * - **Hover:** nothing. Hover is read and ignored, so a mouse, a stylus or a vendor's "hover after touch" leaves no mark.
 * - **Focus:** a ring in the same [shape], only while the keyboard or a D-pad is driving. A touch never leaves one.
 * - **Selection** is not drawn here; it stays with the component (accent edge, mark, marker).
 *
 * Provided app-wide as `LocalIndication`, so Material buttons that clip themselves are covered with no shape (they draw
 * the layer over their own, already rounded, bounds). Hand-built rows, tiles and segments use [shapedClickable],
 * [shapedSelectable] and [shapedToggleable], which pass the shape on.
 *
 * @param shape the visible shape, or null where the component clips itself.
 * @param inset how far the visible shape sits inside the touch area (the dock's marker, a segment's marker).
 * @param ring the focus ring's colour where the content colour has no contrast (a filled accent button).
 */
internal data class Feedback(
    val shape: Shape? = null,
    val inset: Dp = 0.dp,
    val ring: Color = Color.Unspecified,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        FeedbackNode(interactionSource, shape, inset, ring)
}

private class FeedbackNode(
    private val source: InteractionSource,
    private val shape: Shape?,
    private val gap: Dp,
    private val ring: Color,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val pressed = Animatable(0f)
    private val held = mutableListOf<PressInteraction.Press>()
    private val focuses = mutableListOf<FocusInteraction.Focus>()
    private var focused by mutableStateOf(false)
    private var fade: Job? = null

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> { held += interaction; fadeTo(1f) }
                    is PressInteraction.Release -> { held -= interaction.press; if (held.isEmpty()) fadeTo(0f) }
                    is PressInteraction.Cancel -> { held -= interaction.press; if (held.isEmpty()) fadeTo(0f) }
                    is FocusInteraction.Focus -> { focuses += interaction; focused = true }
                    is FocusInteraction.Unfocus -> { focuses -= interaction.focus; focused = focuses.isNotEmpty() }
                    // Hover and drag are deliberately ignored: no layer is drawn for them.
                }
            }
        }
    }

    private fun fadeTo(target: Float) {
        fade?.cancel()
        fade = coroutineScope.launch {
            val motion = currentValueOf(LocalExperience).motion
            val millis = motionMillis(if (target > 0f) MotionTokens.BUTTON_PRESS else RELEASE_MILLIS, motion)
            if (millis == 0) pressed.snapTo(target) else pressed.animateTo(target, tween(millis))
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val strength = pressed.value
        val showRing = focused && currentValueOf(LocalInputModeManager).inputMode == InputMode.Keyboard
        if (strength <= 0f && !showRing) return
        val colors = currentValueOf(LocalDownwindColors)
        val content = currentValueOf(LocalContentColor)
        inset(gap.toPx()) {
            if (strength > 0f) {
                drawIn(shape, content, strength * (if (colors.enhanced) PRESS_ENHANCED else PRESS), Fill)
            }
            if (showRing) {
                val width = (Borders.focus + colors.selectionBoost).toPx()
                val colour = if (ring == Color.Unspecified) content else ring
                if (shape == null) {
                    // A component that clips itself: a stronger layer in its own shape, as a ring could not follow it.
                    drawIn(null, colour, FOCUS_LAYER, Fill)
                } else {
                    inset(width / 2f) { drawIn(shape, colour, 1f, Stroke(width)) }
                }
            }
        }
    }

    private fun DrawScope.drawIn(shape: Shape?, color: Color, alpha: Float, style: DrawStyle) {
        if (size.width <= 0f || size.height <= 0f) return
        if (shape == null) drawRect(color, alpha = alpha, style = style)
        else drawOutline(shape.createOutline(size, layoutDirection, this), color, alpha, style)
    }
}

/**
 * What is left of Material's ripple, for the Material parts that insist on drawing one (an icon button's circle): the
 * press and focus layers at their usual strength, no hover and no drag layer.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal val FeedbackRipple = RippleConfiguration(
    rippleAlpha = RippleAlpha(draggedAlpha = 0f, focusedAlpha = 0.10f, hoveredAlpha = 0f, pressedAlpha = 0.10f),
)

private const val RELEASE_MILLIS = 160
private const val PRESS = 0.10f
private const val PRESS_ENHANCED = 0.16f
private const val FOCUS_LAYER = 0.16f

/** The shapes components are built in, so a press and a focus ring can follow them. */
internal object ControlShapes {
    val small = RoundedCornerShape(Radii.small)
    val medium = RoundedCornerShape(Radii.medium)
    val large = RoundedCornerShape(Radii.large)
}

/** [clickable] whose press and focus feedback follow [shape], see [Feedback]. */
internal fun Modifier.shapedClickable(
    shape: Shape,
    inset: Dp = 0.dp,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    ring: Color = Color.Unspecified,
    onClick: () -> Unit,
): Modifier = clickable(
    interactionSource = null, indication = Feedback(shape, inset, ring),
    enabled = enabled, onClickLabel = onClickLabel, role = role, onClick = onClick,
)

/** [selectable] whose press and focus feedback follow [shape]. The selected look itself stays with the component. */
internal fun Modifier.shapedSelectable(
    selected: Boolean,
    shape: Shape,
    inset: Dp = 0.dp,
    enabled: Boolean = true,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier = selectable(
    selected = selected, interactionSource = null, indication = Feedback(shape, inset),
    enabled = enabled, role = role, onClick = onClick,
)

/** [toggleable] whose press and focus feedback follow [shape]. */
internal fun Modifier.shapedToggleable(
    value: Boolean,
    shape: Shape,
    enabled: Boolean = true,
    role: Role? = null,
    onValueChange: (Boolean) -> Unit,
): Modifier = toggleable(
    value = value, interactionSource = null, indication = Feedback(shape),
    enabled = enabled, role = role, onValueChange = onValueChange,
)
