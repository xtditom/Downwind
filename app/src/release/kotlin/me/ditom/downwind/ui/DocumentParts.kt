package me.ditom.downwind.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.ditom.downwind.R
import me.ditom.downwind.ui.components.hairlineCard
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.theme.Radii
import me.ditom.downwind.ui.components.ControlShapes
import me.ditom.downwind.ui.components.shapedClickable

/*
 * Small parts shared by the Download Engine page, About, Privacy Policy and Licenses, so they read as one family with
 * Settings: neutral hairline panels, plain text status pills, quiet icon tiles. Nothing here knows the experience profile.
 */

/** The frame of a document-like page: a scrolling column at a readable width with the page margin and group gap of the density. */
@Composable
internal fun DocumentPage(
    title: String,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) = SettingsPage(title, scroll, content)

/** A neutral panel with a hairline edge, as in Settings. */
@Composable
internal fun InfoPanel(
    modifier: Modifier = Modifier,
    gap: Dp = Downwind.spacing.s,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().hairlineCard(RoundedCornerShape(Radii.medium)).padding(Downwind.spacing.m),
        verticalArrangement = Arrangement.spacedBy(gap),
        content = content,
    )
}

/** A word-only pill for a status or a kind. It never relies on colour, so it reads the same on every theme. */
@Composable
internal fun TextPill(text: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Radii.small)
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(Borders.hairline, Downwind.colors.hairline, shape)
            .padding(horizontal = Downwind.spacing.s, vertical = Downwind.spacing.xs),
    )
}

/** Pills side by side, wrapping onto a second line when a large font leaves no room, so a pill is never broken mid-word. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PillRow(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s),
        verticalArrangement = Arrangement.spacedBy(Downwind.spacing.s),
    ) { content() }
}

/** A label above its value; stacked, so a large font never squeezes either. */
@Composable
internal fun DetailRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** The square monochrome tile that carries an icon in a row, as in the Settings directory. */
@Composable
internal fun IconTile(icon: Int) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(Radii.small)).background(scheme.onSurface.copy(alpha = 0.07f)),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), null, Modifier.size(22.dp), tint = scheme.onSurface) }
}

/**
 * A row of a [InfoPanel] group that opens something: an icon tile, a title, a line about it, an optional status pill and a
 * trailing mark (a chevron for a page of the app, an external-link mark for the browser). The whole row is one 48 dp target
 * that TalkBack reads as [description].
 */
@Composable
internal fun LinkRow(
    icon: Int,
    title: String,
    text: String,
    description: String,
    trailing: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    status: String? = null,
) {
    val spacing = Downwind.spacing
    Row(
        modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
            .shapedClickable(ControlShapes.small, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = spacing.m, vertical = spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        IconTile(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Hint(text)
            status?.let { TextPill(it) }
        }
        Icon(
            painterResource(trailing), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Rows with a hairline between them, in one panel with no inner padding of its own. */
@Composable
internal fun RowGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().hairlineCard(RoundedCornerShape(Radii.medium)), content = content)
}

@Composable
internal fun RowDivider() = HorizontalDivider(color = Downwind.colors.hairline)
