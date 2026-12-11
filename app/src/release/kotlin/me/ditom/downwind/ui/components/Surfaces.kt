package me.ditom.downwind.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.Elevations
import me.ditom.downwind.ui.theme.ThemeKind

/**
 * A translucent floating surface (pass `clipped = false` for a large panel that animates, see the comment in the body): the theme's surface at [opacity] (92% by default), a hairline edge and a static sheen of at most
 * 4% along the top. It is alpha only, no blur and no shader, so it costs nothing to draw. OLED is solid.
 */
@Composable
internal fun Modifier.frosted(
    shape: Shape,
    shadowed: Boolean = true,
    opacity: Float = 0.92f,
    clipped: Boolean = true,
): Modifier {
    val kind = Downwind.colors.kind
    val scheme = MaterialTheme.colorScheme
    val fill = if (kind == ThemeKind.OLED) scheme.surfaceVariant else scheme.surface.copy(alpha = opacity)
    val edge = if (kind == ThemeKind.LIGHT) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.10f)
    val sheen = if (kind == ThemeKind.OLED) Color.Transparent else Color.White.copy(alpha = 0.04f)
    return this
        .then(if (shadowed) Modifier.shadow(Elevations.floating, shape, clip = false) else Modifier)
        // A tall, scrolling panel that animates in must not be clipped: a rounded clip made each of its frames cost about
        // 20 ms on the Infinix. Its content sits inside the corner radius, so the fill and the sheen follow the shape instead.
        .then(if (clipped) Modifier.clip(shape) else Modifier)
        .background(fill, shape)
        .drawBehind {
            val brush = Brush.verticalGradient(listOf(sheen, Color.Transparent), startY = 0f, endY = size.height * 0.4f)
            if (clipped) {
                drawRect(brush)
            } else {
                when (val outline = shape.createOutline(size, layoutDirection, this)) {
                    is Outline.Rectangle -> drawRect(brush, outline.rect.topLeft, outline.rect.size)
                    is Outline.Rounded -> drawPath(Path().apply { addRoundRect(outline.roundRect) }, brush)
                    is Outline.Generic -> drawPath(outline.path, brush)
                }
            }
        }
        .border(Borders.hairline, edge, shape)
}

/** A flat card: the surface colour, a hairline edge, no shadow. */
@Composable
internal fun Modifier.hairlineCard(shape: Shape): Modifier =
    this.clip(shape)
        .background(MaterialTheme.colorScheme.surface)
        .border(Borders.hairline, Downwind.colors.hairline, shape)
