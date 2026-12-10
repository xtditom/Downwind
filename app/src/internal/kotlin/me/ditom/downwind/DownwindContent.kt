package me.ditom.downwind

import android.content.ActivityNotFoundException
import android.content.Intent
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import java.util.Locale
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.transfer.TransferRole

@Composable
internal fun DownwindContent(activity: ComponentActivity, modifier: Modifier) {
    val model = remember(activity) { ViewModelProvider(activity)[DownwindDownloadViewModel::class.java] }
    val focus = LocalFocusManager.current
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Downwind", style = MaterialTheme.typography.headlineMedium)
        Text("Internal build · download only videos you are allowed to")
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
            Column(Modifier.selectableGroup()) {
                metadata.formats.forEach { format ->
                    val selected = model.selected == format
                    Row(
                        Modifier.fillMaxWidth().selectable(
                            selected = selected,
                            enabled = !model.busy && model.canDownload,
                            role = Role.RadioButton,
                            onClick = { model.select(format) },
                        ).padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = selected, onClick = null, enabled = !model.busy && model.canDownload)
                        Text(format.label)
                    }
                }
            }
            if (metadata.formats.isNotEmpty()) {
                Button(enabled = !model.busy && model.canDownload, onClick = model::download) { Text("Download") }
            }
        }
        val update = model.update
        if (update != null) {
            DownloadProgress(activity, update)
        } else {
            model.message?.let { Text(it) }
            if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (model.busy) {
            OutlinedButton(enabled = !model.cancelling, onClick = model::cancel) { Text("Cancel") }
        }
        model.saved?.let { saved ->
            Button(onClick = {
                try {
                    activity.startActivity(Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(saved.uri, saved.mimeType)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    })
                } catch (_: ActivityNotFoundException) {
                    model.openFailed()
                } catch (_: SecurityException) {
                    model.openFailed()
                }
            }) { Text("Open file") }
        }

        HorizontalDivider()
        model.installedEngine?.let {
            Text("Engine: yt-dlp ${it.version}${if (it.bundled) " (bundled)" else " (updated)"}")
        }
        OutlinedButton(enabled = !model.busy, onClick = model::checkForUpdate) { Text("Check for engine update") }
        model.availableUpdate?.let { version ->
            Button(enabled = !model.busy, onClick = model::installUpdate) { Text("Install yt-dlp $version") }
        }
        if (model.installedEngine?.bundled == false) {
            OutlinedButton(enabled = !model.busy, onClick = model::rollbackEngine) { Text("Use earlier engine") }
        }
        model.engineMessage?.let { Text(it) }
    }
}

@Composable
private fun DownloadProgress(activity: ComponentActivity, update: DownloadUpdate) {
    val stage = when (update.stage) {
        DownloadStage.PREPARING -> "Preparing download…"
        DownloadStage.TRANSFERRING -> when (update.stream) {
            TransferRole.VIDEO_ONLY -> "Downloading video…"
            TransferRole.AUDIO_ONLY -> "Downloading audio…"
            else -> "Downloading…"
        }
        DownloadStage.VALIDATING -> "Checking media…"
        DownloadStage.PROCESSING -> "Preparing the playback file…"
        DownloadStage.PUBLISHING -> "Saving to Downloads…"
    }
    val bytes = update.progress
    val detail = if (bytes != null && update.stage == DownloadStage.TRANSFERRING) {
        val received = Formatter.formatShortFileSize(activity, bytes.downloadedBytes)
        bytes.totalBytes?.let { "$received / ${Formatter.formatShortFileSize(activity, it)}" } ?: received
    } else null
    Text(if (detail == null) stage else "$stage $detail")

    val fraction = when (update.stage) {
        DownloadStage.TRANSFERRING, DownloadStage.PUBLISHING ->
            bytes?.totalBytes?.takeIf { it > 0 }?.let { bytes.downloadedBytes.toFloat() / it }
        DownloadStage.PROCESSING -> update.processing?.let { processing ->
            processing.expectedMs?.takeIf { it > 0 }?.let { processing.processedMs.toFloat() / it }
        }
        else -> null
    }
    if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
}
