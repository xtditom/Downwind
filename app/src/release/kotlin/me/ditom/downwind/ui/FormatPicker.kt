package me.ditom.downwind.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.ditom.downwind.HomeViewModel
import me.ditom.downwind.R
import me.ditom.downwind.Terminology
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeListing
import me.ditom.downwind.presentation.Details
import me.ditom.downwind.presentation.FormatGroup
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.RowFact
import me.ditom.downwind.presentation.SizeKind
import me.ditom.downwind.presentation.audioNamesCodec
import me.ditom.downwind.presentation.averageKbps
import me.ditom.downwind.presentation.formatGroups
import me.ditom.downwind.presentation.fpsBadge
import me.ditom.downwind.presentation.homeBadge
import me.ditom.downwind.presentation.listingDetails
import me.ditom.downwind.presentation.marksRecommended
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.presentation.offersAllDownloads
import me.ditom.downwind.presentation.rowFacts
import me.ditom.downwind.presentation.sizeBelowName
import me.ditom.downwind.presentation.sizeKind
import me.ditom.downwind.ui.components.FpsBadge
import me.ditom.downwind.ui.components.LocalHaptics
import me.ditom.downwind.ui.components.QualityBadge
import me.ditom.downwind.ui.components.SegmentedControl
import me.ditom.downwind.ui.components.SelectionMark
import me.ditom.downwind.ui.components.choiceRow
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.components.ControlShapes
import me.ditom.downwind.ui.components.shapedSelectable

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
 * The choices of one listing and kind, from the highest quality down, with no headings. Which choices are listed, what
 * opens them up and how much each row says follow the profile, and "Show all available downloads" below them.
 */
@Composable
internal fun FormatList(model: HomeViewModel, listing: YouTubeListing, kind: Kind) {
    val profile = LocalExperience.current.profile
    val shown = listingDetails(profile, model.showAll)
    val spacing = Downwind.spacing
    val groups = remember(listing) { formatGroups(listing.metadata.formats) }
    val ofKind = groups.filter { (it.height != null) == (kind == Kind.VIDEO) }
    Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
        // In a complete list a wider gap keeps the variants of one quality visibly together.
        Column(
            Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(if (shown.completeList) spacing.m else spacing.s),
        ) {
            ofKind.forEach { group -> key(group.height, group.frameRate) { QualityRows(model, listing, group, shown) } }
        }
        // Offered only where the complete list holds more than the curated one.
        if (offersAllDownloads(profile) && (model.showAll || ofKind.any { it.choices.size > it.curated.size })) {
            TextButton(onClick = model::toggleShowAll, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(if (model.showAll) R.string.format_show_fewer else R.string.format_show_all))
            }
        }
    }
}

/** One quality: its listed choices and, where the profile has it, the disclosure with the others. */
@Composable
private fun QualityRows(
    model: HomeViewModel, listing: YouTubeListing, group: FormatGroup, shown: Details,
) {
    val experience = LocalExperience.current
    val spacing = Downwind.spacing
    val curated = group.curated
    val row: @Composable (YouTubeFormat) -> Unit = { format ->
        FormatRow(
            model, format, listing.metadata.durationSeconds, shown, curated = format in curated,
            recommended = marksRecommended(shown, format, group.choices),
        )
    }
    val key = "${group.height}-${group.frameRate}"
    val open = shown.otherFormats && key in model.expandedGroups
    val disclosure = if (shown.otherFormats) group.disclosure(open, model.kept.all) else null
    Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
        (disclosure?.above ?: group.listed(shown.completeList, model.kept.all)).forEach { row(it) }
        // Nothing to disclose where every choice of the quality is already in sight.
        if (disclosure == null || disclosure.inside.isEmpty()) return@Column
        val millis = motionMillis(MotionTokens.EXPANDABLE, experience.motion)
        val animates = experience.motion != MotionLevel.NONE
        AnimatedVisibility(
            open,
            enter = if (animates) expandVertically(tween(millis)) + fadeIn(tween(millis)) else expandVertically(tween(0)),
            exit = if (animates) shrinkVertically(tween(millis)) + fadeOut(tween(millis)) else shrinkVertically(tween(0)),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) { disclosure.inside.forEach { row(it) } }
        }
        val name = if (group.height == null) stringResource(R.string.format_audio_group)
        else {
            // Home gives no name below SD, on a badge or here.
            val naming = if (homeBadge(group.height) == null) Terminology.TECHNICAL else experience.terminology
            qualityName(group.height, group.frameRate > 0, group.frameRate, naming)
        }
        TextButton(onClick = { model.toggleGroup(key) }) {
            Text(
                if (open) stringResource(R.string.format_hide_other, name)
                else stringResource(R.string.format_other, name, disclosure.hidden),
            )
        }
    }
}

