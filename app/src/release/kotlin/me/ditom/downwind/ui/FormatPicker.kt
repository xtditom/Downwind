package me.ditom.downwind.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import me.ditom.downwind.HomeViewModel
import me.ditom.downwind.R
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeListing
import me.ditom.downwind.presentation.Details
import me.ditom.downwind.presentation.FormatGroup
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.SizeKind
import me.ditom.downwind.presentation.averageKbps
import me.ditom.downwind.presentation.details
import me.ditom.downwind.presentation.formatGroups
import me.ditom.downwind.presentation.marksRecommended
import me.ditom.downwind.presentation.offersMoreOptions
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.presentation.sizeKind
import me.ditom.downwind.ui.components.LocalHaptics
import me.ditom.downwind.ui.components.SegmentedControl
import me.ditom.downwind.ui.components.SelectionMark
import me.ditom.downwind.ui.components.choiceRow
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens

internal enum class Kind { VIDEO, AUDIO }

/** Which of the two lists is shown. It opens on the preselected choice's kind and remembers where the user went. */
@Composable
internal fun rememberFormatKind(model: HomeViewModel, listing: YouTubeListing): MutableState<Kind> {
    val state = rememberSaveable(listing.videoId) {
        mutableStateOf(if (model.selected != null && model.selected?.videoCodec == null) Kind.AUDIO else Kind.VIDEO)
    }
    val formats = listing.metadata.formats
    if (formats.none { it.videoCodec != null }) state.value = Kind.AUDIO
    else if (formats.none { it.videoCodec == null }) state.value = Kind.VIDEO
    return state
}

/** Video or Audio only, where the listing has both. It stays put while the choices below it scroll. */
@Composable
internal fun FormatKindSelector(model: HomeViewModel, listing: YouTubeListing, kind: MutableState<Kind>) {
    val formats = listing.metadata.formats
    if (formats.any { it.videoCodec != null } && formats.any { it.videoCodec == null }) {
        SegmentedControl(
            options = Kind.entries,
            selected = kind.value,
            label = { stringResource(if (it == Kind.VIDEO) R.string.format_video else R.string.format_audio) },
            onSelect = { kind.value = it; model.selectKind(it == Kind.AUDIO) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * The choices of one listing and kind, grouped by quality. How much each row says follows the profile; the choices and
 * their order are the same in all three.
 */
@Composable
internal fun FormatList(model: HomeViewModel, listing: YouTubeListing, kind: Kind) {
    val experience = LocalExperience.current
    val spacing = Downwind.spacing
    val shown = details(experience.profile, model.temporaryAdvanced)
    val formats = listing.metadata.formats
    val (video, audio) = formatGroups(formats).partition { it.height != null }
    Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(spacing.s)) {
            (if (kind == Kind.VIDEO) video else audio).forEach { Group(model, it, shown) }
        }
        if (offersMoreOptions(experience.profile) && formats.any { !it.recommended }) {
            TextButton(onClick = model::toggleTemporaryAdvanced) {
                Text(stringResource(if (model.temporaryAdvanced) R.string.format_fewer else R.string.format_more))
            }
        }
    }
}

@Composable
private fun Group(model: HomeViewModel, group: FormatGroup, shown: Details) {
    val experience = LocalExperience.current
    val key = "${group.height}-${group.highFrameRate}"
    val expanded = shown.alternatives && key in model.expandedGroups
    val closed = group.collapsed(model.selected)
    val spacing = Downwind.spacing
    val marked = marksRecommended(shown, group.choices.size, closed.any { !it.recommended })
    closed.forEach { FormatRow(model, it, shown, marked) }
    val others = group.choices - closed.toSet()
    if (shown.alternatives && others.isNotEmpty()) {
        val motion = experience.motion
        val millis = motionMillis(MotionTokens.EXPANDABLE, motion)
        val animates = motion != MotionLevel.NONE
        AnimatedVisibility(
            expanded,
            enter = if (animates) expandVertically(tween(millis)) + fadeIn(tween(millis)) else expandVertically(tween(0)),
            exit = if (animates) shrinkVertically(tween(millis)) + fadeOut(tween(millis)) else shrinkVertically(tween(0)),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) { others.forEach { FormatRow(model, it, shown, marked) } }
        }
        val name = if (group.height == null) stringResource(R.string.format_audio_group)
        else qualityName(group.height, group.highFrameRate, group.choices.first().fps, experience.terminology)
        TextButton(onClick = { model.toggleGroup(key) }) {
            Text(
                if (expanded) stringResource(R.string.format_hide_other, name)
                else stringResource(R.string.format_other, name, others.size),
            )
        }
    }
}

@Composable
private fun FormatRow(model: HomeViewModel, format: YouTubeFormat, shown: Details, markRecommended: Boolean) {
    val selected = model.selected == format
    val terminology = LocalExperience.current.terminology
    val haptics = LocalHaptics.current
    val spacing = Downwind.spacing
    Row(
        Modifier.fillMaxWidth()
            .choiceRow(selected)
            .selectable(selected = selected, role = Role.RadioButton, onClick = { haptics.tick(); model.select(format) })
            .heightIn(min = 56.dp)
            .padding(horizontal = spacing.m, vertical = spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        SelectionMark(selected)
        Column(Modifier.weight(1f)) {
            Text(formatTitle(format, terminology), style = MaterialTheme.typography.titleSmall)
            Hint(sizeText(format))
            // A choice that is not the recommended one needs its codecs to be told apart from it.
            if (shown.codecs || !format.recommended) Hint(codecLine(format))
            if (!format.playable) Unplayable(stringResource(R.string.format_unplayable))
        }
        // Only where there is something to compare with; see marksRecommended.
        if (format.recommended && markRecommended) {
            Text(
                stringResource(R.string.format_recommended),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** "About 145 MB" for a merged or rewrapped file, the plain size only when it is exactly known. */
@Composable
internal fun sizeText(format: YouTubeFormat): String = when (sizeKind(format)) {
    SizeKind.EXACT -> fileSize(format.bytes)
    SizeKind.ABOUT -> stringResource(R.string.size_about, fileSize(format.bytes))
    SizeKind.UNKNOWN -> stringResource(R.string.size_unknown)
}

@Composable
internal fun Unplayable(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** Full's grouped technical information about the selected choice. */
@Composable
internal fun TechnicalDetails(listing: YouTubeListing, format: YouTubeFormat, showCodecs: Boolean = true) {
    var open by rememberSaveable { mutableStateOf(false) }
    ExpandableSection(stringResource(R.string.format_technical), open, { open = !open }) {
        if (showCodecs) Hint(codecLine(format))
        val ids = listing.streamIds(format)
        if (ids.isNotEmpty()) Hint(stringResource(R.string.format_stream_ids, ids.joinToString(" + ")))
        averageKbps(format.bytes, listing.metadata.durationSeconds)?.let {
            Hint(stringResource(R.string.format_bitrate, it))
        }
        Hint(stringResource(R.string.format_media_type, format.mimeType))
        Hint(stringResource(R.string.format_bytes, format.bytes))
    }
}
