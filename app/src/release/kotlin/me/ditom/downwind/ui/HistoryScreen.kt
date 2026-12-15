package me.ditom.downwind.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.LaunchedEffect
import java.text.NumberFormat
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.time.ZoneId
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.LibraryViewModel
import me.ditom.downwind.R
import me.ditom.downwind.download.HistoryEntry
import me.ditom.downwind.presentation.CardLine
import me.ditom.downwind.presentation.HistoryPrimary
import me.ditom.downwind.presentation.historyLines
import me.ditom.downwind.presentation.knownFrameRate
import me.ditom.downwind.presentation.sourceLink
import me.ditom.downwind.presentation.HistoryGroup
import me.ditom.downwind.presentation.HistoryStamp
import me.ditom.downwind.presentation.StoredFormat
import me.ditom.downwind.presentation.cardFacts
import me.ditom.downwind.presentation.groupHistory
import me.ditom.downwind.presentation.historyActions
import me.ditom.downwind.presentation.historyStamp
import me.ditom.downwind.presentation.storedFormat
import me.ditom.downwind.storage.FileState
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.ui.components.DetailsDisclosure
import me.ditom.downwind.ui.components.FormatMeta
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
internal fun HistoryScreen(activity: ComponentActivity, model: LibraryViewModel, onRedownload: (HistoryEntry) -> Unit) {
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
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    // Android may ask the user before it lets a file be deleted; the answer comes back here.
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        model.consentAnswered(it.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(model.consent) {
        model.takeConsent()?.let { consent.launch(IntentSenderRequest.Builder(it).build()) }
    }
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
                HistoryRow(
                    activity, model, entry, group, onRemove = { removing = entry.id }, onDelete = { deleting = entry.id },
                    onRedownload = { onRedownload(entry) },
                )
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
    // Without a saved fingerprint the app will not delete: say so, and how to do it, instead of asking to confirm.
    history.firstOrNull { it.id == deleting && it.sha256 == null }?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.history_delete_unchecked_title)) },
            text = { Text(stringResource(R.string.history_delete_unchecked_text, entry.displayName, MediaPublisher.FOLDER)) },
            confirmButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.dialog_ok)) } },
        )
    }
    history.firstOrNull { it.id == deleting && it.sha256 != null }?.let { entry ->
        // Starts as chosen under Files & History, and only offered where a redownload could work (a trustworthy video ID).
        val startKept = remember(activity) { AppPreferences.get(activity).keepOnDelete }
        var keep by rememberSaveable(entry.id) { mutableStateOf(startKept) }
        val canKeep = sourceLink(entry.source) != null
        ConfirmDialog(
            title = stringResource(R.string.history_delete_title),
            text = stringResource(
                R.string.history_delete_text, entry.title, entry.displayName, fileSize(entry.bytes), MediaPublisher.FOLDER,
            ),
            confirm = stringResource(R.string.history_delete_confirm),
            dismiss = stringResource(R.string.history_delete_keep),
            destructive = true,
            onConfirm = {
                deleting = null
                model.deleteFile(entry, keepForRedownload = keep && canKeep)
            },
            onDismiss = { deleting = null },
            extra = if (canKeep) ({ CheckOption(stringResource(R.string.history_delete_keep_entry), keep, { keep = it }) }) else null,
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
private fun HistoryRow(
    activity: ComponentActivity, model: LibraryViewModel, entry: HistoryEntry, group: HistoryGroup,
    onRemove: () -> Unit, onDelete: () -> Unit, onRedownload: () -> Unit,
) {
    val deleted = entry.deleted
    val file = if (deleted) null else model.files[entry.id]
    val missing = file == FileState.UNAVAILABLE
    val changed = file == FileState.CHANGED
    val experience = LocalExperience.current
    val facts = remember(experience.profile) { cardFacts(experience.profile) }
    val stored = remember(entry.format) { storedFormat(entry.format) }
    val available = historyActions(missing, deleted, entry.source, changed)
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
            if (LocalThumbnailsEnabled.current) Thumbnail(entry.source, Modifier.width(96.dp).alpha(if (missing || deleted) 0.5f else 1f))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                FormatMeta(entry.format, entry.bytes)
                // The group heading names the day; the card adds only what the heading leaves out.
                // Advanced adds the codecs beside the time; Simple and Full state the time alone.
                val inline = historyLines(facts.shown, stored).map { historyLineText(it, entry, stored, detail = false) }
                Hint((listOf(stamp(entry.completedAtMillis, historyStamp(group))) + inline).joinToString(" · "))
                if (deleted) {
                    StateChip(R.drawable.ic_status_unknown, stringResource(R.string.history_deleted_chip), Downwind.colors.unknown)
                } else if (missing) {
                    StateChip(R.drawable.ic_status_problem, stringResource(R.string.history_missing), Downwind.colors.error)
                } else if (changed) {
                    StateChip(R.drawable.ic_status_attention, stringResource(R.string.history_changed), Downwind.colors.warning)
                } else if (!entry.verified) {
                    StateChip(R.drawable.ic_status_attention, stringResource(R.string.history_unverified), Downwind.colors.warning)
                }
            }
        }
        if (deleted) Hint(stringResource(R.string.history_deleted_detail))
        else if (missing) Hint(stringResource(R.string.history_missing_detail))
        else if (changed) Hint(stringResource(R.string.history_changed_detail))
        else if (!entry.verified) Hint(stringResource(R.string.history_unverified_detail))
        if (entry.id in model.verifying) Text(
            stringResource(R.string.history_delete_checking), style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        DetailsDisclosure(
            entry.id, subject, historyLines(facts.disclosed, stored).map { historyLineText(it, entry, stored, detail = true) },
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
            verticalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            val open = stringResource(if (available.primary == HistoryPrimary.REDOWNLOAD) R.string.history_redownload else R.string.history_open)
            val share = stringResource(R.string.history_share)
            val copy = stringResource(R.string.history_copy_link)
            val delete = stringResource(R.string.history_delete)
            val remove = stringResource(R.string.action_remove)
            RowAction(
                open, stringResource(R.string.action_for, open, subject), enabled = available.primaryEnabled, filled = true,
                onClick = {
                    if (available.primary == HistoryPrimary.REDOWNLOAD) onRedownload()
                    else model.withFile(entry) {
                        start(activity, model, Intent(Intent.ACTION_VIEW).setDataAndType(entry.uri.toUri(), entry.mimeType))
                    }
                },
            )
            // Remove forgets the entry only; the file stays. Deleting the file is a different, confirmed action under More.
            RowAction(
                remove, stringResource(R.string.action_for, stringResource(R.string.history_remove), subject), onClick = onRemove,
            )
            Spacer(Modifier.weight(1f))
            RowMenu(
                stringResource(R.string.action_more), stringResource(R.string.action_more_for, subject),
                listOf(
                    MenuEntry(share, stringResource(R.string.action_for, share, subject), available.share) {
                        val uri = entry.uri.toUri()
                        val send = Intent(Intent.ACTION_SEND).setType(entry.mimeType).putExtra(Intent.EXTRA_STREAM, uri)
                        // The chooser grants the receiving app read access through the clip data.
                        send.clipData = ClipData.newRawUri(null, uri)
                        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        model.withFile(entry) { start(activity, model, Intent.createChooser(send, null)) }
                    },
                    MenuEntry(copy, stringResource(R.string.action_for, copy, subject), available.copyLink) {
                        model.copyLink(entry.source)
                    },
                    MenuEntry(delete, stringResource(R.string.action_for, delete, subject), available.delete, destructive = true, onClick = onDelete),
                ),
            )
        }
    }
}

