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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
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
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.HomeViewModel
import me.ditom.downwind.Lookup
import me.ditom.downwind.R
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeListing
import me.ditom.downwind.presentation.details
import me.ditom.downwind.ui.components.Appear
import me.ditom.downwind.ui.components.PrimaryButton
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.theme.Radii

/**
 * Home: a link, a check, then what was found and what to choose. Check URL only looks the video up; nothing downloads
 * until the review is confirmed. After Start the app stays here and tells the shell, which shows the confirmation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreen(
    activity: ComponentActivity, model: HomeViewModel, preferences: AppPreferences, onAdded: () -> Unit,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val spacing = Downwind.spacing
    var typing by remember { mutableStateOf(false) }
    val add = { if (model.add()) onAdded() }
    // Ask once per download for the progress notification; the download starts whatever the answer.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { add() }
    val loading = model.lookup == Lookup.Loading
    val fetch = {
        focus.clearFocus()
        model.fetch()
    }
    val ready = model.lookup as? Lookup.Ready
    val selected = model.selected

    // The review keeps what it shows until it has slid away, even though adding clears the listing.
    var review by remember { mutableStateOf<Pair<YouTubeListing, YouTubeFormat>?>(null) }
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(model.confirming) {
        if (model.confirming && ready != null && selected != null) review = ready.listing to selected
        // The link was replaced or the listing dropped while the review was open: it has nothing left to confirm.
        else if (!model.confirming && !started) review = null
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.l, vertical = spacing.s),
            verticalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            LinkField(model, onTyping = { typing = it }, onGo = fetch)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
                // The clipboard is read here and nowhere else: only when this button is pressed.
                TextButton(onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    val item = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                    model.paste(item?.text ?: item?.uri?.toString())
                }) {
                    Icon(painterResource(R.drawable.ic_content_paste), null, Modifier.padding(end = 8.dp).size(18.dp))
                    Text(stringResource(R.string.home_paste))
                }
                PrimaryButton(
                    stringResource(R.string.home_check),
                    onClick = { fetch() },
                    enabled = !loading && model.url.isNotBlank(),
                    busy = loading,
                    busyText = stringResource(R.string.home_checking_button),
                    quiet = ready != null,
                    modifier = Modifier.weight(1f),
                )
            }
            model.message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            when (val lookup = model.lookup) {
                Lookup.Idle -> if (model.url.isBlank()) Hint(stringResource(R.string.home_hint))
                Lookup.Loading -> {
                    Text(stringResource(R.string.home_checking), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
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
        if (ready != null && selected != null) SelectionBar(model, selected)
        else if (preferences.tips && !loading) {
            HomeTip(
                activity, typing = typing, lookupActive = loading, listingShown = ready != null,
                modifier = Modifier.padding(horizontal = spacing.l).padding(bottom = spacing.m, top = spacing.xs),
            )
        }
    }

    review?.let { (listing, format) ->
        ReviewSheet(
            listing = listing, format = format,
            queued = model.queue.active != null || model.queue.waiting > 0,
            temporaryAdvanced = model.temporaryAdvanced,
            onStart = {
                started = true
                if (model.confirm()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else add()
                }
            },
            onCancel = {
                model.dismissConfirmation()
                review = null
            },
            onClosed = {
                review = null
                started = false
            },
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
private fun LinkField(model: HomeViewModel, onTyping: (Boolean) -> Unit, onGo: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radii.medium)
    OutlinedTextField(
        value = model.url,
        onValueChange = model::editUrl,
        label = { Text(stringResource(R.string.home_link_label)) },
        singleLine = true,
        shape = shape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = scheme.primary,
            unfocusedBorderColor = Downwind.colors.outline,
            focusedLabelColor = scheme.onSurfaceVariant,
            unfocusedLabelColor = scheme.onSurfaceVariant,
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            cursorColor = scheme.primary,
        ),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onGo() }),
        trailingIcon = if (model.url.isEmpty()) null else {
            {
                IconButton(onClick = model::clear) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.home_clear))
                }
            }
        },
        modifier = Modifier.fillMaxWidth().onFocusChanged { onTyping(it.isFocused) },
    )
}

/** What was found, then the choices. The header appears with a short fade; the formats are there at once. */
@Composable
private fun Video(model: HomeViewModel, listing: YouTubeListing) {
    val experience = LocalExperience.current
    val metadata = listing.metadata
    Appear(MotionTokens.METADATA_APPEAR, key = listing.videoId) { MediaHeader(listing, 120.dp) }
    if (metadata.formats.isEmpty()) {
        Text(stringResource(R.string.home_no_formats))
        return
    }
    val count = metadata.formats.size
    val options = pluralStringResource(R.plurals.format_count, count, count) +
        if (details(experience.profile, model.temporaryAdvanced).codecs) {
            " " + pluralStringResource(R.plurals.format_extracted, metadata.formatCount, metadata.formatCount)
        } else ""
    Hint(options)
    FormatPicker(model, listing)
}

/** The current choice and the way on, pinned above the dock so it never needs scrolling to. */
@Composable
private fun SelectionBar(model: HomeViewModel, selected: YouTubeFormat) {
    val spacing = Downwind.spacing
    val terminology = LocalExperience.current.terminology
    Row(
        Modifier.fillMaxWidth().padding(horizontal = spacing.l, vertical = spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Column(Modifier.weight(1f)) {
            Text(formatTitle(selected, terminology), style = MaterialTheme.typography.titleSmall)
            Hint(sizeText(selected))
        }
        PrimaryButton(
            stringResource(R.string.home_review),
            onClick = model::requestConfirmation,
            enabled = model.queue.ready,
        )
    }
}
