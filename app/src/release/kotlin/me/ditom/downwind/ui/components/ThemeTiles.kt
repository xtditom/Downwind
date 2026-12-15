package me.ditom.downwind.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.ditom.downwind.R
import me.ditom.downwind.ThemeChoice
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.Palette
import me.ditom.downwind.ui.theme.Radii
import me.ditom.downwind.ui.theme.ThemeKind
import me.ditom.downwind.SystemDarkChoice

private fun ThemeChoice.labelRes() = when (this) {
    ThemeChoice.SYSTEM -> R.string.theme_system_short
    ThemeChoice.LIGHT -> R.string.theme_light
    ThemeChoice.DARK -> R.string.theme_dark
    ThemeChoice.OLED -> R.string.theme_oled
}

/**
 * System, Light, Dark and OLED black as tiles, two by two (four in a row on a wide window). Each tile draws a small
 * schematic screen in that theme's own neutrals and the current accent: System is Light and Dark split along a
 * diagonal. The chosen tile has a heavier outline and a check, so it does not rely on colour.
 */
@Composable
internal fun ThemeTiles(
    selected: ThemeChoice, darkLook: SystemDarkChoice, onSelect: (ThemeChoice) -> Unit, modifier: Modifier = Modifier,
) {
    val haptics = LocalHaptics.current
    val gap = Downwind.spacing.s
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= WideTiles) 4 else 2
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(gap)) {
            ThemeChoice.entries.chunked(columns).forEach { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    line.forEach { choice ->
                        ThemeTile(choice, darkLook, choice == selected, Modifier.weight(1f)) {
                            if (choice != selected) haptics.tick()
                            onSelect(choice)
                        }
                    }
                }
            }
        }
    }
}

private val WideTiles: Dp = 560.dp

@Composable
private fun ThemeTile(
    choice: ThemeChoice, darkLook: SystemDarkChoice, selected: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radii.medium)
    val edge = if (selected) scheme.onSurface else Downwind.colors.hairline
    val accent = scheme.primary
    val colors = Downwind.colors
    val light = colors.previewPalette(ThemeKind.LIGHT)
    val dark = colors.previewPalette(ThemeKind.DARK)
    val oled = colors.previewPalette(ThemeKind.OLED)
    // What the tile draws: one screen, or for System the light one and the chosen dark look.
    val screens = when (choice) {
        ThemeChoice.LIGHT -> light to null
        ThemeChoice.DARK -> dark to null
        ThemeChoice.OLED -> oled to null
        ThemeChoice.SYSTEM -> light to if (darkLook == SystemDarkChoice.OLED) oled else dark
    }
    Column(
        modifier.heightIn(min = 48.dp).clip(shape).background(scheme.surface)
            .border(if (selected) Borders.focus + colors.selectionBoost else Borders.hairline, edge, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(Modifier.fillMaxWidth().height(52.dp)) { drawSchematic(screens.first, screens.second, accent) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s)) {
            Text(
                stringResource(choice.labelRes()), style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f), maxLines = 2,
            )
            SelectionMark(selected)
        }
    }
}

private fun DrawScope.drawSchematic(screen: Palette, dark: Palette?, accent: Color) {
    drawScreen(screen, accent)
    if (dark == null) return
    // The lower-right half of the diagonal shows the dark theme.
    val half = Path().apply {
        moveTo(size.width, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }
    clipPath(half) { drawScreen(dark, accent) }
}

/** A tiny Home: a bar, two lines of text, a button in the accent and a floating dock. Plain rectangles only. */
private fun DrawScope.drawScreen(p: Palette, accent: Color) {
    val w = size.width
    val h = size.height
    val round = 5.dp.toPx()
    drawRoundRect(Color(p.background), size = size, cornerRadius = CornerRadius(round))
    drawRoundRect(Color(p.hairline), size = size, cornerRadius = CornerRadius(round), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
    val pad = w * 0.08f
    // Title bar.
    drawRoundRect(Color(p.text), Offset(pad, h * 0.12f), Size(w * 0.28f, h * 0.09f), CornerRadius(2.dp.toPx()))
    // Two text lines.
    drawRoundRect(Color(p.textMuted), Offset(pad, h * 0.32f), Size(w * 0.62f, h * 0.07f), CornerRadius(2.dp.toPx()))
    drawRoundRect(Color(p.textMuted), Offset(pad, h * 0.45f), Size(w * 0.44f, h * 0.07f), CornerRadius(2.dp.toPx()))
    // The accent button.
    drawRoundRect(accent, Offset(pad, h * 0.60f), Size(w * 0.34f, h * 0.15f), CornerRadius(3.dp.toPx()))
    // The dock.
    val dock = Size(w * 0.5f, h * 0.15f)
    val dockTop = Offset((w - dock.width) / 2f, h * 0.82f)
    drawRoundRect(Color(p.surface), dockTop, dock, CornerRadius(dock.height / 2f))
    drawRoundRect(Color(p.outline), dockTop, dock, CornerRadius(dock.height / 2f), style = androidx.compose.ui.graphics.drawscope.Stroke(0.8.dp.toPx()))
    val dot = dock.height * 0.22f
    for (i in 0..2) {
        drawCircle(
            if (i == 0) Color(p.text) else Color(p.textMuted),
            dot, Offset(dockTop.x + dock.width * (0.22f + 0.28f * i), dockTop.y + dock.height / 2f),
        )
    }
}
