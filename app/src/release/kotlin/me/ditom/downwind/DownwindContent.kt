package me.ditom.downwind

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.ViewModelProvider
import java.util.Locale
import me.ditom.downwind.background.describe
import me.ditom.downwind.background.reasonMessage
import me.ditom.downwind.download.ActiveDownload
import me.ditom.downwind.download.HistoryEntry
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.QueueItem
import me.ditom.downwind.download.StopKind
import me.ditom.downwind.engine.YouTubeFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownwindContent(activity: ComponentActivity, modifier: Modifier) {
    val model = remember(activity) { ViewModelProvider(activity)[DownwindDownloadViewModel::class.java] }
    Column(modifier.fillMaxSize()) {
        Text("Downwind", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(20.dp, 12.dp))
        PrimaryTabRow(selectedTabIndex = model.screen.ordinal) {
            Screen.entries.forEach { screen ->
                val count = if (screen == Screen.QUEUE && model.queue.items.isNotEmpty()) " (${model.queue.items.size})" else ""
                Tab(
                    selected = model.screen == screen,
                    onClick = { model.open(screen) },
                    text = { Text(screen.label + count) },
                )
            }
        }
        when (model.screen) {
            Screen.ADD -> AddScreen(activity, model)
            Screen.QUEUE -> QueueScreen(activity, model)
            Screen.HISTORY -> HistoryScreen(activity, model)
        }
    }
}

