package me.ditom.downwind.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.Text
import me.ditom.downwind.AccentChoice
import me.ditom.downwind.ContrastChoice
import me.ditom.downwind.SurfaceChoice
import me.ditom.downwind.SystemDarkChoice
import me.ditom.downwind.TextSizeChoice
import me.ditom.downwind.ThemeChoice
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.DensityChoice
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.R
import me.ditom.downwind.presentation.collapsesColourOptions
import me.ditom.downwind.presentation.showsColourValue
import me.ditom.downwind.ui.components.AccentPicker
import me.ditom.downwind.ui.components.AppearancePreview
import me.ditom.downwind.ui.components.CustomAccentDialog
import me.ditom.downwind.ui.components.SegmentedControl
import me.ditom.downwind.ui.components.ThemeTiles
import me.ditom.downwind.ui.components.nameRes
import me.ditom.downwind.ui.theme.AERO_BLUE_SEED
import me.ditom.downwind.ui.theme.ColorMath
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.deriveAccent
import me.ditom.downwind.ui.theme.swatchSeed

/**
 * Appearance: a live preview, then theme, accent, typeface and density. What Android 12 colours and gradients do sits with
 * the accent: directly for Advanced and Full, under a collapsed "More options" for Simple. Nothing here is gated by the
 * profile in what it stores; changing the profile only changes what is in view.
 */
