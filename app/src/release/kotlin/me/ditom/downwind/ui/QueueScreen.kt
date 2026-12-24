package me.ditom.downwind.ui

import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.remember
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
import me.ditom.downwind.background.duration
import me.ditom.downwind.background.reasonMessage
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.download.ActiveDownload
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.QueueItem
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.download.StopKind
import me.ditom.downwind.presentation.CardLine
import me.ditom.downwind.presentation.ProgressFacts
import me.ditom.downwind.presentation.knownFrameRate
import me.ditom.downwind.presentation.queueLines
import me.ditom.downwind.presentation.ProgressPart
import me.ditom.downwind.presentation.StoredFormat
import me.ditom.downwind.presentation.StreamNote
import me.ditom.downwind.presentation.cardFacts
import me.ditom.downwind.presentation.progressFacts
import me.ditom.downwind.presentation.progressParts
import me.ditom.downwind.presentation.storedFormat
import me.ditom.downwind.presentation.streamNote
import me.ditom.downwind.transfer.TransferRole
import me.ditom.downwind.ui.components.DetailsDisclosure
import me.ditom.downwind.ui.components.FormatMeta
import java.text.NumberFormat
import me.ditom.downwind.presentation.NextStep
import me.ditom.downwind.presentation.QueueAction
import me.ditom.downwind.presentation.QueueBadge
import me.ditom.downwind.presentation.QueueSummary
import me.ditom.downwind.presentation.offersStart
import me.ditom.downwind.presentation.queueSummary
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
            val active = queue.activeFor(item.record.id)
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
        val running = queue.activeJobs.size
        val summary = queueSummary(queue)
        val state = when (summary) {
            QueueSummary.LOADING -> stringResource(R.string.queue_loading)
            QueueSummary.ENGINE_CHANGING -> stringResource(R.string.queue_engine_changing)
            QueueSummary.APP_UPDATING -> stringResource(R.string.queue_app_updating)
            QueueSummary.DOWNLOADING -> when {
                running > 1 && waiting > 0 ->
                    pluralStringResource(R.plurals.queue_downloading_many_waiting, waiting, running, waiting)
                running > 1 -> stringResource(R.string.queue_downloading_many, running)
                waiting > 0 -> pluralStringResource(R.plurals.queue_downloading_waiting, waiting, waiting)
                else -> stringResource(R.string.queue_downloading)
            }
            // The reason nothing new starts, said where the user looks for it: Start brings the queue back.
            QueueSummary.DOWNLOADING_ON_HOLD ->
                if (running > 1) pluralStringResource(R.plurals.queue_hold_many, waiting, running, waiting)
                else pluralStringResource(R.plurals.queue_hold, waiting, waiting)
            QueueSummary.STOPPED -> pluralStringResource(R.plurals.queue_stopped_waiting, waiting, waiting)
            QueueSummary.IDLE -> stringResource(R.string.queue_idle)
            QueueSummary.EMPTY -> null
        }
        state?.let { SectionTitle(it) }
        if (summary == QueueSummary.DOWNLOADING_ON_HOLD) Hint(stringResource(R.string.queue_hold_hint))
        if (offersStart(queue)) {
            PrimaryButton(stringResource(R.string.queue_start), model::startQueue, enabled = !queue.changingEngine && !queue.installingUpdate)
        }
        val kept = queue.items.filter { !queue.isActive(it.record.id) }.sumOf { it.keptBytes }
        if (kept > 0) Hint(stringResource(R.string.queue_kept_note, fileSize(kept)))
    }
}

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
    val facts = remember(experience.profile) { cardFacts(experience.profile) }
    val stored = remember(record.format) { storedFormat(record.format) }
    val title = record.title
    val stopping = active?.stopping != null
    val badge = queueBadge(phase, active != null, stopping, active?.update?.stage, record.streams.size > 1)
    val subject = stringResource(R.string.row_subject_queue, title, storedTitle(record.format, experience.terminology))
    Column(
        modifier.fillMaxWidth().hairlineCard(RoundedCornerShape(Radii.medium)).padding(spacing.m),
        verticalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
            if (LocalThumbnailsEnabled.current) Thumbnail(record.source, Modifier.width(96.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                FormatMeta(record.format, item.totalBytes)
                BadgeChip(badge)
            }
        }
        // Advanced: codec and processing information on one compact line; Simple and Full add nothing here.
        val inline = queueLines(facts.shown, stored, item.totalBytes > 0).map { queueLineText(it, item, stored, detail = false) }
        if (inline.isNotEmpty()) Hint(inline.joinToString(" · "))
        val progress = active?.let(::progressFacts)
        if (active != null && progress != null) {
            ActiveProgress(active, progress, experience.profile, merging = record.streams.size > 1)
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
        // Full: the static technical facts. The live figures of a running job are on the card, in every profile.
        val details = queueLines(facts.disclosed, stored, item.totalBytes > 0).map { queueLineText(it, item, stored, detail = true) }
        DetailsDisclosure(id, subject, details)
        QueueActions(model, id, subject, queueActions(phase, active != null, stopping, movable, first, last), onCancel, onRemove)
    }
}

