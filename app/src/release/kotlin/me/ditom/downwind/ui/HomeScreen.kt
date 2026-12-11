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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.HomeViewModel
import me.ditom.downwind.Lookup
import me.ditom.downwind.R
import me.ditom.downwind.engine.YouTubeListing
import me.ditom.downwind.presentation.details

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeScreen(
    activity: ComponentActivity, model: HomeViewModel, preferences: AppPreferences, onAdded: () -> Unit,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var typing by remember { mutableStateOf(false) }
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
            label = { Text(stringResource(R.string.home_link_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { fetch() }),
            trailingIcon = if (model.url.isEmpty()) null else {
                {
                    IconButton(onClick = model::clear) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.home_clear))
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().onFocusChanged { typing = it.isFocused },
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            // The clipboard is read here and nowhere else: only when this button is pressed.
            TextButton(onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                val item = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                model.paste(item?.text ?: item?.uri?.toString())
            }) {
                Icon(painterResource(R.drawable.ic_content_paste), null, Modifier.padding(end = 8.dp).size(18.dp))
                Text(stringResource(R.string.home_paste))
            }
            Button(enabled = !loading && model.url.isNotBlank(), onClick = { fetch() }) {
                Text(stringResource(R.string.home_check))
            }
        }
        model.message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }

        when (val lookup = model.lookup) {
            Lookup.Idle -> {
                if (model.url.isBlank()) Hint(stringResource(R.string.home_hint))
                if (preferences.tips) TipsCard(activity, interacting = typing) { preferences.tips = false }
            }
            Lookup.Loading -> {
                Text(
                    stringResource(R.string.home_checking),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedButton(onClick = model::cancelFetch) { Text(stringResource(R.string.home_cancel)) }
            }
            is Lookup.Failed -> {
                Text(
                    lookup.message,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                OutlinedButton(onClick = { fetch() }) { Text(stringResource(R.string.home_retry)) }
            }
            is Lookup.Ready -> Video(model, lookup.listing)
        }
    }

    val ready = model.lookup as? Lookup.Ready
    val selected = model.selected
    if (model.confirming && ready != null && selected != null) {
        val experience = LocalExperience.current
        val queued = model.queue.active != null || model.queue.waiting > 0
        val codecs = details(experience.profile, model.temporaryAdvanced).codecs || !selected.recommended
        val lines = listOfNotNull(
            "${formatTitle(selected, experience.terminology)} · ${fileSize(selected.bytes)}",
            if (codecs) codecLine(selected) else null,
            stringResource(R.string.home_saved_to),
        ).joinToString("\n")
        val warning = if (selected.playable) "" else "\n\n" + stringResource(R.string.format_unplayable_confirm)
        ConfirmDialog(
            title = stringResource(if (queued) R.string.home_confirm_add else R.string.home_confirm_download),
            text = "${ready.listing.metadata.title}\n\n$lines$warning",
            confirm = stringResource(if (queued) R.string.home_add else R.string.home_download),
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
            dismiss = stringResource(R.string.home_cancel),
        )
    }
    model.offered?.let { offered ->
        ConfirmDialog(
            title = stringResource(R.string.home_replace_title),
            text = stringResource(R.string.home_replace_text, model.url, offered.url),
            confirm = stringResource(R.string.home_replace),
            onConfirm = model::acceptOffer,
            onDismiss = model::declineOffer,
            dismiss = stringResource(R.string.home_keep),
        )
    }
}

@Composable
private fun Video(model: HomeViewModel, listing: YouTubeListing) {
    val experience = LocalExperience.current
    val metadata = listing.metadata
    val duration = metadata.durationSeconds?.let {
        if (it >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", it / 3600, (it / 60) % 60, it % 60)
        else String.format(Locale.ROOT, "%d:%02d", it / 60, it % 60)
    }
    ItemCard {
        SectionTitle(metadata.title)
        val count = metadata.formats.size
        val options = pluralStringResource(R.plurals.format_count, count, count) +
            if (details(experience.profile, model.temporaryAdvanced).codecs) {
                " " + pluralStringResource(R.plurals.format_extracted, metadata.formatCount, metadata.formatCount)
            } else ""
        Hint(listOfNotNull(duration, options).joinToString(" · "))
    }
    if (metadata.formats.isEmpty()) {
        Text(stringResource(R.string.home_no_formats))
        return
    }
    // The button stays above the choices, so it does not need scrolling to.
    model.selected?.let { selected ->
        Text(
            stringResource(
                R.string.home_selected, formatTitle(selected, experience.terminology), fileSize(selected.bytes),
            ),
        )
        if (!selected.playable) Unplayable(stringResource(R.string.format_unplayable))
    }
    val queued = model.queue.active != null || model.queue.waiting > 0
    Button(enabled = model.queue.ready && model.selected != null, onClick = model::requestConfirmation) {
        Text(stringResource(if (queued) R.string.home_add else R.string.home_download))
    }
    if (experience.details.technical) model.selected?.let { TechnicalDetails(listing, it) }
    FormatPicker(model, listing)
}
