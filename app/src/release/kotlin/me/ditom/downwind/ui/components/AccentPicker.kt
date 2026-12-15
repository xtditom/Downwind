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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Radii
import me.ditom.downwind.ui.theme.deriveAccent
import kotlin.math.roundToInt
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
    AccentChoice.LIME -> R.string.accent_lime
    AccentChoice.ROSE -> R.string.accent_rose
    AccentChoice.AMBER -> R.string.accent_amber
    AccentChoice.MONOCHROME -> R.string.accent_monochrome
    AccentChoice.CUSTOM -> R.string.accent_custom
}

/**
 * The accent presets as ribbon tiles: two flowing strokes in the colour, with its name below. Each tile is at least 48 dp
 * tall. The chosen one has a heavier outline and a check, so the choice is not carried by colour alone. With gradient
 * accents on, each stroke runs from its colour into its neighbour's; with them off the strokes are flat.
 */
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
    val gap = Downwind.spacing.s
    // The tile grows with the font size so that the longest name, "Monochrome", is always read whole.
    val tileWidth = maxOf(RibbonTileWidth, (RibbonLabelDp * LocalDensity.current.fontScale + RibbonTilePadding * 2).dp)
    FlowRow(
        modifier.fillMaxWidth().selectableGroup().alpha(if (dimmed) 0.45f else 1f),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        AccentChoice.entries.forEach { choice ->
            val on = choice == selected
            val scheme = MaterialTheme.colorScheme
            val shape = RoundedCornerShape(Radii.medium)
            Column(
                Modifier.width(tileWidth).heightIn(min = MinTouchTarget).clip(shape).background(scheme.surface)
                    .border(
                        if (on) Borders.focus + Downwind.colors.selectionBoost else Borders.hairline,
                        if (on) scheme.onSurface else Downwind.colors.hairline, shape,
                    )
                    .selectable(selected = on, role = Role.RadioButton) {
                        if (!on) haptics.tick()
                        onSelect(choice)
                    }
                    .padding(horizontal = RibbonTilePadding.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(28.dp)) {
                    Ribbon(choice, custom, Modifier.fillMaxSize())
                    if (on) CheckBadge(Modifier.align(Alignment.TopEnd))
                }
                Text(
                    stringResource(choice.nameRes()), style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private val RibbonTileWidth = 64.dp

/** Width of "Monochrome" in labelSmall at font scale 1, measured on the Infinix, and the tile's side padding. */
private const val RibbonLabelDp = 58f
private const val RibbonTilePadding = 4f

/** A small round check in the theme's own ink, drawn over the corner of the chosen tile. */
@Composable
private fun CheckBadge(modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    val paper = MaterialTheme.colorScheme.surface
    Canvas(modifier.size(16.dp)) {
        drawCircle(ink)
        val check = Path().apply {
            moveTo(size.width * 0.28f, size.height * 0.52f)
            lineTo(size.width * 0.44f, size.height * 0.68f)
            lineTo(size.width * 0.74f, size.height * 0.34f)
        }
        drawPath(check, paper, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * Two flowing strokes in an accent. Each is a cubic curve across the tile, the second the first moved down and a little
 * along its hue. Monochrome uses the theme's ink and its muted ink; an unchosen Custom shows faint Aero Blue with a plus.
 */
@Composable
internal fun Ribbon(choice: AccentChoice, custom: Int?, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val gradients = Downwind.colors.gradients
    val seed = choice.swatchSeed(custom)
    val unset = choice == AccentChoice.CUSTOM && custom == null
    val first: Color
    val second: Color
    if (seed == null) {
        first = scheme.onSurface
        second = scheme.onSurfaceVariant
    } else {
        first = Color(seed)
        second = Color(ColorMath.shiftHue(seed, RibbonHueShift))
    }
    val faint = if (unset) 0.45f else 1f
    Canvas(modifier) {
        val line = 5.dp.toPx()
        val inset = line
        val w = size.width
        val h = size.height
        fun curve(drop: Float) = Path().apply {
            moveTo(inset, h * 0.58f + drop)
            cubicTo(w * 0.32f, h * 0.02f + drop, w * 0.62f, h * 0.98f + drop, w - inset, h * 0.30f + drop)
        }
        val drop = h * 0.2f
        val a = if (gradients) Brush.horizontalGradient(listOf(first, second)) else SolidColor(first)
        val b = if (gradients) Brush.horizontalGradient(listOf(second, first)) else SolidColor(second)
        drawPath(curve(0f), a, alpha = 0.95f * faint, style = Stroke(line, cap = StrokeCap.Round))
        drawPath(curve(drop), b, alpha = 0.7f * faint, style = Stroke(line, cap = StrokeCap.Round))
        if (unset) {
            val plus = scheme.onSurface
            val arm = h * 0.22f
            val c = Offset(w / 2f, h / 2f)
            drawLine(plus, c - Offset(arm, 0f), c + Offset(arm, 0f), 2.dp.toPx(), StrokeCap.Round)
            drawLine(plus, c - Offset(0f, arm), c + Offset(0f, arm), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

private const val RibbonHueShift = 30f

/**
 * Picks a custom accent by hue or by `#RRGGBB`. The stored colour is exactly what is typed; the theme adjusts the
 * lightness it actually draws with so labels stay readable, and the dialog says when it will. The hue strip is a real
 * slider (arrow keys, accessibility actions and touch), drawn as the full spectrum.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CustomAccentDialog(initial: Int, onApply: (Int) -> Unit, onDismiss: () -> Unit) {
    var hue by remember { mutableFloatStateOf(ColorMath.toHsl(initial).h) }
    var text by rememberSaveable { mutableStateOf(ColorMath.toHex(initial)) }
    val parsed = ColorMath.parseHex(text)
    val drawn = Downwind.colors.previewPalette(Downwind.colors.kind)
    val adjusted = parsed != null && deriveAccent(parsed, drawn).accent != parsed
    val ramp = remember { ColorMath.hueRamp().map { Color(it) } }
    val current = Color(parsed ?: initial)
    val shape = RoundedCornerShape(Radii.medium)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.custom_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier.size(width = 72.dp, height = 56.dp).clip(shape).background(MaterialTheme.colorScheme.surface)
                            .border(Borders.hairline, Downwind.colors.hairline, shape).padding(8.dp),
                    ) {
                        // The ribbon in the typed colour; an incomplete entry keeps showing the last good one.
                        RibbonOf(parsed ?: initial, Modifier.fillMaxSize())
                    }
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
                val hueDescription = stringResource(R.string.custom_hue_value, hue.roundToInt())
                Slider(
                    value = hue,
                    onValueChange = {
                        hue = it
                        text = ColorMath.toHex(ColorMath.fromHsl(it, HueSaturation, HueLightness))
                    },
                    valueRange = 0f..360f,
                    modifier = Modifier.heightIn(min = MinTouchTarget).semantics { stateDescription = hueDescription },
                    thumb = {
                        Box(
                            Modifier.size(28.dp).border(1.dp, Color.Black.copy(alpha = 0.35f), CircleShape).padding(1.dp)
                                .border(3.dp, Color.White, CircleShape).padding(3.dp).background(current, CircleShape),
                        )
                    },
                    track = {
                        Box(
                            Modifier.fillMaxWidth().height(16.dp).clip(CircleShape)
                                .background(Brush.horizontalGradient(ramp))
                                .border(Borders.hairline, Downwind.colors.hairline, CircleShape),
                        )
                    },
                )
                if (adjusted) Text(
                    stringResource(R.string.settings_accent_adjusted), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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

private const val HueSaturation = 0.72f
private const val HueLightness = 0.5f

/** A ribbon in one exact colour, as the dialog's preview. */
@Composable
private fun RibbonOf(color: Int, modifier: Modifier) = Ribbon(AccentChoice.CUSTOM, color, modifier)