/** One technical line of a Queue card, from what the record holds. [detail] is the spelled-out form used in Details. */
@Composable
private fun queueLineText(line: CardLine, item: QueueItem, stored: StoredFormat?, detail: Boolean): String {
    val record = item.record
    return when (line) {
        CardLine.CODECS -> cardCodecs(checkNotNull(stored).format, detail)
        CardLine.FRAME_RATE -> stringResource(R.string.card_frame_rate, checkNotNull(knownFrameRate(stored)))
        CardLine.STREAMS ->
            stringResource(if (streamNote(record.streams.size) == StreamNote.MERGED) R.string.card_streams_merged else R.string.card_streams_one)
        CardLine.FILE -> stringResource(R.string.card_file_name, record.displayName)
        CardLine.VIDEO_ID -> stringResource(R.string.card_video_id, record.source)
        CardLine.STREAM_IDS -> stringResource(R.string.format_stream_ids, record.streams.joinToString(" + ") { it.key })
        CardLine.MEDIA_TYPE -> stringResource(R.string.format_media_type, record.mimeType)
        CardLine.EXACT_SIZE -> stringResource(R.string.card_exact_size, NumberFormat.getIntegerInstance().format(item.totalBytes))
    }
}

@Composable
private fun BadgeChip(badge: QueueBadge) {
    val colors = Downwind.colors
    val (icon, tint) = when (badge) {
        QueueBadge.DOWNLOADING, QueueBadge.PREPARING, QueueBadge.CHECKING, QueueBadge.MERGING, QueueBadge.PROCESSING,
        QueueBadge.SAVING -> R.drawable.ic_download to colors.info
        QueueBadge.WAITING, QueueBadge.CANCELLED -> R.drawable.ic_status_unknown to colors.unknown
        QueueBadge.PAUSED, QueueBadge.INTERRUPTED, QueueBadge.STOPPING -> R.drawable.ic_status_attention to colors.warning
        QueueBadge.FAILED -> R.drawable.ic_status_problem to colors.error
    }
    StateChip(icon, stringResource(badge.label), tint)
}

/** The word for what a job is doing, on its card and on the strip above the dock. */
internal val QueueBadge.label
    get() = when (this) {
        QueueBadge.DOWNLOADING -> R.string.badge_downloading
        QueueBadge.PREPARING -> R.string.badge_preparing
        QueueBadge.CHECKING -> R.string.badge_checking
        QueueBadge.MERGING -> R.string.badge_merging
        QueueBadge.PROCESSING -> R.string.badge_processing
        QueueBadge.SAVING -> R.string.badge_saving
        QueueBadge.WAITING -> R.string.badge_waiting
        QueueBadge.PAUSED -> R.string.badge_paused
        QueueBadge.INTERRUPTED -> R.string.badge_interrupted
        QueueBadge.FAILED -> R.string.badge_failed
        QueueBadge.CANCELLED -> R.string.badge_cancelled
        QueueBadge.STOPPING -> R.string.badge_stopping
    }

