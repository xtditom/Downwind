package me.ditom.downwind.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Radii
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget

/** One entry under a branch. [description] is what a screen reader says, including where it leads. */
internal class BranchItem(val label: String, val description: String, val onClick: () -> Unit)

// The trunk runs from the centre of the parent's icon, so the parent and its children read as one tree.
private val TrunkX = 18.dp
private val ChildTextStart = 46.dp

/**
 * A parent with its children joined by a drawn trunk and connectors, like a file tree. It is always open: there is
 * no arrow and nothing to expand. Every row opens something, and each is at least 48 dp tall. The parent is the strong
 * row, bold on a quiet tonal base like a button, with a small [icon]; the children are plainer and lighter.
 */
@Composable
internal fun BranchTree(
    title: String,
    description: String,
    @DrawableRes icon: Int,
    onOpen: () -> Unit,
    children: List<BranchItem>,
    modifier: Modifier = Modifier,
) {
    val line = Downwind.colors.outline
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radii.medium)
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
                .clip(shape)
                .background(scheme.onSurface.copy(alpha = 0.07f))
                .border(Borders.hairline, Downwind.colors.hairline, shape)
                .clickable(role = Role.Button, onClick = onOpen)
                .semantics { contentDescription = description }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp), tint = scheme.onSurface)
            Text(
                title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                color = scheme.onSurface, modifier = Modifier.padding(start = 12.dp),
            )
        }
        children.forEachIndexed { index, child ->
            val last = index == children.lastIndex
            Row(
                Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
                    .clickable(role = Role.Button, onClick = child.onClick)
                    .semantics { contentDescription = child.description }
                    .drawBehind {
                        val x = TrunkX.toPx()
                        val y = size.height / 2
                        val width = 1.5.dp.toPx()
                        drawLine(line, Offset(x, 0f), Offset(x, if (last) y else size.height), width)
                        drawLine(line, Offset(x, y), Offset(x + 14.dp.toPx(), y), width, StrokeCap.Round)
                        drawCircle(line, 2.5.dp.toPx(), Offset(x + 16.dp.toPx(), y))
                    }
                    .padding(start = ChildTextStart),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(child.label, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
        }
    }
}
