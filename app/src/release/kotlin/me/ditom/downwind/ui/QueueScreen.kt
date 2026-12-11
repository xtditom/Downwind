package me.ditom.downwind.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.ditom.downwind.LibraryViewModel
import me.ditom.downwind.R
import me.ditom.downwind.background.describe
import me.ditom.downwind.background.reasonMessage
import me.ditom.downwind.download.ActiveDownload
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.QueueItem
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.download.StopKind
import me.ditom.downwind.engine.YouTubeFormat

@Composable
internal fun QueueScreen(model: LibraryViewModel, onHome: () -> Unit) {
    val queue = model.queue
    // The job the user is asked about, and whether the answer removes it or cancels it.
    var cancelling by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { QueueHeader(model, queue) }
        if (queue.ready && queue.items.isEmpty()) {
            item { EmptyState("The queue is empty", "Videos you add appear here.", "Add a video" to onHome) }
        }
        items(queue.items, key = { it.record.id }) { item ->
            val active = queue.active?.takeIf { it.id == item.record.id }
            QueueEntry(
                model, item, active, movable = queue.items.size > 1,
                first = item === queue.items.first(), last = item === queue.items.last(),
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
            title = "Cancel this download?",
            text = "${item.record.title}\n\nThe data downloaded so far is discarded.",
            confirm = "Cancel download",
            onConfirm = {
                cancelling = null
                model.cancel(item.record.id)
            },
            onDismiss = { cancelling = null },
        )
    }
    queue.items.firstOrNull { it.record.id == removing }?.let { item ->
        ConfirmDialog(
            title = "Remove from the queue?",
            text = item.record.title,
            confirm = "Remove",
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val waiting = queue.waiting
        val state = when {
            !queue.ready -> "Loading the queue…"
            queue.changingEngine -> "The engine is being changed. Downloads wait until it finishes."
            queue.active != null -> if (waiting > 0) "Downloading · $waiting waiting" else "Downloading"
            waiting > 0 -> "Queue stopped · $waiting waiting"
            queue.items.isNotEmpty() -> "Nothing is downloading"
            else -> null
        }
        state?.let { SectionTitle(it) }
        if (queue.ready && queue.active == null && waiting > 0) {
            Button(enabled = !queue.changingEngine, onClick = model::startQueue) { Text("Start queue") }
        }
        val kept = queue.items.filter { it.record.id != queue.active?.id }.sumOf { it.keptBytes }
        if (kept > 0) Hint("Stopped downloads keep ${fileSize(kept)}. Kept data is removed after 7 days.")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QueueEntry(
    model: LibraryViewModel, item: QueueItem, active: ActiveDownload?, movable: Boolean, first: Boolean,
    last: Boolean, onCancel: () -> Unit, onRemove: () -> Unit,
) {
    val record = item.record
    val phase = record.phase
    val id = record.id
    val experience = LocalExperience.current
    ItemCard {
        SectionTitle(record.title)
        Hint("${storedTitle(record.format, experience.terminology)} · ${fileSize(item.totalBytes)}")
        if (experience.details.codecs) YouTubeFormat.fromSuffix(record.format)?.let { Hint(codecLine(it)) }
        if (experience.details.technical) {
            val ids = record.streams.joinToString(" + ") { it.key }
            Hint(stringResource(R.string.format_stream_ids, ids))
        }
        if (active != null) {
            ActiveProgress(active)
        } else {
            val state = when (phase) {
                JobPhase.QUEUED -> "Waiting"
                JobPhase.PAUSED -> "Paused"
                JobPhase.INTERRUPTED -> "Interrupted"
                JobPhase.FAILED -> "Failed"
                JobPhase.CANCELLED -> "Cancelled"
                else -> "Stopping"
            }
            val kept = if (item.keptBytes > 0) " · ${fileSize(item.keptBytes)} of ${fileSize(item.totalBytes)} kept" else ""
            Text(state + kept)
            reasonMessage(record.reason)?.let { Hint(it) }
            nextStep(phase, record.reason)?.let { Hint(it) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (active != null) {
                val free = active.stopping == null
                Action("Pause", record.title, free) { model.pause(id) }
                Action("Cancel", record.title, free, onCancel)
            } else {
                when (phase) {
                    JobPhase.QUEUED -> {
                        Action("Pause", record.title) { model.pause(id) }
                        Action("Remove", record.title, onClick = onRemove)
                    }
                    JobPhase.PAUSED, JobPhase.INTERRUPTED -> {
                        Action("Resume", record.title) { model.resume(id) }
                        Action("Cancel", record.title, onClick = onCancel)
                    }
                    JobPhase.FAILED, JobPhase.CANCELLED -> {
                        Action("Retry", record.title) { model.resume(id) }
                        Action("Remove", record.title, onClick = onRemove)
                    }
                    else -> Unit
                }
                if (movable) {
                    Action("Up", record.title, !first) { model.move(id, up = true) }
                    Action("Down", record.title, !last) { model.move(id, up = false) }
                }
            }
        }
    }
}

/** Screen readers hear which job a button belongs to. */
@Composable
private fun Action(label: String, title: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(enabled = enabled, onClick = onClick, modifier = Modifier.semantics {
        contentDescription = "$label: $title"
    }) { Text(label) }
}

@Composable
private fun ActiveProgress(active: ActiveDownload) {
    if (active.stopping != null) {
        Text(if (active.stopping == StopKind.PAUSE) "Pausing…" else "Cancelling…")
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    val progress = active.describe(LocalContext.current)
    Text(progress.text)
    val fraction = progress.fraction
    if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
}

private fun nextStep(phase: JobPhase, reason: String?): String? {
    val storage = reason == "TRANSFER_STORAGE" || reason == "PROCESSING_STORAGE"
    return when (phase) {
        JobPhase.PAUSED -> "Resume to continue."
        JobPhase.INTERRUPTED -> if (storage) "Free some space, then resume." else "Resume to continue."
        JobPhase.FAILED -> when {
            reason == "FORMAT_UNAVAILABLE" -> "Remove it, then add the video again with another format."
            storage -> "Free some space, then retry."
            else -> "Retry, or remove it."
        }
        JobPhase.CANCELLED -> "Retry starts it again."
        else -> null
    }
}
