package me.ditom.downwind.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import me.ditom.downwind.AccentChoice
import me.ditom.downwind.R
import me.ditom.downwind.ui.theme.ColorMath
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.theme.swatchSeed

internal fun AccentChoice.nameRes() = when (this) {
    AccentChoice.AERO_BLUE -> R.string.accent_aero_blue
    AccentChoice.CYAN -> R.string.accent_cyan
    AccentChoice.EMERALD -> R.string.accent_emerald
    AccentChoice.VIOLET -> R.string.accent_violet
    AccentChoice.AMBER -> R.string.accent_amber
    AccentChoice.MONOCHROME -> R.string.accent_monochrome
    AccentChoice.CUSTOM -> R.string.accent_custom
}

/** The accent presets as round swatches, each a 48 dp target. The chosen one carries a check, not only a ring. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccentPicker(
    selected: AccentChoice,
    custom: Int?,
    dimmed: Boolean,
    onSelect: (AccentChoice) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHaptics.current
    FlowRow(
        modifier.fillMaxWidth().selectableGroup().alpha(if (dimmed) 0.45f else 1f),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AccentChoice.entries.forEach { choice ->
            val on = choice == selected
            val name = stringResource(choice.nameRes())
            val description = stringResource(R.string.accent_swatch, name)
            Box(
                Modifier.size(MinTouchTarget)
                    .selectable(selected = on, role = Role.RadioButton) {
                        if (!on) haptics.tick()
                        onSelect(choice)
                    }
                    .semantics { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                Swatch(choice, custom, on)
            }
        }
    }
}

@Composable
private fun Swatch(choice: AccentChoice, custom: Int?, selected: Boolean) {
    val text = MaterialTheme.colorScheme.onSurface
    val background = MaterialTheme.colorScheme.surface
    val outline = Downwind.colors.outline
    val seed = choice.swatchSeed(custom)
    Canvas(Modifier.size(36.dp)) {
        val radius = size.minDimension / 2 - 2.dp.toPx()
        val center = Offset(size.width / 2, size.height / 2)
        when {
            seed != null -> {
                drawCircle(Color(seed), radius, center)
                // A custom colour not yet chosen shows as an outlined "+" on Aero Blue's swatch.
                if (choice == AccentChoice.CUSTOM && custom == null) {
                    val plus = ColorMath.readableOn(seed)
                    val arm = radius * 0.45f
                    drawLine(Color(plus), center - Offset(arm, 0f), center + Offset(arm, 0f), 2.dp.toPx(), StrokeCap.Round)
                    drawLine(Color(plus), center - Offset(0f, arm), center + Offset(0f, arm), 2.dp.toPx(), StrokeCap.Round)
                }
            }
            else -> {
                // Monochrome: the theme's own ink and paper, half and half.
                drawCircle(background, radius, center)
                drawArc(text, 90f, 180f, true, center - Offset(radius, radius), Size(radius * 2, radius * 2))
                drawCircle(outline, radius, center, style = Stroke(1.dp.toPx()))
            }
        }
        if (selected) {
            // A ring marks the chosen swatch; coloured ones also carry a check, so colour is never the only cue.
            drawCircle(text, size.minDimension / 2 - 0.5.dp.toPx(), center, style = Stroke(2.dp.toPx()))
            if (seed != null && !(choice == AccentChoice.CUSTOM && custom == null)) {
                val check = Path().apply {
                    moveTo(center.x - radius * 0.38f, center.y + radius * 0.02f)
                    lineTo(center.x - radius * 0.08f, center.y + radius * 0.32f)
                    lineTo(center.x + radius * 0.42f, center.y - radius * 0.28f)
                }
                drawPath(
                    check, Color(ColorMath.readableOn(seed)),
                    style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}

/**
 * Picks a custom accent by hue or by `#RRGGBB`. The stored colour is exactly what is typed; the theme adjusts the
 * lightness it actually draws with so labels stay readable.
 */
@Composable
internal fun CustomAccentDialog(initial: Int, onApply: (Int) -> Unit, onDismiss: () -> Unit) {
    var hue by remember { mutableFloatStateOf(ColorMath.toHsl(initial).h) }
    var text by rememberSaveable { mutableStateOf(ColorMath.toHex(initial)) }
    val parsed = ColorMath.parseHex(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.custom_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier.size(48.dp).background(Color(parsed ?: initial), CircleShape),
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = {
                            text = it.take(7)
                            ColorMath.parseHex(text)?.let { c -> hue = ColorMath.toHsl(c).h }
                        },
                        label = { Text(stringResource(R.string.custom_hex)) },
                        singleLine = true,
                        isError = parsed == null,
                        supportingText = { if (parsed == null) Text(stringResource(R.string.custom_hex_error)) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(stringResource(R.string.custom_hue), style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = hue,
                    onValueChange = {
                        hue = it
                        text = ColorMath.toHex(ColorMath.fromHsl(it, 0.72f, 0.5f))
                    },
                    valueRange = 0f..360f,
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = parsed != null, onClick = { parsed?.let(onApply) }) {
                Text(stringResource(R.string.custom_apply))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.custom_cancel)) } },
    )
}
