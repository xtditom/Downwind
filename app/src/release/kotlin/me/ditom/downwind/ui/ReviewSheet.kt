package me.ditom.downwind.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.ditom.downwind.R
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeListing
import me.ditom.downwind.presentation.details
import me.ditom.downwind.ui.components.PrimaryButton
import me.ditom.downwind.ui.components.Thumbnail
import me.ditom.downwind.ui.components.LocalThumbnailsEnabled
import me.ditom.downwind.ui.components.Appear
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens

/**
 * What is about to be downloaded, once, before it starts. Every profile sees the picture, title, quality, format,
 * size, destination and any warning; Advanced adds the codecs and frame rate, Full a section of stream details. Cancel
 * keeps the selection. Start closes the sheet at once, so a second tap has nothing to press.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReviewSheet(
    listing: YouTubeListing, format: YouTubeFormat, queued: Boolean, temporaryAdvanced: Boolean,
    onStart: () -> Unit, onCancel: () -> Unit, onClosed: () -> Unit,
) {
    val experience = LocalExperience.current
    val spacing = Downwind.spacing
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var leaving by remember { mutableStateOf(false) }
    val shown = details(experience.profile, temporaryAdvanced)
    val metadata = listing.metadata
    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = spacing.l).padding(bottom = spacing.l),
            verticalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            Text(
                stringResource(R.string.review_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Appear(MotionTokens.DOWNLOAD_CONFIRMATION) { MediaHeader(listing, 120.dp) }
            Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
                Fact(R.string.review_quality, formatQuality(format, experience.terminology))
                Fact(R.string.review_format, formatContainer(format))
                Fact(R.string.review_size, sizeText(format))
                Fact(R.string.review_saved, stringResource(R.string.review_saved_value))
                if (shown.codecs || !format.recommended) Fact(R.string.review_codecs, codecLine(format))
            }
            if (!format.playable) Unplayable(stringResource(R.string.format_unplayable_confirm))
            Hint(stringResource(R.string.home_allowed_note))
            if (experience.details.technical) TechnicalDetails(listing, format, showCodecs = false)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
                TextButton(onClick = { scope.launch { state.hide() }.invokeOnCompletion { onCancel() } }, enabled = !leaving) { Text(stringResource(R.string.home_cancel)) }
                PrimaryButton(
                    stringResource(if (queued) R.string.home_add else R.string.home_download),
                    onClick = {
                        leaving = true
                        onStart()
                        scope.launch {
                            state.hide()
                            onClosed()
                        }
                    },
                    enabled = !leaving,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun Fact(label: Int, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.m)) {
        Text(
            stringResource(label), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(88.dp),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** The picture (when allowed), the title and "channel · duration", for the listing on Home and in the review. */
@Composable
internal fun MediaHeader(listing: YouTubeListing, thumbnailWidth: androidx.compose.ui.unit.Dp) {
    val spacing = Downwind.spacing
    val metadata = listing.metadata
    val meta = listOfNotNull(metadata.channel, durationText(metadata.durationSeconds)).joinToString(" · ")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.m), verticalAlignment = androidx.compose.ui.Alignment.Top) {
        if (LocalThumbnailsEnabled.current) Thumbnail(listing.videoId, Modifier.width(thumbnailWidth))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(
                metadata.title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (meta.isNotEmpty()) Hint(meta)
        }
    }
}
