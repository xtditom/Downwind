package me.ditom.downwind.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale
import me.ditom.downwind.HomeViewModel
import me.ditom.downwind.Lookup
import me.ditom.downwind.R
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeMetadata

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeScreen(activity: ComponentActivity, model: HomeViewModel, onAdded: () -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val add = { if (model.add()) onAdded() }
    // Ask once per download for the progress notification; the download starts whatever the answer.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { add() }
    val loading = model.lookup == Lookup.Loading
    val fetch = {
        focus.clearFocus()
        model.fetch()
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = model.url,
            onValueChange = model::editUrl,
            label = { Text("YouTube link") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { fetch() }),
            trailingIcon = if (model.url.isEmpty()) null else {
                {
                    IconButton(onClick = model::clear) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = "Clear link")
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The clipboard is read here and nowhere else: only when this button is pressed.
            OutlinedButton(onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                val item = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                model.paste(item?.text ?: item?.uri?.toString())
            }) {
                Icon(painterResource(R.drawable.ic_content_paste), null, Modifier.padding(end = 8.dp).size(18.dp))
                Text("Paste")
            }
            Button(enabled = !loading && model.url.isNotBlank(), onClick = { fetch() }) {
                Text("Fetch video information")
            }
        }
        model.message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }

        when (val lookup = model.lookup) {
            Lookup.Idle -> if (model.url.isBlank()) {
                EmptyState(
                    "Add a video link",
                    "Paste a link, or share a video to Downwind from another app. Download only videos you are allowed to.",
                )
            }
            Lookup.Loading -> {
                Text("Fetching video information…", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedButton(onClick = model::cancelFetch) { Text("Cancel") }
            }
            is Lookup.Failed -> {
                Text(
                    lookup.message,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                OutlinedButton(onClick = { fetch() }) { Text("Retry") }
            }
            is Lookup.Ready -> Video(model, lookup.listing.metadata)
        }
    }

    val ready = model.lookup as? Lookup.Ready
    val selected = model.selected
    if (model.confirming && ready != null && selected != null) {
        val queued = model.queue.active != null || model.queue.waiting > 0
        val warning = if (selected.playable) "" else "\n\nThis device may not play this format."
        ConfirmDialog(
            title = if (queued) "Add to queue?" else "Download?",
            text = "${ready.listing.metadata.title}\n\n${selected.label} · ${fileSize(selected.bytes)}\n" +
                "Saved to Downloads/Downwind." + warning,
            confirm = if (queued) "Add to queue" else "Download",
            onConfirm = {
                if (model.confirm()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else add()
                }
            },
            onDismiss = model::dismissConfirmation,
            dismiss = "Cancel",
        )
    }
    model.offered?.let { offered ->
        ConfirmDialog(
            title = "Replace the link you entered?",
            text = "Current: ${model.url}\n\nShared: ${offered.url}",
            confirm = "Replace",
            onConfirm = model::acceptOffer,
            onDismiss = model::declineOffer,
            dismiss = "Keep current",
        )
    }
}

@Composable
private fun Video(model: HomeViewModel, metadata: YouTubeMetadata) {
    val duration = metadata.durationSeconds?.let {
        if (it >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", it / 3600, (it / 60) % 60, it % 60)
        else String.format(Locale.ROOT, "%d:%02d", it / 60, it % 60)
    }
    ItemCard {
        SectionTitle(metadata.title)
        val options = "${metadata.formats.size} download options from ${metadata.formatCount} formats"
        Hint(listOfNotNull(duration, options).joinToString(" · "))
    }
    if (metadata.formats.isEmpty()) {
        Text("This video has no formats supported by this build.")
        return
    }
    // The button stays above the choices, so it does not need scrolling to.
    model.selected?.let { Text("Selected: ${it.label} · ${fileSize(it.bytes)}") }
    Button(enabled = model.queue.ready && model.selected != null, onClick = model::requestConfirmation) {
        Text(if (model.queue.active != null || model.queue.waiting > 0) "Add to queue" else "Download")
    }
    // One choice per quality at first; other codecs on request.
    val shown = metadata.formats.filter { model.showAll || it.recommended || it == model.selected }
    Column(Modifier.selectableGroup()) {
        val (video, audio) = shown.partition { it.videoCodec != null }
        if (video.isNotEmpty()) SectionTitle("Video", Modifier.padding(top = 8.dp))
        video.forEach { FormatRow(model, it) }
        if (audio.isNotEmpty()) SectionTitle("Audio only", Modifier.padding(top = 8.dp))
        audio.forEach { FormatRow(model, it) }
    }
    if (metadata.formats.any { !it.recommended }) {
        TextButton(onClick = model::toggleShowAll) {
            Text(if (model.showAll) "Show fewer options" else "Show all codecs")
        }
    }
}

@Composable
private fun FormatRow(model: HomeViewModel, format: YouTubeFormat) {
    val selected = model.selected == format
    Row(
        Modifier.fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = { model.select(format) })
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column {
            Text("${format.label} · ${fileSize(format.bytes)}")
            if (!format.playable) Hint("This device may not play it")
        }
    }
}
