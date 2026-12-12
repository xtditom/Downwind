package me.ditom.downwind.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.time.ZoneId
import me.ditom.downwind.LibraryViewModel
import me.ditom.downwind.R
import me.ditom.downwind.download.HistoryEntry
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.presentation.HistoryGroup
import me.ditom.downwind.presentation.groupHistory
import me.ditom.downwind.ui.components.LocalThumbnailsEnabled
import me.ditom.downwind.ui.components.MenuEntry
import me.ditom.downwind.ui.components.RowAction
import me.ditom.downwind.ui.components.RowMenu
import me.ditom.downwind.ui.components.StateChip
import me.ditom.downwind.ui.components.Thumbnail
import me.ditom.downwind.ui.components.hairlineCard
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.Radii

@Composable
internal fun HistoryScreen(activity: ComponentActivity, model: LibraryViewModel) {
    val spacing = Downwind.spacing
    // Groups are judged against "now", which is read again whenever the app returns to the screen.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Another app can move or delete a file while this one is away. Adding the observer also checks now.
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                now = System.currentTimeMillis()
                model.refreshFiles()
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val history = model.queue.history
    val groups = remember(history, now) { groupHistory(history, { it.completedAtMillis }, now, ZoneId.systemDefault()) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = spacing.l, vertical = spacing.s),
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        if (!model.queue.ready) item { Text(stringResource(R.string.history_loading)) }
        else if (history.isEmpty()) {
            item { EmptyState(stringResource(R.string.history_empty_title), stringResource(R.string.history_empty_hint)) }
        }
        groups.forEach { (group, entries) ->
            item(key = "group-${group.name}") {
                Text(
                    stringResource(group.label), style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = spacing.xs).semantics { heading() },
                )
            }
            items(entries, key = { it.id }) { entry ->
                HistoryRow(activity, model, entry) { removing = entry.id }
            }
        }
    }
    history.firstOrNull { it.id == removing }?.let { entry ->
        ConfirmDialog(
            title = stringResource(R.string.history_remove_title),
            text = stringResource(R.string.history_remove_text, entry.title),
            confirm = stringResource(R.string.action_remove),
            onConfirm = {
                removing = null
                model.removeHistory(entry.id)
            },
            onDismiss = { removing = null },
        )
    }
}

private val HistoryGroup.label
    get() = when (this) {
        HistoryGroup.TODAY -> R.string.group_today
        HistoryGroup.YESTERDAY -> R.string.group_yesterday
        HistoryGroup.THIS_WEEK -> R.string.group_this_week
        HistoryGroup.EARLIER -> R.string.group_earlier
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryRow(activity: ComponentActivity, model: LibraryViewModel, entry: HistoryEntry, onRemove: () -> Unit) {
    val missing = entry.id in model.missing
    val experience = LocalExperience.current
    val spacing = Downwind.spacing
    val title = entry.title
    // What a screen reader says about this row's actions: the title alone repeats when one video is saved twice.
    val subject = stringResource(
        R.string.row_subject_history, title, storedTitle(entry.format, experience.terminology), dateTime(entry.completedAtMillis),
    )
    Column(
        Modifier.fillMaxWidth().hairlineCard(RoundedCornerShape(Radii.medium)).padding(spacing.m),
        verticalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
            // A file that is gone keeps its picture, dimmed, so the row is still recognisable.
            if (LocalThumbnailsEnabled.current) Thumbnail(entry.source, Modifier.width(96.dp).alpha(if (missing) 0.5f else 1f))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Hint("${storedTitle(entry.format, experience.terminology)} · ${fileSize(entry.bytes)}")
                Hint(stringResource(R.string.history_completed, dateTime(entry.completedAtMillis)))
                if (missing) {
                    StateChip(R.drawable.ic_status_problem, stringResource(R.string.history_missing), Downwind.colors.error)
                } else if (!entry.verified) {
                    StateChip(R.drawable.ic_status_attention, stringResource(R.string.history_unverified), Downwind.colors.warning)
                }
            }
        }
        if (missing) Hint(stringResource(R.string.history_missing_detail))
        else if (!entry.verified) Hint(stringResource(R.string.history_unverified_detail))
        if (experience.details.codecs) {
            YouTubeFormat.fromSuffix(entry.format)?.let { Hint(codecLine(it)) }
            Hint(entry.displayName)
        }
        if (experience.details.technical) Hint(stringResource(R.string.format_media_type, entry.mimeType))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
            verticalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            val open = stringResource(R.string.history_open)
            val share = stringResource(R.string.history_share)
            RowAction(
                open, stringResource(R.string.action_for, open, subject), enabled = !missing, emphasised = true,
                onClick = { start(activity, model, Intent(Intent.ACTION_VIEW).setDataAndType(entry.uri.toUri(), entry.mimeType)) },
            )
            RowAction(
                share, stringResource(R.string.action_for, share, subject), enabled = !missing,
                onClick = {
                    val uri = entry.uri.toUri()
                    val send = Intent(Intent.ACTION_SEND).setType(entry.mimeType).putExtra(Intent.EXTRA_STREAM, uri)
                    // The chooser grants the receiving app read access through the clip data.
                    send.clipData = ClipData.newRawUri(null, uri)
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    start(activity, model, Intent.createChooser(send, null))
                },
            )
            val remove = stringResource(R.string.history_remove)
            RowMenu(
                stringResource(R.string.action_more), stringResource(R.string.action_more_for, subject),
                listOf(MenuEntry(remove, stringResource(R.string.action_for, remove, subject), true, onRemove)),
            )
        }
    }
}

private fun start(activity: ComponentActivity, model: LibraryViewModel, intent: Intent) {
    try {
        activity.startActivity(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (_: ActivityNotFoundException) {
        model.openFailed()
    } catch (_: SecurityException) {
        model.openFailed()
    }
}