@Composable
private fun AddScreen(activity: ComponentActivity, model: DownwindDownloadViewModel) {
    val focus = LocalFocusManager.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Download only videos you are allowed to")
        OutlinedTextField(
            value = model.url,
            onValueChange = model::setVideoUrl,
            label = { Text("YouTube URL") },
            enabled = !model.busy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = !model.busy && model.url.isNotBlank(),
            onClick = {
                focus.clearFocus()
                model.fetch()
            },
        ) { Text("Fetch video information") }

        model.metadata?.let { metadata ->
            Text(metadata.title, style = MaterialTheme.typography.titleLarge)
            val duration = metadata.durationSeconds?.let {
                if (it >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", it / 3600, (it / 60) % 60, it % 60)
                else String.format(Locale.ROOT, "%d:%02d", it / 60, it % 60)
            }
            val details = listOfNotNull(duration, "${metadata.formats.size} download options from ${metadata.formatCount} formats")
            Text(details.joinToString(" · "))
            // The add button stays above the choices, so it does not need scrolling to.
            if (metadata.formats.isNotEmpty()) AddButton(activity, model)
            // One choice per quality at first; other codecs on request.
            var showAll by remember(metadata) { mutableStateOf(false) }
            val shown = metadata.formats.filter { showAll || it.recommended || it == model.selected }
            Column(Modifier.selectableGroup()) {
                shown.forEach { format ->
                    val selected = model.selected == format
                    Row(
                        Modifier.fillMaxWidth().selectable(
                            selected = selected,
                            enabled = !model.busy,
                            role = Role.RadioButton,
                            onClick = { model.select(format) },
                        ).padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = selected, onClick = null, enabled = !model.busy)
                        Column {
                            Text("${format.label} · ${size(activity, format.bytes)}")
                            if (!format.playable) {
                                Text("This device may not play it", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            if (metadata.formats.any { !it.recommended }) {
                TextButton(onClick = { showAll = !showAll }) {
                    Text(if (showAll) "Show fewer options" else "Show all codecs")
                }
            }
        }
        model.message?.let { Text(it) }
        if (model.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(enabled = !model.cancelling, onClick = model::cancelFetch) { Text("Cancel") }
        }

        HorizontalDivider()
        val idle = !model.busy && model.queue.active == null
        model.installedEngine?.let {
            Text("Engine: yt-dlp ${it.version}${if (it.bundled) " (bundled)" else " (updated)"}")
        }
        OutlinedButton(enabled = !model.busy, onClick = model::checkForUpdate) { Text("Check for engine update") }
        model.availableUpdate?.let { version ->
            Button(enabled = idle, onClick = model::installUpdate) { Text("Install yt-dlp $version") }
        }
        if (model.installedEngine?.bundled == false) {
            OutlinedButton(enabled = idle, onClick = model::rollbackEngine) { Text("Use earlier engine") }
        }
        if (model.queue.active != null) {
            Text("The engine can be changed when nothing is downloading.", style = MaterialTheme.typography.bodySmall)
        }
        model.engineMessage?.let { Text(it) }
    }
}

@Composable
private fun AddButton(activity: ComponentActivity, model: DownwindDownloadViewModel) {
    // Ask once per download for the progress notification; the download starts whatever the answer.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.add() }
    val queued = model.queue.active != null || model.queue.waiting > 0
    Button(enabled = !model.busy && model.queue.ready && model.selected != null, onClick = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else model.add()
    }) { Text(if (queued) "Add to queue" else "Download") }
}

@Composable
private fun QueueScreen(activity: ComponentActivity, model: DownwindDownloadViewModel) {
    val queue = model.queue
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                model.notice?.let { Text(it) }
                if (!queue.ready) Text("Loading…")
                else if (queue.items.isEmpty()) Text("Nothing is queued.")
                if (queue.active == null && queue.waiting > 0) {
                    Button(onClick = model::startQueue) { Text("Start queue (${queue.waiting} waiting)") }
                }
                val kept = queue.items.filter { it.record.id != queue.active?.id }.sumOf { it.keptBytes }
                if (kept > 0) {
                    Text(
                        "Stopped downloads keep ${size(activity, kept)}. Kept data is removed after 7 days.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        items(queue.items, key = { it.record.id }) { item ->
            QueueEntry(activity, model, item, queue.active?.takeIf { it.id == item.record.id })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QueueEntry(
    activity: ComponentActivity, model: DownwindDownloadViewModel, item: QueueItem, active: ActiveDownload?,
) {
    val record = item.record
    val phase = record.phase
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(record.title, style = MaterialTheme.typography.titleMedium)
        Text("${formatLabel(record.format)} · ${size(activity, item.totalBytes)}", style = MaterialTheme.typography.bodySmall)
        if (active != null) {
            ActiveProgress(activity, active)
        } else {
            val state = when (phase) {
                JobPhase.QUEUED -> "Queued"
                JobPhase.PAUSED -> "Paused"
                JobPhase.INTERRUPTED -> "Interrupted"
                JobPhase.FAILED -> "Failed"
                JobPhase.CANCELLED -> "Cancelled"
                else -> "Stopping"
            }
            val kept = if (item.keptBytes > 0) " · ${size(activity, item.keptBytes)} kept" else ""
            Text(state + kept)
            reasonMessage(record.reason)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val id = record.id
            if (active != null) {
                val free = active.stopping == null
                TextButton(enabled = free, onClick = { model.pause(id) }) { Text("Pause") }
                TextButton(enabled = free, onClick = { model.cancel(id) }) { Text("Cancel") }
            } else {
                when (phase) {
                    JobPhase.QUEUED -> {
                        TextButton(onClick = { model.pause(id) }) { Text("Pause") }
                        TextButton(onClick = { model.remove(id) }) { Text("Remove") }
                    }
                    JobPhase.PAUSED, JobPhase.INTERRUPTED -> {
                        TextButton(onClick = { model.resume(id) }) { Text("Resume") }
                        TextButton(onClick = { model.cancel(id) }) { Text("Cancel") }
                    }
                    JobPhase.FAILED, JobPhase.CANCELLED -> {
                        TextButton(onClick = { model.resume(id) }) { Text("Retry") }
                        TextButton(onClick = { model.remove(id) }) { Text("Remove") }
                    }
                    else -> Unit
                }
                if (model.queue.items.size > 1) {
                    TextButton(onClick = { model.move(id, up = true) }) { Text("Up") }
                    TextButton(onClick = { model.move(id, up = false) }) { Text("Down") }
                }
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun ActiveProgress(activity: ComponentActivity, active: ActiveDownload) {
    if (active.stopping != null) {
        Text(if (active.stopping == StopKind.PAUSE) "Pausing…" else "Cancelling…")
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    val progress = active.describe(activity)
    Text(progress.text)
    val fraction = progress.fraction
    if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun HistoryScreen(activity: ComponentActivity, model: DownwindDownloadViewModel) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                model.notice?.let { Text(it) }
                if (model.queue.history.isEmpty()) Text("No completed downloads yet.")
                else Text("Removing an entry keeps the file.", style = MaterialTheme.typography.bodySmall)
            }
        }
        items(model.queue.history, key = { it.id }) { entry -> HistoryRow(activity, model, entry) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryRow(activity: ComponentActivity, model: DownwindDownloadViewModel, entry: HistoryEntry) {
    val missing = entry.id in model.missing
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(entry.title, style = MaterialTheme.typography.titleMedium)
        Text("${formatLabel(entry.format)} · ${size(activity, entry.bytes)}", style = MaterialTheme.typography.bodySmall)
        val completed = DateUtils.formatDateTime(activity, entry.completedAtMillis,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
        Text("Completed $completed", style = MaterialTheme.typography.bodySmall)
        Text(entry.displayName, style = MaterialTheme.typography.bodySmall)
        if (missing) Text("File missing. It was moved or deleted.")
        else if (!entry.verified) Text("This file could not be verified.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = !missing, onClick = {
                start(activity, model, Intent(Intent.ACTION_VIEW).setDataAndType(entry.uri.toUri(), entry.mimeType))
            }) { Text("Open") }
            TextButton(enabled = !missing, onClick = {
                val uri = entry.uri.toUri()
                val send = Intent(Intent.ACTION_SEND).setType(entry.mimeType).putExtra(Intent.EXTRA_STREAM, uri)
                // The chooser grants the receiving app read access through the clip data.
                send.clipData = ClipData.newRawUri(null, uri)
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                start(activity, model, Intent.createChooser(send, null))
            }) { Text("Share") }
            TextButton(onClick = { model.removeHistory(entry.id) }) { Text("Remove from history") }
        }
        HorizontalDivider()
    }
}

private fun start(activity: ComponentActivity, model: DownwindDownloadViewModel, intent: Intent) {
    try {
        activity.startActivity(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (_: ActivityNotFoundException) {
        model.openFailed()
    } catch (_: SecurityException) {
        model.openFailed()
    }
}

private fun formatLabel(suffix: String) = YouTubeFormat.fromSuffix(suffix)?.label ?: suffix

private fun size(activity: ComponentActivity, bytes: Long) = Formatter.formatShortFileSize(activity, bytes)
