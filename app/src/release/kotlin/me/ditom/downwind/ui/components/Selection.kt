package me.ditom.downwind.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.Radii

/**
 * The mark of a choice: a filled disc with a check when selected, an empty ring when not. The check is a shape, so the
 * state never relies on colour alone.
 */
@Composable
internal fun SelectionMark(selected: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val ring = Downwind.colors.outline
    Canvas(modifier.size(22.dp)) {
        if (selected) {
            drawCircle(scheme.primary)
            val check = Path().apply {
                moveTo(size.width * 0.28f, size.height * 0.52f)
                lineTo(size.width * 0.44f, size.height * 0.68f)
                lineTo(size.width * 0.74f, size.height * 0.34f)
            }
            drawPath(check, scheme.onPrimary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            drawCircle(ring, radius = size.minDimension / 2f - 1.dp.toPx(), center = Offset(size.width / 2f, size.height / 2f),
                style = Stroke(1.5.dp.toPx()))
        }
    }
}

/**
 * A row that can be chosen. Selected: a neutral lift and a thin accent edge, as in the dock. Not selected: the
 * surface and a hairline. Blue is only the edge and the mark.
 */
@Composable
internal fun Modifier.choiceRow(selected: Boolean): Modifier {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radii.medium)
    val colors = Downwind.colors
    val edge = if (selected) scheme.primary.copy(alpha = if (colors.enhanced) 1f else 0.55f) else colors.hairline
    val fill = if (selected) scheme.onSurface.copy(alpha = 0.08f) else Color.Transparent
    val width = if (selected) Borders.control + colors.selectionBoost else Borders.control
    return this.clip(shape).background(fill).border(width, edge, shape)
}