/** Pause, Resume or Retry is the prominent button; More sits at the trailing edge with cancel, remove and the reorder pair. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QueueActions(
    model: LibraryViewModel, id: String, title: String, actions: List<me.ditom.downwind.presentation.QueueActionState>,
    onCancel: () -> Unit, onRemove: () -> Unit,
) {
    val main = actions.firstOrNull { it.action == QueueAction.PAUSE || it.action == QueueAction.RESUME || it.action == QueueAction.RETRY }
    val rest = actions.filter { it !== main }
    FlowRow(
        Modifier.fillMaxWidth(),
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
                enabled = it.enabled, filled = true,
            )
        }
        Spacer(Modifier.weight(1f))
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

internal val NextStep.text
    get() = when (this) {
        NextStep.RESUME -> R.string.next_resume
        NextStep.FREE_SPACE_RESUME -> R.string.next_free_space_resume
        NextStep.FREE_SPACE_RETRY -> R.string.next_free_space_retry
        NextStep.READD_WITH_ANOTHER_FORMAT -> R.string.next_readd
        NextStep.RETRY_OR_REMOVE -> R.string.next_retry_or_remove
        NextStep.RETRY_STARTS_AGAIN -> R.string.next_retry_again
    }

/**
 * Real progress only. The status chip says what the job is doing, so the line states figures, each as a part of its own
 * that wraps whole: the share done, the estimated time left, bytes received of the total and the speed for everyone;
 * Advanced and Full add the stream being fetched and the stage of work that is not a transfer. With no total the bar is
 * indeterminate and no percentage is made up; a value not yet measured says so.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveProgress(active: ActiveDownload, progress: ProgressFacts, profile: ExperienceProfile, merging: Boolean) {
    if (active.stopping != null) {
        Text(stringResource(if (active.stopping == StopKind.PAUSE) R.string.queue_pausing else R.string.queue_cancelling))
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    val parts = progressTexts(progressParts(progress, profile), progress, merging)
    val label = stringResource(R.string.queue_progress_label)
    if (parts.isNotEmpty()) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.m),
            verticalArrangement = Arrangement.spacedBy(Downwind.spacing.xs),
        ) {
            parts.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
    val fraction = progress.fraction
    if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = label })
    else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().semantics { contentDescription = label })
}

/** The parts of a progress line as text, in order. A part that has no value was never asked for. */
@Composable
internal fun progressTexts(parts: List<ProgressPart>, progress: ProgressFacts, merging: Boolean): List<String> = parts.map { part ->
    when (part) {
        ProgressPart.PERCENT -> stringResource(R.string.card_percent, ((progress.fraction ?: 0f) * 100).toInt())
        ProgressPart.REMAINING -> stringResource(R.string.card_remaining, duration(checkNotNull(progress.remainingSeconds)))
        ProgressPart.ESTIMATING -> stringResource(R.string.card_estimating)
        ProgressPart.UNKNOWN_REMAINING -> stringResource(R.string.card_remaining_unknown)
        ProgressPart.TRANSFERRED -> {
            val received = fileSize(checkNotNull(progress.transferred))
            progress.total?.let { stringResource(R.string.card_transferred, received, fileSize(it)) }
                ?: stringResource(R.string.card_received, received)
        }
        ProgressPart.SPEED -> stringResource(R.string.card_speed, fileSize(checkNotNull(progress.bytesPerSecond)))
        ProgressPart.STREAM -> stringResource(
            if (progress.stream == TransferRole.VIDEO_ONLY) R.string.card_stream_video else R.string.card_stream_audio,
        )
        ProgressPart.STAGE -> stringResource(
            when (progress.stage) {
                DownloadStage.PREPARING -> R.string.card_stage_preparing
                DownloadStage.VALIDATING -> R.string.card_stage_checking
                DownloadStage.PROCESSING -> if (merging) R.string.card_stage_merging else R.string.card_stage_processing
                else -> R.string.card_stage_saving
            },
        )
    }
}

/** The same parts on one line, for the strip above the dock. */
@Composable
internal fun progressText(parts: List<ProgressPart>, progress: ProgressFacts, merging: Boolean): String =
    progressTexts(parts, progress, merging).joinToString(" · ")
