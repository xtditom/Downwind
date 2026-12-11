package me.ditom.downwind.ui.theme

import me.ditom.downwind.ThemeChoice

/** The three neutral looks. [OLED] is a true black background; [DARK] is restrained graphite. */
internal enum class ThemeKind { LIGHT, DARK, OLED }

/** An explicit choice wins; "follow system" is light or graphite, never OLED. */
internal fun resolveThemeKind(choice: ThemeChoice, systemDark: Boolean) = when (choice) {
    ThemeChoice.LIGHT -> ThemeKind.LIGHT
    ThemeChoice.DARK -> ThemeKind.DARK
    ThemeChoice.OLED -> ThemeKind.OLED
    ThemeChoice.SYSTEM -> if (systemDark) ThemeKind.DARK else ThemeKind.LIGHT
}

/**
 * One theme's neutral colours and its status colours, as opaque ARGB. The accent is separate ([deriveAccent]) and the
 * status colours never depend on it. All values are provisional until reviewed on a device; the tests pin the
 * contrast each pair must keep.
 *
 * [hairline] is a decorative separator; [outline] is the border of a control and keeps 3:1 against every surface.
 */
internal data class Palette(
    val kind: ThemeKind,
    val background: Int,
    val surface: Int,
    val raised: Int,
    val hairline: Int,
    val outline: Int,
    val text: Int,
    val textMuted: Int,
    val success: Int,
    val warning: Int,
    val error: Int,
    val info: Int,
    val unknown: Int,
) {
    val isDark get() = kind != ThemeKind.LIGHT
}

private fun argb(rgb: Int) = 0xFF000000.toInt() or rgb

internal fun palette(kind: ThemeKind): Palette = when (kind) {
    ThemeKind.LIGHT -> Palette(
        kind, background = argb(0xF6F6F4), surface = argb(0xFFFFFF), raised = argb(0xEFEFEC),
        hairline = argb(0xDADAD6), outline = argb(0x85857F), text = argb(0x121212), textMuted = argb(0x5A5A57),
        success = argb(0x1B7A43), warning = argb(0x8F5200), error = argb(0xB3261E), info = argb(0x1565C0),
        unknown = argb(0x5F6368),
    )
    ThemeKind.DARK -> Palette(
        kind, background = argb(0x121314), surface = argb(0x1A1B1D), raised = argb(0x232427),
        hairline = argb(0x303236), outline = argb(0x6E7177), text = argb(0xECECEC), textMuted = argb(0xA6A8AC),
        success = argb(0x4CC38A), warning = argb(0xF2B03E), error = argb(0xFF6B62), info = argb(0x5AA9FF),
        unknown = argb(0x9AA0A6),
    )
    ThemeKind.OLED -> Palette(
        kind, background = argb(0x000000), surface = argb(0x000000), raised = argb(0x0E0F10),
        hairline = argb(0x26282B), outline = argb(0x6E7177), text = argb(0xF2F2F2), textMuted = argb(0xA6A8AC),
        success = argb(0x4CC38A), warning = argb(0xF2B03E), error = argb(0xFF6B62), info = argb(0x5AA9FF),
        unknown = argb(0x9AA0A6),
    )
}
