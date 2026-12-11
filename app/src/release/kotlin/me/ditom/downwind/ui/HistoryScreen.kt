package me.ditom.downwind.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import me.ditom.downwind.LibraryViewModel
import me.ditom.downwind.R
import me.ditom.downwind.download.HistoryEntry
import me.ditom.downwind.engine.YouTubeFormat

@Composable
internal fun HistoryScreen(activity: ComponentActivity, model: LibraryViewModel) {
    // Another app can move or delete a file while this one is away. Adding the observer also checks now.
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) model.refreshFiles()
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val history = remember(model.queue.history) { model.queue.history.sortedByDescending { it.completedAtMillis } }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!model.queue.ready) item { Text("Loading the history…") }
        else if (history.isEmpty()) item { EmptyState("No downloads yet", "Completed downloads appear here.") }
        items(history, key = { it.id }) { entry ->
            HistoryRow(activity, model, entry) { removing = entry.id }
        }
    }
    history.firstOrNull { it.id == removing }?.let { entry ->
        ConfirmDialog(
            title = "Remove from history?",
            text = "${entry.title}\n\nOnly this record is removed. The file stays in Downloads/Downwind.",
            confirm = "Remove",
            onConfirm = {
                removing = null
                model.removeHistory(entry.id)
            },
            onDismiss = { removing = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryRow(activity: ComponentActivity, model: LibraryViewModel, entry: HistoryEntry, onRemove: () -> Unit) {
    val missing = entry.id in model.missing
    val experience = LocalExperience.current
    ItemCard {
        SectionTitle(entry.title)
        Hint("${storedTitle(entry.format, experience.terminology)} · ${fileSize(entry.bytes)}")
        if (experience.details.codecs) YouTubeFormat.fromSuffix(entry.format)?.let { Hint(codecLine(it)) }
        Hint("Completed ${dateTime(entry.completedAtMillis)}")
        Hint(entry.displayName)
        if (experience.details.technical) Hint(stringResource(R.string.format_media_type, entry.mimeType))
        if (missing) Text("File missing. It was moved or deleted.", color = MaterialTheme.colorScheme.error)
        else if (!entry.verified) Text("This file could not be verified.", color = MaterialTheme.colorScheme.error)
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
            TextButton(onClick = onRemove) { Text("Remove from history") }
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
