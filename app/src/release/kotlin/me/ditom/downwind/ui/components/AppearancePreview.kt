package me.ditom.downwind.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import me.ditom.downwind.presentation.animates
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.ui.LocalExperience
import me.ditom.downwind.ui.theme.MotionTokens
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.ditom.downwind.R
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.theme.Radii

/**
 * The Appearance preview as a workspace pane: a header (three window dots, a title and a chevron) that collapses it,
 * over an inset frame holding a small, inert Home built from the live theme, so the theme, accent, gradients, typeface
 * and density chosen above all show here at once. It is not a second app screen: it uses the real button and tokens but
 * nothing in it is clickable or focusable, and it is read out as one description. Only the header is interactive.
 */
@Composable
internal fun AppearancePreview(expanded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val colors = Downwind.colors
    val spacing = Downwind.spacing
    val motion = LocalExperience.current.motion
    val pane = RoundedCornerShape(Radii.large)
    val title = stringResource(R.string.settings_preview)
    val state = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    Column(
        modifier.fillMaxWidth().clip(pane).background(scheme.surfaceVariant)
            .border(Borders.hairline, colors.hairline, pane)
            .then(if (motion.animates) Modifier.animateContentSize(tween(motionMillis(MotionTokens.EXPANDABLE, motion))) else Modifier),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
                .toggleable(value = expanded, role = Role.Button, onValueChange = { onToggle() })
                .semantics { stateDescription = state }
                .padding(horizontal = spacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(3) { Box(Modifier.size(7.dp).clip(CircleShape).background(scheme.onSurfaceVariant.copy(alpha = 0.35f))) }
            }
            Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f).semantics { heading() })
            Icon(painterResource(R.drawable.ic_expand), null, Modifier.rotate(if (expanded) 180f else 0f))
        }
        if (expanded) PreviewFrame(Modifier.padding(start = spacing.s, end = spacing.s, bottom = spacing.s))
    }
}

/** The inset frame and the inert Home inside it. */
@Composable
private fun PreviewFrame(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val colors = Downwind.colors
    val spacing = Downwind.spacing
    val description = stringResource(R.string.preview_description)
    val frame = RoundedCornerShape(Radii.medium)
    Column(
        modifier.fillMaxWidth()
            // One description for the whole picture; its pieces are neither read out nor reachable by keyboard
            // (none of them is focusable to begin with).
            .clearAndSetSemantics { contentDescription = description }
            .clip(frame)
            .background(scheme.background)
            .border(Borders.hairline, colors.outline, frame)
            .padding(spacing.m),
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Text(
            stringResource(R.string.brand_wordmark), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        )
        val field = RoundedCornerShape(Radii.medium)
        Box(
            Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).clip(field).background(scheme.surface)
                .border(Borders.control, colors.outline, field).padding(horizontal = spacing.m),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                stringResource(R.string.home_link_label), style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
        }
        PrimaryButton(stringResource(R.string.home_check), onClick = {}, modifier = Modifier.fillMaxWidth(), decorative = true)
        Row(
            Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).clip(field).background(scheme.onSurface.copy(alpha = 0.10f))
                .border(Borders.control, scheme.primary.copy(alpha = 0.55f), field).padding(horizontal = spacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            CheckDisc()
            Text(
                stringResource(R.string.preview_format), style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
            )
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radii.dock)).background(scheme.surface)
                .border(Borders.hairline, colors.hairline, RoundedCornerShape(Radii.dock)).padding(spacing.xs),
        ) {
            listOf(R.string.nav_home, R.string.nav_downloads, R.string.nav_extras).forEachIndexed { index, name ->
                val on = index == 0
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(Radii.large))
                        .background(if (on) scheme.onSurface.copy(alpha = 0.10f) else scheme.surface)
                        .padding(vertical = spacing.s),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(name), style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        color = if (on) scheme.onSurface else scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** The filled mark of a selected row: a disc in the accent with a check, which does not rely on colour alone. */
@Composable
private fun CheckDisc() {
    val scheme = MaterialTheme.colorScheme
    Canvas(Modifier.size(20.dp)) {
        drawCircle(scheme.primary)
        val check = Path().apply {
            moveTo(size.width * 0.28f, size.height * 0.52f)
            lineTo(size.width * 0.44f, size.height * 0.68f)
            lineTo(size.width * 0.74f, size.height * 0.34f)
        }
        drawPath(check, scheme.onPrimary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
