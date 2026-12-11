package me.ditom.downwind.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.Elevations
import me.ditom.downwind.ui.theme.ThemeKind

/**
 * A translucent floating surface: the theme's surface at [opacity] (92% by default), a hairline edge and a static sheen of at most
 * 4% along the top. It is alpha only, no blur and no shader, so it costs nothing to draw. OLED is solid.
 */
@Composable
internal fun Modifier.frosted(shape: Shape, shadowed: Boolean = true, opacity: Float = 0.92f): Modifier {
    val kind = Downwind.colors.kind
    val scheme = MaterialTheme.colorScheme
    val fill = if (kind == ThemeKind.OLED) scheme.surfaceVariant else scheme.surface.copy(alpha = opacity)
    val edge = if (kind == ThemeKind.LIGHT) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.10f)
    val sheen = if (kind == ThemeKind.OLED) Color.Transparent else Color.White.copy(alpha = 0.04f)
    return this
        .then(if (shadowed) Modifier.shadow(Elevations.floating, shape, clip = false) else Modifier)
        .clip(shape)
        .background(fill)
        .drawBehind {
            drawRect(
                Brush.verticalGradient(listOf(sheen, Color.Transparent), startY = 0f, endY = size.height * 0.4f),
                topLeft = Offset.Zero,
            )
        }
        .border(Borders.hairline, edge, shape)
}

/** A flat card: the surface colour, a hairline edge, no shadow. */
@Composable
internal fun Modifier.hairlineCard(shape: Shape): Modifier =
    this.clip(shape)
        .background(MaterialTheme.colorScheme.surface)
        .border(Borders.hairline, Downwind.colors.hairline, shape)
