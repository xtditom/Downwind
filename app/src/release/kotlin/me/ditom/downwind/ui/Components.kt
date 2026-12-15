package me.ditom.downwind.ui

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.ditom.downwind.R
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.components.ControlShapes
import me.ditom.downwind.ui.components.shapedToggleable

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = modifier.semantics { heading() })
}

@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
internal fun EmptyState(title: String, hint: String, action: Pair<String, () -> Unit>? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = Downwind.spacing.xxl + Downwind.spacing.l),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Downwind.spacing.s),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Hint(hint)
        action?.let { (label, run) -> TextButton(onClick = run) { Text(label) } }
    }
}

/** A heading that shows or hides what is under it. The arrow and the state are both announced. */
@Composable
internal fun ExpandableSection(
    title: String, expanded: Boolean, onToggle: () -> Unit, content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .shapedToggleable(expanded, ControlShapes.small, role = Role.Button, onValueChange = { onToggle() })
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionTitle(title, Modifier.weight(1f))
            Icon(painterResource(R.drawable.ic_expand), null, Modifier.rotate(if (expanded) 180f else 0f))
        }
        if (expanded) Column(
            Modifier.padding(bottom = Downwind.spacing.s),
            verticalArrangement = Arrangement.spacedBy(Downwind.spacing.s),
        ) { content() }
    }
}

/**
 * Asks before something that cannot be undone. [destructive] adds a warning icon and sets the heading and the
 * confirming button in the error colour, so the consequence is not carried by the wording alone.
 */
@Composable
internal fun ConfirmDialog(
    title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit,
    dismiss: String = stringResource(R.string.dialog_keep),
    destructive: Boolean = false,
    /** An extra control under the text, such as a checkbox. */
    extra: (@Composable () -> Unit)? = null,
) {
    val error = MaterialTheme.colorScheme.error
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            if (destructive) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s)) {
                Icon(painterResource(R.drawable.ic_status_problem), null, tint = error)
                Text(title, color = error, modifier = Modifier.semantics { heading() })
            } else Text(title)
        },
        text = {
            Column {
                Text(text)
                extra?.invoke()
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirm, color = if (destructive) error else Color.Unspecified) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismiss) } },
    )
}

/** A labelled checkbox whose whole row is the target (at least 48 dp), announced as a checkbox. */
@Composable
internal fun CheckOption(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
            .shapedToggleable(checked, ControlShapes.small, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null)
        Spacer(Modifier.width(Downwind.spacing.s))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun fileSize(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
internal fun dateTime(millis: Long): String = DateUtils.formatDateTime(
    LocalContext.current, millis,
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
)
