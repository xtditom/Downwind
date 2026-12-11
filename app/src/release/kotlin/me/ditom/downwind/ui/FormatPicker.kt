package me.ditom.downwind.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.HomeViewModel
import me.ditom.downwind.R
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeListing
import me.ditom.downwind.presentation.Details
import me.ditom.downwind.presentation.FormatGroup
import me.ditom.downwind.presentation.averageKbps
import me.ditom.downwind.presentation.details
import me.ditom.downwind.presentation.formatGroups

/** The choices of one listing, grouped by quality. How much each row says follows the profile. */
@Composable
internal fun FormatPicker(model: HomeViewModel, listing: YouTubeListing) {
    val experience = LocalExperience.current
    val shown = details(experience.profile, model.temporaryAdvanced)
    val formats = listing.metadata.formats
    val groups = formatGroups(formats)
    Column(Modifier.selectableGroup()) {
        val (video, audio) = groups.partition { it.height != null }
        if (video.isNotEmpty()) SectionTitle(stringResource(R.string.format_video), Modifier.padding(top = 8.dp))
        video.forEach { Group(model, it, shown) }
        if (audio.isNotEmpty()) SectionTitle(stringResource(R.string.format_audio), Modifier.padding(top = 8.dp))
        audio.forEach { Group(model, it, shown) }
    }
    if (experience.profile == ExperienceProfile.SIMPLE && formats.any { !it.recommended }) {
        TextButton(onClick = model::toggleTemporaryAdvanced) {
            Text(stringResource(if (model.temporaryAdvanced) R.string.format_fewer else R.string.format_more))
        }
    }
}

@Composable
private fun Group(model: HomeViewModel, group: FormatGroup, shown: Details) {
    val experience = LocalExperience.current
    val key = "${group.height}-${group.highFrameRate}"
    val expanded = shown.alternatives && key in model.expandedGroups
    val closed = group.collapsed(model.selected)
    (if (expanded) group.choices else closed).forEach { FormatRow(model, it, shown) }
    val others = group.choices.size - closed.size
    if (shown.alternatives && others > 0) {
        val height = group.height
        val name = if (height == null) stringResource(R.string.format_audio_group)
        else qualityName(height, group.highFrameRate, group.choices.first().fps, experience.terminology)
        TextButton(onClick = { model.toggleGroup(key) }) {
            Text(
                if (expanded) stringResource(R.string.format_hide_other, name)
                else stringResource(R.string.format_other, name, others),
            )
        }
    }
}

@Composable
private fun FormatRow(model: HomeViewModel, format: YouTubeFormat, shown: Details) {
    val selected = model.selected == format
    val terminology = LocalExperience.current.terminology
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
            Text("${formatTitle(format, terminology)} · ${fileSize(format.bytes)}")
            // A choice that is not the recommended one needs its codecs to be told apart from it.
            if (shown.codecs || !format.recommended) Hint(codecLine(format))
            if (!format.playable) Unplayable(stringResource(R.string.format_unplayable))
        }
    }
}

@Composable
internal fun Unplayable(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** Full's grouped technical information about the selected choice. */
@Composable
internal fun TechnicalDetails(listing: YouTubeListing, format: YouTubeFormat) {
    var open by rememberSaveable { mutableStateOf(false) }
    ExpandableSection(stringResource(R.string.format_technical), open, { open = !open }) {
        Hint(codecLine(format))
        val ids = listing.streamIds(format)
        if (ids.isNotEmpty()) Hint(stringResource(R.string.format_stream_ids, ids.joinToString(" + ")))
        averageKbps(format.bytes, listing.metadata.durationSeconds)?.let {
            Hint(stringResource(R.string.format_bitrate, it))
        }
        Hint(stringResource(R.string.format_media_type, format.mimeType))
        Hint(stringResource(R.string.format_bytes, format.bytes))
    }
}