/** One technical line of a History card, from what the entry holds. [detail] is the spelled-out form used in Details. */
@Composable
private fun historyLineText(line: CardLine, entry: HistoryEntry, stored: StoredFormat?, detail: Boolean): String = when (line) {
    CardLine.CODECS -> cardCodecs(checkNotNull(stored).format, detail)
    CardLine.FRAME_RATE -> stringResource(R.string.card_frame_rate, checkNotNull(knownFrameRate(stored)))
    CardLine.FILE -> stringResource(R.string.card_file_name, entry.displayName)
    CardLine.VIDEO_ID -> stringResource(R.string.card_video_id, entry.source)
    CardLine.MEDIA_TYPE -> stringResource(R.string.format_media_type, entry.mimeType)
    CardLine.EXACT_SIZE -> stringResource(R.string.card_exact_size, NumberFormat.getIntegerInstance().format(entry.bytes))
    // These belong to a running job and are never asked of a finished one.
    CardLine.STREAMS, CardLine.STREAM_IDS -> ""
}

/** The completion time as the group heading leaves it: the time alone, with the weekday, or with the date. */
@Composable
private fun stamp(millis: Long, stamp: HistoryStamp): String = DateUtils.formatDateTime(
    LocalContext.current, millis,
    when (stamp) {
        HistoryStamp.TIME -> DateUtils.FORMAT_SHOW_TIME
        HistoryStamp.WEEKDAY_AND_TIME -> DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_TIME
        HistoryStamp.DATE_AND_TIME -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME
    },
)

private fun start(activity: ComponentActivity, model: LibraryViewModel, intent: Intent) {
    try {
        activity.startActivity(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (_: ActivityNotFoundException) {
        model.noAppToOpen()
    } catch (_: SecurityException) {
        model.openFailed()
    }
}
