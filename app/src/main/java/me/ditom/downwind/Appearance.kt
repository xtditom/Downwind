package me.ditom.downwind

import me.ditom.downwind.ui.theme.ColorMath
import kotlin.math.max
import kotlin.math.min

/** What the user chose for the theme. [SYSTEM] follows Android; [OLED] is a true black background. */
internal enum class ThemeChoice {
    SYSTEM, LIGHT, DARK, OLED;

    companion object {
        /** A missing or unknown value follows the system. */
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

/** The decorative accent. Status colours do not follow it. [CUSTOM] uses [Appearance.customAccent]. */
internal enum class AccentChoice {
    AERO_BLUE, CYAN, EMERALD, LIME, VIOLET, ROSE, AMBER, MONOCHROME, CUSTOM;

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: AERO_BLUE
    }
}

/** [DOWNWIND] sets headings in Manrope and body text in the system font; [MANROPE] sets both in Manrope. */
internal enum class TypographyChoice {
    DOWNWIND, MANROPE, SYSTEM;

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: DOWNWIND
    }
}

/** Visual spacing only. Touch targets keep their accessible size in every density. */
internal enum class DensityChoice {
    COMPACT, BALANCED, SPACIOUS;

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: BALANCED
    }
}

/** What "follow system" shows while Android is in dark mode. */
internal enum class SystemDarkChoice {
    DARK, OLED;

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: DARK
    }
}

/** [TINTED] mixes a little of the accent into the neutral surfaces. */
internal enum class SurfaceChoice {
    NEUTRAL, TINTED;

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: NEUTRAL
    }
}

internal enum class ContrastChoice {
    STANDARD, ENHANCED;

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: STANDARD
    }
}

/** The app's own text size, on top of Android's. */
internal enum class TextSizeChoice(val factor: Float) {
    FOLLOW_SYSTEM(1f), LARGER(1.15f), EXTRA_LARGE(1.3f);

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: FOLLOW_SYSTEM
    }
}

/** Android's own largest font scale. */
internal const val MAX_FONT_SCALE = 2f

/** The font scale the app draws with: Android's, enlarged by [choice] up to [MAX_FONT_SCALE], and never smaller. */
internal fun appFontScale(system: Float, choice: TextSizeChoice) =
    max(system, min(system * choice.factor, MAX_FONT_SCALE))

/** How [Appearance] is read, so that parsing needs no Android classes. A wrongly typed value reads as missing. */
internal interface PreferenceReader {
    fun string(key: String): String?
    fun flag(key: String, default: Boolean): Boolean
}

/**
 * Everything the Appearance settings control, and nothing else: the experience profile, terminology, motion and tips
 * are separate. Reading never fails; anything missing or unknown becomes the default, so older and newer
 * installations can share the same file.
 */
internal data class Appearance(
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    val accent: AccentChoice = AccentChoice.AERO_BLUE,
    /** Opaque ARGB of the custom accent, kept even while another accent is selected. */
    val customAccent: Int? = null,
    /** Android 12+ colours for the accent only, never the neutrals. Off by default. */
    val dynamicColor: Boolean = false,
    val gradients: Boolean = true,
    val typography: TypographyChoice = TypographyChoice.DOWNWIND,
    val density: DensityChoice = DensityChoice.BALANCED,
    val systemDark: SystemDarkChoice = SystemDarkChoice.DARK,
    val surface: SurfaceChoice = SurfaceChoice.NEUTRAL,
    val contrast: ContrastChoice = ContrastChoice.STANDARD,
    val textSize: TextSizeChoice = TextSizeChoice.FOLLOW_SYSTEM,
) {
    companion object {
        const val THEME = "theme"
        const val ACCENT = "accent"
        const val ACCENT_CUSTOM = "accentCustom"
        const val DYNAMIC_COLOR = "dynamicColor"
        const val GRADIENTS = "gradients"
        const val TYPOGRAPHY = "typography"
        const val DENSITY = "density"
        const val SYSTEM_DARK = "systemDark"
        const val SURFACE = "surfaceStyle"
        const val CONTRAST = "contrast"
        const val TEXT_SIZE = "textSize"

        /** The keys that **Reset appearance** removes. No other preference may be listed here. */
        val KEYS = listOf(
            THEME, ACCENT, ACCENT_CUSTOM, DYNAMIC_COLOR, GRADIENTS, TYPOGRAPHY, DENSITY, SYSTEM_DARK, SURFACE, CONTRAST,
            TEXT_SIZE,
        )

        fun read(reader: PreferenceReader) = Appearance(
            theme = ThemeChoice.parse(reader.string(THEME)),
            accent = AccentChoice.parse(reader.string(ACCENT)),
            customAccent = ColorMath.parseHex(reader.string(ACCENT_CUSTOM)),
            dynamicColor = reader.flag(DYNAMIC_COLOR, false),
            gradients = reader.flag(GRADIENTS, true),
            typography = TypographyChoice.parse(reader.string(TYPOGRAPHY)),
            density = DensityChoice.parse(reader.string(DENSITY)),
            systemDark = SystemDarkChoice.parse(reader.string(SYSTEM_DARK)),
            surface = SurfaceChoice.parse(reader.string(SURFACE)),
            contrast = ContrastChoice.parse(reader.string(CONTRAST)),
            textSize = TextSizeChoice.parse(reader.string(TEXT_SIZE)),
        )
    }
}
