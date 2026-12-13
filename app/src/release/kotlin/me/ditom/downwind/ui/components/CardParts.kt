package me.ditom.downwind.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.ditom.downwind.R
import me.ditom.downwind.presentation.MediaKind
import me.ditom.downwind.presentation.QualityTier
import me.ditom.downwind.presentation.StoredFormat
import me.ditom.downwind.presentation.showsQualityBadge
import me.ditom.downwind.presentation.storedFormat
import me.ditom.downwind.ui.Hint
import me.ditom.downwind.ui.LocalExperience
import me.ditom.downwind.ui.fileSize
import me.ditom.downwind.ui.formatTitle
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.theme.Radii

/** A small picture of what the file is: a video (picture and play mark) or audio (a note). It also says so aloud. */
@Composable
internal fun MediaKindIcon(kind: MediaKind, modifier: Modifier = Modifier) {
    val video = kind == MediaKind.VIDEO
    Icon(
        painterResource(if (video) R.drawable.ic_media_video else R.drawable.ic_media_audio),
        stringResource(if (video) R.string.media_video else R.string.media_audio),
        modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** A compact, non-interactive quality name (4K, QHD, FHD, HD, SD, Low). The real resolution always stands beside it. */
@Composable
internal fun QualityBadge(tier: QualityTier, modifier: Modifier = Modifier) {
    Badge(
        stringResource(
            when (tier) {
                QualityTier.LOW -> R.string.format_quality_low
                QualityTier.SD -> R.string.format_quality_sd
                QualityTier.HD -> R.string.format_quality_hd
                QualityTier.FHD -> R.string.format_quality_fhd
                QualityTier.QHD -> R.string.format_quality_qhd
                QualityTier.UHD -> R.string.format_quality_uhd
            },
        ),
        Downwind.colors.accentStrong, modifier,
    )
}

/** "60 FPS", for the higher frame rates on Home. Neutral text, so that it ranks below the quality badge. */
@Composable
internal fun FpsBadge(fps: Int, modifier: Modifier = Modifier) {
    val spoken = pluralStringResource(R.plurals.format_fps_spoken, fps, fps)
    Badge(
        stringResource(R.string.format_fps_badge, fps), MaterialTheme.colorScheme.onSurfaceVariant,
        modifier.semantics { contentDescription = spoken },
    )
}

@Composable
private fun Badge(text: String, color: Color, modifier: Modifier) {
    val shape = RoundedCornerShape(Radii.small)
    Text(
        text,
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(Borders.hairline, Downwind.colors.hairline, shape)
            .padding(horizontal = Downwind.spacing.s, vertical = 2.dp),
        style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1,
    )
}

/**
 * The line that names what a card holds: the kind of media, the quality badge (friendly names only), then the real
 * resolution, container and size. Audio never states a resolution. A name this app did not write is shown as it is.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FormatMeta(suffix: String, bytes: Long, modifier: Modifier = Modifier) {
    val terminology = LocalExperience.current.terminology
    val stored = remember(suffix) { storedFormat(suffix) }
    FlowRow(
        modifier, horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s),
        verticalArrangement = Arrangement.spacedBy(Downwind.spacing.xs), itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (stored == null) {
            Hint("$suffix · ${fileSize(bytes)}")
            return@FlowRow
        }
        MediaKindIcon(stored.kind)
        if (showsQualityBadge(terminology, stored)) QualityBadge(checkNotNull(stored.tier))
        Hint(metaText(stored, terminology, bytes))
    }
}

@Composable
private fun metaText(stored: StoredFormat, terminology: me.ditom.downwind.Terminology, bytes: Long): String {
    val size = fileSize(bytes)
    return if (stored.kind == MediaKind.AUDIO) "${formatTitle(stored.format, terminology)} · $size"
    else listOfNotNull(stored.resolution, stored.container, size).joinToString(" · ")
}

/**
 * Technical lines kept out of the way until asked for: a row of at least 48 dp that says what it does and whether it is
 * open. Nothing is shown when there is nothing to disclose. [description] names the card for screen readers.
 */
@Composable
internal fun DetailsDisclosure(key: String, description: String, lines: List<String>, modifier: Modifier = Modifier) {
    if (lines.isEmpty()) return
    var open by rememberSaveable(key) { mutableStateOf(false) }
    val label = stringResource(if (open) R.string.card_details_hide else R.string.card_details)
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
                .toggleable(value = open, role = Role.Button, onValueChange = { open = it })
                .semantics { contentDescription = "$label: $description" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.xs),
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = Downwind.colors.accentStrong)
            Icon(
                painterResource(R.drawable.ic_expand), null, Modifier.size(18.dp).rotate(if (open) 180f else 0f),
                tint = Downwind.colors.accentStrong,
            )
        }
        if (open) Column(verticalArrangement = Arrangement.spacedBy(Downwind.spacing.xs)) { lines.forEach { Hint(it) } }
    }
}