@Composable
private fun FormatRow(
    model: HomeViewModel, format: YouTubeFormat, durationSeconds: Long?, shown: Details, curated: Boolean,
    recommended: Boolean,
) {
    val selected = model.selected == format
    val terminology = LocalExperience.current.terminology
    val haptics = LocalHaptics.current
    val spacing = Downwind.spacing
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val below = sizeBelowName(maxWidth.value, LocalDensity.current.fontScale)
        Row(
            Modifier.fillMaxWidth()
                .choiceRow(selected)
                .shapedSelectable(selected, ControlShapes.medium, role = Role.RadioButton, onClick = { haptics.tick(); model.select(format) })
                .heightIn(min = MinTouchTarget)
                .padding(horizontal = spacing.m, vertical = spacing.xs + 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            SelectionMark(selected)
            Column(Modifier.weight(1f)) {
                ChoiceName(format, terminology, audioNamesCodec(shown))
                val facts = rowFacts(shown, format, curated).map { fact ->
                    when (fact) {
                        RowFact.CODECS -> cardCodecs(format, detail = false)
                        RowFact.BITRATE -> averageKbps(format.bytes, durationSeconds)
                            ?.let { stringResource(R.string.format_bitrate_about, it) }
                    }
                }.filterNotNull()
                if (facts.isNotEmpty()) Hint(facts.joinToString(" · "))
                if (!format.playable) Unplayable(stringResource(R.string.format_unplayable))
                if (below) ChoiceSize(format, recommended, Modifier.align(Alignment.End))
            }
            if (!below) ChoiceSize(format, recommended, Modifier)
        }
    }
}

/** "1080p60 · MP4" or the audio's name, with the quality and frame-rate badges in front for friendly presentation. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceName(format: YouTubeFormat, terminology: Terminology, namesCodec: Boolean) {
    val height = format.height?.takeIf { format.videoCodec != null }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Downwind.spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (height != null && terminology == Terminology.FRIENDLY) {
            homeBadge(height)?.let { QualityBadge(it) }
            fpsBadge(format.fps)?.let { FpsBadge(it) }
        }
        // The badges stand for the quality's name, so the text is the plain resolution and container.
        Text(formatTitle(format, Terminology.TECHNICAL, namesCodec), style = MaterialTheme.typography.titleSmall)
    }
}

/** The size at the end of a row, with "Recommended" under it where that tells choices apart. */
@Composable
private fun ChoiceSize(format: YouTubeFormat, recommended: Boolean, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.End) {
        SizeLabel(format)
        if (recommended) {
            Text(
                stringResource(R.string.format_recommended),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** "≈ 145 MB" for a merged or rewrapped file, the plain size only when it is exactly known. It is read as words. */
@Composable
internal fun SizeLabel(
    format: YouTubeFormat, modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall, color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val kind = sizeKind(format)
    val text = when (kind) {
        SizeKind.EXACT -> fileSize(format.bytes)
        SizeKind.ABOUT -> stringResource(R.string.size_about, fileSize(format.bytes))
        SizeKind.UNKNOWN -> stringResource(R.string.size_unknown)
    }
    val spoken = if (kind == SizeKind.ABOUT) stringResource(R.string.size_about_spoken, fileSize(format.bytes)) else text
    Text(
        text, modifier.semantics { contentDescription = spoken }, style = style, color = color, maxLines = 1,
    )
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
