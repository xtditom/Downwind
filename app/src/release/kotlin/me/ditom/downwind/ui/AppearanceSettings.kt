package me.ditom.downwind.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import me.ditom.downwind.AccentChoice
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
import me.ditom.downwind.ui.theme.palette
import me.ditom.downwind.ui.theme.swatchSeed

/**
 * Appearance: a live preview, then theme, accent, typeface and density. What Android 12 colours and gradients do sits with
 * the accent: directly for Advanced and Full, under a collapsed "More options" for Simple. Nothing here is gated by the
 * profile in what it stores; changing the profile only changes what is in view.
 */
@Composable
internal fun AppearanceSettings(preferences: AppPreferences, resetOpen: Boolean, onResetClosed: () -> Unit) {
    val appearance = preferences.appearance
    val profile = preferences.profile ?: ExperienceProfile.SIMPLE
    var customOpen by rememberSaveable { mutableStateOf(false) }
    var previewOpen by rememberSaveable { mutableStateOf(true) }
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    val dynamicAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val dynamic = appearance.dynamicColor && dynamicAvailable
    val custom = appearance.customAccent
    val palette = palette(Downwind.colors.kind)
    val adjusted = !dynamic && appearance.accent == AccentChoice.CUSTOM && custom != null &&
        deriveAccent(custom, palette).accent != custom
    val accentName = stringResource(appearance.accent.nameRes())

    SettingsPage(stringResource(R.string.settings_appearance)) {
        AppearancePreview(previewOpen, { previewOpen = !previewOpen })

        SettingsGroup(stringResource(R.string.settings_theme)) {
            ThemeTiles(appearance.theme, onSelect = { choice -> preferences.changeAppearance { it.copy(theme = choice) } })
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

        SettingsGroup(stringResource(R.string.settings_typography)) {
            TypefaceRows(appearance.typography) { choice -> preferences.changeAppearance { it.copy(typography = choice) } }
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
