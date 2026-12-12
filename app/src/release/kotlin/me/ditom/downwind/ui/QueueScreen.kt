package me.ditom.downwind.ui

import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.ditom.downwind.LibraryViewModel
import me.ditom.downwind.R
import me.ditom.downwind.background.describe
import me.ditom.downwind.background.reasonMessage
import me.ditom.downwind.download.ActiveDownload
import me.ditom.downwind.download.QueueItem
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.download.StopKind
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.presentation.NextStep
import me.ditom.downwind.presentation.QueueAction
import me.ditom.downwind.presentation.QueueBadge
import me.ditom.downwind.presentation.animates
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.presentation.nextStep
import me.ditom.downwind.presentation.queueActions
import me.ditom.downwind.presentation.queueBadge
import me.ditom.downwind.ui.components.LocalThumbnailsEnabled
import me.ditom.downwind.ui.components.MenuEntry
import me.ditom.downwind.ui.components.PrimaryButton
import me.ditom.downwind.ui.components.RowAction
import me.ditom.downwind.ui.components.RowMenu
import me.ditom.downwind.ui.components.StateChip
import me.ditom.downwind.ui.components.Thumbnail
import me.ditom.downwind.ui.components.hairlineCard
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.theme.Radii

@Composable
internal fun QueueScreen(model: LibraryViewModel, onHome: () -> Unit) {
    val queue = model.queue
    val spacing = Downwind.spacing
    val motion = LocalExperience.current.motion
    // The job the user is asked about, and whether the answer removes it or cancels it.
    var cancelling by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = spacing.l, vertical = spacing.s),
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        item { QueueHeader(model, queue) }
        if (queue.ready && queue.items.isEmpty()) {
            item {
                EmptyState(
                    stringResource(R.string.queue_empty_title), stringResource(R.string.queue_empty_hint),
                    stringResource(R.string.queue_empty_action) to onHome,
                )
            }
        }
        items(queue.items, key = { it.record.id }) { item ->
            val active = queue.active?.takeIf { it.id == item.record.id }
            QueueEntry(
                model, item, active, movable = queue.items.size > 1,
                first = item === queue.items.first(), last = item === queue.items.last(),
                modifier = Modifier.animateItem(
                    fadeInSpec = null, fadeOutSpec = null,
                    placementSpec = if (motion.animates) tween(motionMillis(MotionTokens.NAVIGATION_INDICATOR, motion)) else snap(),
                ),
                onCancel = {
                    // Only ask when there is downloaded data to lose.
                    if (active == null && item.keptBytes > 0 || active != null) cancelling = item.record.id
                    else model.cancel(item.record.id)
                },
                onRemove = { removing = item.record.id },
            )
        }
    }
    queue.items.firstOrNull { it.record.id == cancelling }?.let { item ->
        ConfirmDialog(
            title = stringResource(R.string.queue_cancel_title),
            text = stringResource(R.string.queue_cancel_text, item.record.title),
            confirm = stringResource(R.string.queue_cancel_confirm),
            onConfirm = {
                cancelling = null
                model.cancel(item.record.id)
            },
            onDismiss = { cancelling = null },
        )
    }
    queue.items.firstOrNull { it.record.id == removing }?.let { item ->
        ConfirmDialog(
            title = stringResource(R.string.queue_remove_title),
            text = item.record.title,
            confirm = stringResource(R.string.queue_remove_confirm),
            onConfirm = {
                removing = null
                model.remove(item.record.id)
            },
            onDismiss = { removing = null },
        )
    }
}