@Composable
internal fun AppearanceSettings(
    preferences: AppPreferences, resetOpen: Boolean, onResetClosed: () -> Unit, onTextSizeChanged: () -> Unit,
) {
    val appearance = preferences.appearance
    val profile = preferences.profile ?: ExperienceProfile.SIMPLE
    var customOpen by rememberSaveable { mutableStateOf(false) }
    var previewOpen by rememberSaveable { mutableStateOf(true) }
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    val dynamicAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val dynamic = appearance.dynamicColor && dynamicAvailable
    val custom = appearance.customAccent
    val palette = Downwind.colors.previewPalette(Downwind.colors.kind)
    // No accent hue to tint with: Monochrome, unless dynamic colour supplies one.
    val tintable = Downwind.colors.seed != null
    val adjusted = !dynamic && appearance.accent == AccentChoice.CUSTOM && custom != null &&
        deriveAccent(custom, palette).accent != custom
    val accentName = stringResource(appearance.accent.nameRes())

    SettingsPage(stringResource(R.string.settings_appearance)) {
        AppearancePreview(previewOpen, { previewOpen = !previewOpen })

        SettingsGroup(stringResource(R.string.settings_theme)) {
            ThemeTiles(
                appearance.theme, appearance.systemDark,
                onSelect = { choice -> preferences.changeAppearance { it.copy(theme = choice) } },
            )
            // Only "System" has a choice of dark look; Android's own theme is not changed.
            if (appearance.theme == ThemeChoice.SYSTEM) {
                Text(stringResource(R.string.settings_system_dark))
                SegmentedControl(
                    SystemDarkChoice.entries, appearance.systemDark,
                    label = { stringResource(if (it == SystemDarkChoice.DARK) R.string.theme_dark else R.string.theme_oled) },
                    onSelect = { choice -> preferences.changeAppearance { it.copy(systemDark = choice) } },
                )
                Hint(profileText(R.string.settings_system_dark_hint_simple, R.string.settings_system_dark_hint))
            }
        }

        SettingsGroup(stringResource(R.string.settings_accent)) {
            AccentPicker(
                selected = appearance.accent, custom = custom, dimmed = dynamic,
                onSelect = { choice ->
                    if (choice == AccentChoice.CUSTOM) customOpen = true
                    else preferences.changeAppearance { it.copy(accent = choice) }
                },
            )
            // Advanced and Full name the accent with its value; Monochrome has none, and an unset Custom is not a colour yet.
            if (showsColourValue(profile)) {
                val seed = appearance.accent.swatchSeed(custom)
                val shown = if (seed != null && !(appearance.accent == AccentChoice.CUSTOM && custom == null)) {
                    stringResource(R.string.settings_accent_value, accentName, ColorMath.toHex(seed))
                } else accentName
                Hint(stringResource(R.string.settings_accent_current, shown))
            }
            if (dynamic) Hint(profileText(R.string.settings_accent_dynamic_note_simple, R.string.settings_accent_dynamic_note, R.string.settings_accent_dynamic_note, accentName))
            if (adjusted) Hint(profileText(R.string.settings_accent_adjusted, R.string.settings_accent_adjusted_detail))
            val extras: @Composable () -> Unit = {
                if (dynamicAvailable) {
                    FlowSwitchRow(
                        stringResource(R.string.settings_dynamic), appearance.dynamicColor,
                        { on -> preferences.changeAppearance { it.copy(dynamicColor = on) } },
                        summary = profileText(R.string.settings_dynamic_hint_simple, R.string.settings_dynamic_hint),
                    )
                }
                FlowSwitchRow(
                    stringResource(R.string.settings_gradients), appearance.gradients,
                    { on -> preferences.changeAppearance { it.copy(gradients = on) } },
                    summary = profileText(R.string.settings_gradients_hint_simple, R.string.settings_gradients_hint),
                )
            }
            if (collapsesColourOptions(profile)) {
                Disclosure(stringResource(R.string.settings_more_options), moreOpen) { moreOpen = !moreOpen }
                if (moreOpen) extras()
            } else extras()
        }

        SettingsGroup(stringResource(R.string.settings_surfaces)) {
            SegmentedControl(
                SurfaceChoice.entries, if (tintable) appearance.surface else SurfaceChoice.NEUTRAL,
                label = {
                    stringResource(if (it == SurfaceChoice.NEUTRAL) R.string.surface_neutral else R.string.surface_tinted)
                },
                onSelect = { choice -> if (tintable) preferences.changeAppearance { it.copy(surface = choice) } },
            )
            Hint(
                if (tintable) profileText(R.string.settings_surface_hint_simple, R.string.settings_surface_hint)
                else stringResource(R.string.settings_surface_unavailable),
            )
            Text(stringResource(R.string.settings_contrast))
            SegmentedControl(
                ContrastChoice.entries, appearance.contrast,
                label = {
                    stringResource(if (it == ContrastChoice.STANDARD) R.string.contrast_standard else R.string.contrast_enhanced)
                },
                onSelect = { choice -> preferences.changeAppearance { it.copy(contrast = choice) } },
            )
            Hint(profileText(R.string.settings_contrast_hint_simple, R.string.settings_contrast_hint))
        }

        SettingsGroup(stringResource(R.string.settings_typography)) {
            TypefaceRows(appearance.typography) { choice -> preferences.changeAppearance { it.copy(typography = choice) } }
        }

        SettingsGroup(stringResource(R.string.settings_text_size)) {
            OptionRows(
                TextSizeChoice.entries, appearance.textSize,
                label = {
                    stringResource(
                        when (it) {
                            TextSizeChoice.FOLLOW_SYSTEM -> R.string.text_size_system
                            TextSizeChoice.LARGER -> R.string.text_size_larger
                            TextSizeChoice.EXTRA_LARGE -> R.string.text_size_extra_large
                        },
                    )
                },
                onSelect = { choice ->
                    if (choice != appearance.textSize) {
                        preferences.changeAppearance { it.copy(textSize = choice) }
                        onTextSizeChanged()
                    }
                },
            )
            Hint(profileText(R.string.settings_text_size_hint_simple, R.string.settings_text_size_hint))
        }

        SettingsGroup(stringResource(R.string.settings_density)) {
            SegmentedControl(
                DensityChoice.entries, appearance.density,
                label = { stringResource(it.nameRes()) },
                onSelect = { choice -> preferences.changeAppearance { it.copy(density = choice) } },
            )
            Hint(profileText(R.string.settings_density_hint_simple, R.string.settings_density_hint, R.string.settings_density_hint_full))
        }
    }
    if (customOpen) CustomAccentDialog(
        initial = custom ?: AERO_BLUE_SEED,
        onApply = { color ->
            preferences.changeAppearance { it.copy(accent = AccentChoice.CUSTOM, customAccent = color) }
            customOpen = false
        },
        onDismiss = { customOpen = false },
    )
    if (resetOpen) ConfirmDialog(
        title = stringResource(R.string.reset_title),
        text = stringResource(R.string.reset_text),
        confirm = stringResource(R.string.reset_confirm),
        onConfirm = {
            preferences.resetAppearance()
            onResetClosed()
        },
        onDismiss = onResetClosed,
        dismiss = stringResource(R.string.custom_cancel),
        destructive = true,
    )
}
