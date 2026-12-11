package me.ditom.downwind.ui.components

import androidx.compose.foundation.clickable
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

private val TrunkX = 10.dp
private val ChildTextStart = 40.dp

/**
 * A parent with its children joined by a drawn trunk and connectors, like a file tree. It is always open: there is
 * no arrow and nothing to expand. Every row opens something, and each is at least 48 dp tall.
 */
@Composable
internal fun BranchTree(
    title: String,
    description: String,
    onOpen: () -> Unit,
    children: List<BranchItem>,
    modifier: Modifier = Modifier,
) {
    val line = Downwind.colors.outline
    val dot = MaterialTheme.colorScheme.onSurface
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
                .clickable(role = Role.Button, onClick = onOpen)
                .semantics { contentDescription = description }
                .drawBehind {
                    val x = TrunkX.toPx()
                    val y = size.height / 2
                    drawCircle(dot, 4.dp.toPx(), Offset(x, y))
                    if (children.isNotEmpty()) {
                        drawLine(line, Offset(x, y + 4.dp.toPx()), Offset(x, size.height), 1.5.dp.toPx())
                    }
                }
                .padding(start = ChildTextStart - 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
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
                        drawLine(line, Offset(x, y), Offset(x + 18.dp.toPx(), y), width, StrokeCap.Round)
                        drawCircle(line, 2.5.dp.toPx(), Offset(x + 20.dp.toPx(), y))
                    }
                    .padding(start = ChildTextStart),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(child.label, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