/** The state of the queue as a whole, as opposed to that of any one job. */
@Composable
private fun QueueHeader(model: LibraryViewModel, queue: QueueState) {
    Column(verticalArrangement = Arrangement.spacedBy(Downwind.spacing.s)) {
        val waiting = queue.waiting
        val state = when {
            !queue.ready -> stringResource(R.string.queue_loading)
            queue.changingEngine -> stringResource(R.string.queue_engine_changing)
            queue.active != null ->
                if (waiting > 0) pluralStringResource(R.plurals.queue_downloading_waiting, waiting, waiting) else stringResource(R.string.queue_downloading)
            waiting > 0 -> pluralStringResource(R.plurals.queue_stopped_waiting, waiting, waiting)
            queue.items.isNotEmpty() -> stringResource(R.string.queue_idle)
            else -> null
        }
        state?.let { SectionTitle(it) }
        if (queue.ready && queue.active == null && waiting > 0) {
            PrimaryButton(stringResource(R.string.queue_start), model::startQueue, enabled = !queue.changingEngine)
        }
        val kept = queue.items.filter { it.record.id != queue.active?.id }.sumOf { it.keptBytes }
        if (kept > 0) Hint(stringResource(R.string.queue_kept_note, fileSize(kept)))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QueueEntry(
    model: LibraryViewModel, item: QueueItem, active: ActiveDownload?, movable: Boolean, first: Boolean,
    last: Boolean, modifier: Modifier, onCancel: () -> Unit, onRemove: () -> Unit,
) {
    val record = item.record
    val phase = record.phase
    val id = record.id
    val spacing = Downwind.spacing
    val experience = LocalExperience.current
    val title = record.title
    val stopping = active?.stopping != null
    val badge = queueBadge(phase, active != null, stopping)
    Column(
        modifier.fillMaxWidth().hairlineCard(RoundedCornerShape(Radii.medium)).padding(spacing.m),
        verticalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
            if (LocalThumbnailsEnabled.current) Thumbnail(record.source, Modifier.width(96.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Hint("${storedTitle(record.format, experience.terminology)} · ${fileSize(item.totalBytes)}")
                BadgeChip(badge)
            }
        }
        if (experience.details.codecs) YouTubeFormat.fromSuffix(record.format)?.let { Hint(codecLine(it)) }
        if (experience.details.technical) {
            val ids = record.streams.joinToString(" + ") { it.key }
            Hint(stringResource(R.string.format_stream_ids, ids))
        }
        if (active != null) {
            ActiveProgress(active)
        } else {
            if (item.keptBytes > 0 && item.totalBytes > 0) {
                Hint(stringResource(R.string.queue_kept_of, fileSize(item.keptBytes), fileSize(item.totalBytes)))
                LinearProgressIndicator(
                    progress = { (item.keptBytes.toFloat() / item.totalBytes).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
            reasonMessage(LocalContext.current, record.reason)?.let { Hint(it) }
            nextStep(phase, record.reason)?.let { Hint(stringResource(it.text)) }
        }
        val subject = stringResource(R.string.row_subject_queue, title, storedTitle(record.format, experience.terminology))
        QueueActions(model, id, subject, queueActions(phase, active != null, stopping, movable, first, last), onCancel, onRemove)
    }
}

@Composable
private fun BadgeChip(badge: QueueBadge) {
    val colors = Downwind.colors
    val (icon, tint, label) = when (badge) {
        QueueBadge.DOWNLOADING -> Triple(R.drawable.ic_download, colors.info, R.string.badge_downloading)
        QueueBadge.WAITING -> Triple(R.drawable.ic_status_unknown, colors.unknown, R.string.badge_waiting)
        QueueBadge.PAUSED -> Triple(R.drawable.ic_status_attention, colors.warning, R.string.badge_paused)
        QueueBadge.INTERRUPTED -> Triple(R.drawable.ic_status_attention, colors.warning, R.string.badge_interrupted)
        QueueBadge.FAILED -> Triple(R.drawable.ic_status_problem, colors.error, R.string.badge_failed)
        QueueBadge.CANCELLED -> Triple(R.drawable.ic_status_unknown, colors.unknown, R.string.badge_cancelled)
        QueueBadge.STOPPING -> Triple(R.drawable.ic_status_attention, colors.warning, R.string.badge_stopping)
    }
    StateChip(icon, stringResource(label), tint)
}

/** The main action stays visible; cancel, remove and the reorder pair wait under "More". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QueueActions(
    model: LibraryViewModel, id: String, title: String, actions: List<me.ditom.downwind.presentation.QueueActionState>,
    onCancel: () -> Unit, onRemove: () -> Unit,
) {
    val main = actions.firstOrNull { it.action == QueueAction.PAUSE || it.action == QueueAction.RESUME || it.action == QueueAction.RETRY }
    val rest = actions.filter { it !== main }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s),
        verticalArrangement = Arrangement.spacedBy(Downwind.spacing.s),
    ) {
        main?.let {
            val label = stringResource(it.action.label)
            RowAction(
                label, stringResource(R.string.action_for, label, title),
                onClick = {
                    when (it.action) {
                        QueueAction.PAUSE -> model.pause(id)
                        else -> model.resume(id)
                    }
                },
                enabled = it.enabled, emphasised = true,
            )
        }
        RowMenu(
            stringResource(R.string.action_more), stringResource(R.string.action_more_for, title),
            rest.map { entry ->
                val label = stringResource(entry.action.label)
                MenuEntry(label, stringResource(R.string.action_for, label, title), entry.enabled) {
                    when (entry.action) {
                        QueueAction.CANCEL -> onCancel()
                        QueueAction.REMOVE -> onRemove()
                        QueueAction.UP -> model.move(id, up = true)
                        QueueAction.DOWN -> model.move(id, up = false)
                        QueueAction.PAUSE -> model.pause(id)
                        QueueAction.RESUME, QueueAction.RETRY -> model.resume(id)
                    }
                }
            },
        )
    }
}

private val QueueAction.label
    get() = when (this) {
        QueueAction.PAUSE -> R.string.action_pause
        QueueAction.RESUME -> R.string.action_resume
        QueueAction.RETRY -> R.string.action_retry
        QueueAction.CANCEL -> R.string.action_cancel
        QueueAction.REMOVE -> R.string.action_remove
        QueueAction.UP -> R.string.action_up
        QueueAction.DOWN -> R.string.action_down
    }

private val NextStep.text
    get() = when (this) {
        NextStep.RESUME -> R.string.next_resume
        NextStep.FREE_SPACE_RESUME -> R.string.next_free_space_resume
        NextStep.FREE_SPACE_RETRY -> R.string.next_free_space_retry
        NextStep.READD_WITH_ANOTHER_FORMAT -> R.string.next_readd
        NextStep.RETRY_OR_REMOVE -> R.string.next_retry_or_remove
        NextStep.RETRY_STARTS_AGAIN -> R.string.next_retry_again
    }

/** Real progress only: a fraction when the engine reports one, otherwise an indeterminate bar. */
@Composable
private fun ActiveProgress(active: ActiveDownload) {
    if (active.stopping != null) {
        Text(stringResource(if (active.stopping == StopKind.PAUSE) R.string.queue_pausing else R.string.queue_cancelling))
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    val progress = active.describe(LocalContext.current)
    val label = stringResource(R.string.queue_progress_label)
    Text(progress.text, style = MaterialTheme.typography.bodyMedium)
    val fraction = progress.fraction
    if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = label })
    else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().semantics { contentDescription = label })
}
