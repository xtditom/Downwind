package me.ditom.downwind.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.theme.Radii

/**
 * A state as an icon, a word and a colour together, so colour is never the only cue. The word stays in the normal text
 * colour; only the small icon carries the status colour, which keeps contrast the same on every theme.
 */
@Composable
internal fun StateChip(icon: Int, text: String, tint: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Radii.small)
    Row(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(Borders.hairline, Downwind.colors.hairline, shape)
            .padding(horizontal = Downwind.spacing.s, vertical = Downwind.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.xs),
    ) {
        Icon(painterResource(icon), null, Modifier.size(16.dp), tint = tint)
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * A compact action of a list row: a hairline outline, at least 48 dp tall, and [description] for screen readers so
 * they hear which item it belongs to. [emphasised] colours the label with the accent for the row's main action.
 */
@Composable
internal fun RowAction(
    text: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    emphasised: Boolean = false,
    /** The row's prominent action: the accent as a fill, as on the screen's main button. */
    filled: Boolean = false,
    /** A destructive entry is worded in the error colour as well as by its text. */
    destructive: Boolean = false,
) {
    val shape = RoundedCornerShape(Radii.medium)
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier.heightIn(min = MinTouchTarget).clip(shape)
            .then(
                if (filled) Modifier.background(scheme.primary)
                else Modifier.border(Borders.hairline, Downwind.colors.outline, shape),
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = Downwind.spacing.l, vertical = Downwind.spacing.s)
            .alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, style = MaterialTheme.typography.labelLarge,
            color = when {
                filled -> scheme.onPrimary
                destructive -> scheme.error
                emphasised -> Downwind.colors.accentStrong
                else -> scheme.onSurface
            },
        )
    }
}

/** One entry of a [RowMenu]. */
internal class MenuEntry(
    val text: String, val description: String, val enabled: Boolean, val destructive: Boolean = false, val onClick: () -> Unit,
)

/** The "More" button of a row, opening a menu of the less common actions. Nothing is hidden that has no other way. */
@Composable
internal fun RowMenu(label: String, description: String, entries: List<MenuEntry>, modifier: Modifier = Modifier) {
    if (entries.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        RowAction(label, description, { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            entries.forEach { entry ->
                DropdownMenuItem(
                    text = {
                        val warn = entry.destructive && entry.enabled
                        Text(entry.text, color = if (warn) MaterialTheme.colorScheme.error else Color.Unspecified)
                    },
                    enabled = entry.enabled,
                    onClick = { open = false; entry.onClick() },
                    modifier = Modifier.semantics { contentDescription = entry.description },
                )
            }
        }
    }
}
