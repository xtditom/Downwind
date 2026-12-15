package me.ditom.downwind.ui.theme

import me.ditom.downwind.AccentChoice
import kotlin.math.max

/** Where the accent comes from, in order of precedence: dynamic colour, the chosen accent, then Aero Blue. */
internal enum class AccentSource { DYNAMIC, PRESET, CUSTOM, DEFAULT }

/** [color] is null for Monochrome, which uses the theme's own text colour instead of a hue. */
internal class AccentSeed(val color: Int?, val source: AccentSource)

internal const val AERO_BLUE_SEED = 0xFF2583F8.toInt()

private fun AccentChoice.presetSeed(): Int? = when (this) {
    AccentChoice.AERO_BLUE -> AERO_BLUE_SEED
    AccentChoice.CYAN -> 0xFF06B6D4.toInt()
    AccentChoice.EMERALD -> 0xFF10B981.toInt()
    AccentChoice.VIOLET -> 0xFF8B5CF6.toInt()
    AccentChoice.LIME -> 0xFF84CC16.toInt()
    AccentChoice.ROSE -> 0xFFEC4899.toInt()
    AccentChoice.AMBER -> 0xFFF59E0B.toInt()
    AccentChoice.MONOCHROME, AccentChoice.CUSTOM -> null
}

/** The colour shown on the accent's swatch, or null for Monochrome. Custom shows its colour, or Aero Blue until one is set. */
internal fun AccentChoice.swatchSeed(custom: Int?): Int? =
    if (this == AccentChoice.CUSTOM) custom ?: AERO_BLUE_SEED else presetSeed()

/**
 * Dynamic colour (when on and supported) replaces the accent. Otherwise the chosen preset or the custom colour is used.
 * Custom without a valid stored colour falls back to Aero Blue. Nothing stored is changed or discarded by this.
 */
internal fun resolveAccent(
    choice: AccentChoice,
    custom: Int?,
    dynamicEnabled: Boolean,
    dynamicColor: Int?,
): AccentSeed = when {
    dynamicEnabled && dynamicColor != null -> AccentSeed(dynamicColor, AccentSource.DYNAMIC)
    choice == AccentChoice.MONOCHROME -> AccentSeed(null, AccentSource.PRESET)
    choice == AccentChoice.CUSTOM -> custom?.let { AccentSeed(it, AccentSource.CUSTOM) }
        ?: AccentSeed(AERO_BLUE_SEED, AccentSource.DEFAULT)
    else -> choice.presetSeed()?.let { AccentSeed(it, AccentSource.PRESET) } ?: AccentSeed(AERO_BLUE_SEED, AccentSource.DEFAULT)
}

/**
 * The accent as a set of roles for one palette, derived from a seed so that every pair keeps its contrast:
 * - [strong]: the accent as text or an icon on any surface (4.5:1).
 * - [accent] and [onAccent]: a button fill (3:1 against the background) and its label (4.5:1).
 * - [gradientEnd]: a slightly cooler second stop for primary actions, which [onAccent] also reads on.
 * - [subtle] and [onSubtle]: a faint selected background and its content (4.5:1).
 */
internal class AccentRoles(
    val accent: Int,
    val onAccent: Int,
    val gradientEnd: Int,
    val subtle: Int,
    val onSubtle: Int,
    val strong: Int,
)

private const val MAX_DARKENING = 0.12f
private const val GRADIENT_HUE_SHIFT = -6f
private const val GRADIENT_LIGHTNESS_STEP = 0.03f

/** Button fills keep this share of the seed's saturation, so the one coloured control on a graphite screen stays calm. */
private const val FILL_SATURATION = 0.82f

internal fun deriveAccent(seed: Int?, palette: Palette): AccentRoles {
    val surfaces = intArrayOf(palette.background, palette.surface, palette.raised)
    if (seed == null) {
        val ink = palette.text
        return AccentRoles(
            accent = ink,
            onAccent = ColorMath.readableOn(ink),
            gradientEnd = ink,
            subtle = ColorMath.mix(palette.surface, ink, 0.08f),
            onSubtle = ink,
            strong = ink,
        )
    }
    val strong = ColorMath.ensureContrast(seed, ColorMath.TEXT_CONTRAST, *surfaces)
    val hslSeed = ColorMath.toHsl(seed)
    val calmSeed = ColorMath.fromHsl(hslSeed.h, hslSeed.s * FILL_SATURATION, hslSeed.l)
    var fill = ColorMath.ensureContrast(calmSeed, ColorMath.COMPONENT_CONTRAST, palette.background, palette.surface)
    var onAccent = ColorMath.WHITE
    if (ColorMath.contrast(ColorMath.WHITE, fill) < ColorMath.TEXT_CONTRAST) {
        // Prefer a white label on a slightly deeper fill; lighter hues keep black text on their own colour.
        val hsl = ColorMath.toHsl(fill)
        var l = hsl.l
        val floor = max(0f, hsl.l - MAX_DARKENING)
        var found = false
        while (l > floor) {
            l -= 0.005f
            val candidate = ColorMath.fromHsl(hsl.h, hsl.s, l)
            if (ColorMath.contrast(ColorMath.WHITE, candidate) >= ColorMath.TEXT_CONTRAST &&
                ColorMath.contrast(candidate, palette.background) >= ColorMath.COMPONENT_CONTRAST &&
                ColorMath.contrast(candidate, palette.surface) >= ColorMath.COMPONENT_CONTRAST
            ) {
                fill = candidate
                found = true
                break
            }
        }
        if (!found) onAccent = ColorMath.BLACK
    }
    val shifted = ColorMath.shiftHue(fill, GRADIENT_HUE_SHIFT)
    val end = ColorMath.ensureContrast(
        ColorMath.withLightness(shifted, ColorMath.toHsl(shifted).l + GRADIENT_LIGHTNESS_STEP),
        ColorMath.TEXT_CONTRAST, onAccent,
    )
    val subtle = ColorMath.mix(palette.surface, fill, if (palette.isDark) 0.16f else 0.12f)
    val onSubtle = ColorMath.ensureContrast(strong, ColorMath.TEXT_CONTRAST, subtle, *surfaces)
    return AccentRoles(fill, onAccent, end, subtle, onSubtle, strong)
}
