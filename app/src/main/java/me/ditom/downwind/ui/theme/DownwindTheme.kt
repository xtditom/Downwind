package me.ditom.downwind.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.ditom.downwind.Appearance
import me.ditom.downwind.ContrastChoice
import me.ditom.downwind.DensityChoice
import me.ditom.downwind.SurfaceChoice

/** Colours that Material 3 has no role for. Read them through [Downwind]. */
internal class DownwindColors(
    val kind: ThemeKind,
    val hairline: Color,
    val outline: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
    val info: Color,
    val unknown: Color,
    val accentStrong: Color,
    val accentGradientEnd: Color,
    val onAccent: Color,
    /** Whether the primary action and selected indicator may use the accent gradient. */
    val gradients: Boolean,
    private val surfaceStyle: SurfaceChoice,
    private val contrast: ContrastChoice,
    /** The accent seed in use, or null for Monochrome. */
    val seed: Int?,
) {
    val enhanced get() = contrast == ContrastChoice.ENHANCED

    /** Added to the border of a chosen item under enhanced contrast. */
    val selectionBoost: Dp get() = if (enhanced) 1.dp else 0.dp

    /** How another theme would look with the current surface, contrast and accent, for pictures of themes. */
    fun previewPalette(kind: ThemeKind) = resolvePalette(kind, surfaceStyle, contrast, seed)
}

internal val LocalDownwindColors = staticCompositionLocalOf<DownwindColors> { error("DownwindTheme is not provided") }
internal val LocalSpacing = staticCompositionLocalOf { Spacing(DensityChoice.BALANCED) }

/** The design tokens of the current theme: `Downwind.colors`, `Downwind.spacing`. */
internal object Downwind {
    val colors: DownwindColors
        @Composable @ReadOnlyComposable get() = LocalDownwindColors.current
    val spacing: Spacing
        @Composable @ReadOnlyComposable get() = LocalSpacing.current
}

private fun Int.c() = Color(this)

/**
 * Maps the AeroFlow palette and accent onto Material 3's roles, so stock components follow it. Every role the app can
 * reach is set here, so the factory's own (light or dark) defaults never show through.
 */
internal fun colorScheme(palette: Palette, accent: AccentRoles): ColorScheme {
    val warningContainer = ColorMath.mix(palette.surface, palette.warning, 0.14f)
    val errorContainer = ColorMath.mix(palette.surface, palette.error, 0.14f)
    return lightColorScheme(
        primary = accent.accent.c(), onPrimary = accent.onAccent.c(),
        primaryContainer = accent.subtle.c(), onPrimaryContainer = accent.onSubtle.c(),
        inversePrimary = accent.strong.c(),
        secondary = accent.strong.c(), onSecondary = ColorMath.readableOn(accent.strong).c(),
        secondaryContainer = accent.subtle.c(), onSecondaryContainer = accent.onSubtle.c(),
        // Status icons and warnings read the amber of the palette, never the accent.
        tertiary = palette.warning.c(), onTertiary = ColorMath.readableOn(palette.warning).c(),
        tertiaryContainer = warningContainer.c(), onTertiaryContainer = palette.text.c(),
        background = palette.background.c(), onBackground = palette.text.c(),
        surface = palette.surface.c(), onSurface = palette.text.c(),
        surfaceVariant = palette.raised.c(), onSurfaceVariant = palette.textMuted.c(),
        // No tonal tint: surfaces stay neutral at every elevation.
        surfaceTint = Color.Transparent,
        inverseSurface = palette.text.c(), inverseOnSurface = palette.background.c(),
        error = palette.error.c(), onError = ColorMath.readableOn(palette.error).c(),
        errorContainer = errorContainer.c(), onErrorContainer = palette.text.c(),
        outline = palette.outline.c(), outlineVariant = palette.hairline.c(), scrim = Color.Black,
        surfaceDim = palette.background.c(), surfaceBright = palette.raised.c(),
        surfaceContainerLowest = palette.surface.c(), surfaceContainerLow = palette.surface.c(),
        surfaceContainer = palette.raised.c(), surfaceContainerHigh = palette.raised.c(),
        surfaceContainerHighest = palette.raised.c(),
    )
}

@Composable
fun DownwindTheme(content: @Composable () -> Unit) = DownwindTheme(Appearance(), isSystemInDarkTheme(), content)

@Composable
internal fun DownwindTheme(appearance: Appearance, systemDark: Boolean, content: @Composable () -> Unit) {
    val kind = resolveThemeKind(appearance.theme, systemDark, appearance.systemDark)
    val context = LocalContext.current
    // Dynamic colour (Android 12+) supplies the accent only; the neutrals stay AeroFlow's.
    val dynamicSeed = if (appearance.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (if (kind != ThemeKind.LIGHT) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).primary.toArgb()
    } else {
        null
    }
    val seed = resolveAccent(appearance.accent, appearance.customAccent, appearance.dynamicColor, dynamicSeed)
    val palette = remember(kind, appearance.surface, appearance.contrast, seed.color) {
        resolvePalette(kind, appearance.surface, appearance.contrast, seed.color)
    }
    val roles = remember(seed.color, palette) { deriveAccent(seed.color, palette) }
    val scheme = remember(palette, roles) { colorScheme(palette, roles) }
    val tokens = remember(palette, roles, appearance.gradients) {
        DownwindColors(
            kind = palette.kind,
            hairline = palette.hairline.c(), outline = palette.outline.c(),
            success = palette.success.c(), warning = palette.warning.c(), error = palette.error.c(),
            info = palette.info.c(), unknown = palette.unknown.c(),
            accentStrong = roles.strong.c(), accentGradientEnd = roles.gradientEnd.c(), onAccent = roles.onAccent.c(),
            gradients = appearance.gradients && seed.color != null,
            surfaceStyle = appearance.surface, contrast = appearance.contrast, seed = seed.color,
        )
    }
    val spacing = remember(appearance.density) { Spacing(appearance.density) }
    CompositionLocalProvider(LocalDownwindColors provides tokens, LocalSpacing provides spacing) {
        MaterialTheme(colorScheme = scheme, typography = typography(appearance.typography)) {
            // Text outside a Surface would otherwise default to black; this keeps it the theme's own ink.
            CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
        }
    }
}
