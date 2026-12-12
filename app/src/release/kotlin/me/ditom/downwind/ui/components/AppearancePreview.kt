package me.ditom.downwind.ui.components

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.focus.focusProperties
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
 * A small, inert Home built from the live theme, so every appearance choice shows here as it is made. It is hidden
 * from accessibility services except for one description, and nothing in it does anything.
 */
@Composable
internal fun AppearancePreview(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val colors = Downwind.colors
    val spacing = Downwind.spacing
    val description = stringResource(R.string.preview_description)
    val frame = RoundedCornerShape(Radii.large)
    Column(
        modifier.fillMaxWidth()
            // One description for the whole picture; its pieces are neither read out nor reachable by keyboard.
            .clearAndSetSemantics { contentDescription = description }
            .focusProperties { canFocus = false }
            .clip(frame)
            .background(scheme.background)
            .border(Borders.hairline, colors.hairline, frame)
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
        PrimaryButton(stringResource(R.string.home_check), onClick = {}, modifier = Modifier.fillMaxWidth())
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
