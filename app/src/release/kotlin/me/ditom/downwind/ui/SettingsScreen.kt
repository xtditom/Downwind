package me.ditom.downwind.ui

import android.os.Build
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import me.ditom.downwind.AccentChoice
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.DensityChoice
import me.ditom.downwind.EngineViewModel
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.MotionChoice
import me.ditom.downwind.R
import me.ditom.downwind.SettingsCategory
import me.ditom.downwind.Terminology
import me.ditom.downwind.ThemeChoice
import me.ditom.downwind.TypographyChoice
import me.ditom.downwind.presentation.travels
import me.ditom.downwind.ui.components.AccentPicker
import me.ditom.downwind.ui.components.AppearancePreview
import me.ditom.downwind.ui.components.CustomAccentDialog
import me.ditom.downwind.ui.components.SegmentedControl
import me.ditom.downwind.ui.components.nameRes
import me.ditom.downwind.ui.theme.AERO_BLUE_SEED
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.deriveAccent
import me.ditom.downwind.ui.theme.palette
import kotlin.math.roundToInt

internal val SettingsCategory.title
    get() = when (this) {
        SettingsCategory.APPEARANCE -> R.string.settings_appearance
        SettingsCategory.EXPERIENCE -> R.string.settings_experience
        SettingsCategory.ENGINE -> R.string.settings_engine
    }

/**
 * One page with a titled section for each category. Asked for a category, it scrolls that section to the top and moves
 * focus to its heading, so a keyboard or screen-reader user starts there.
 */
@Composable
internal fun SettingsScreen(
    model: EngineViewModel, preferences: AppPreferences, requested: SettingsCategory?, onShown: () -> Unit,
) {
    LaunchedEffect(model) { model.refresh() }
    val scroll = rememberScrollState()
    val motion = LocalExperience.current.motion
    val spacing = Downwind.spacing
    val tops = remember { mutableStateMapOf<SettingsCategory, Int>() }
    val focus = remember { SettingsCategory.entries.associateWith { FocusRequester() } }
    LaunchedEffect(requested) {
        val target = requested ?: return@LaunchedEffect
        withFrameNanos { }
        tops[target]?.let { if (motion.travels) scroll.animateScrollTo(it) else scroll.scrollTo(it) }
        runCatching { focus.getValue(target).requestFocus() }
        onShown()
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(spacing.l),
        verticalArrangement = Arrangement.spacedBy(spacing.l),
    ) {
        SettingsCategory.entries.forEachIndexed { position, category ->
            if (position > 0) HorizontalDivider(color = Downwind.colors.hairline)
            Column(
                Modifier.onGloballyPositioned { tops[category] = it.positionInParent().y.roundToInt() },
                verticalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                Text(
                    stringResource(category.title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.focusRequester(focus.getValue(category)).focusable().semantics { heading() },
                )
                when (category) {
                    SettingsCategory.APPEARANCE -> AppearanceSettings(preferences)
                    SettingsCategory.EXPERIENCE -> ExperienceSettings(preferences)
                    SettingsCategory.ENGINE -> Engine(model)
                }
            }
        }
    }
}

@Composable
private fun AppearanceSettings(preferences: AppPreferences) {
    val appearance = preferences.appearance
    var customOpen by rememberSaveable { mutableStateOf(false) }
    var resetOpen by rememberSaveable { mutableStateOf(false) }
    SectionTitle(stringResource(R.string.settings_theme))
    ChoiceGroup(
        ThemeChoice.entries, appearance.theme,
        label = {
            stringResource(
                when (it) {
                    ThemeChoice.SYSTEM -> R.string.theme_system
                    ThemeChoice.LIGHT -> R.string.theme_light
                    ThemeChoice.DARK -> R.string.theme_dark
                    ThemeChoice.OLED -> R.string.theme_oled
                },
            )
        },
        onSelect = { choice -> preferences.changeAppearance { it.copy(theme = choice) } },
    )
    SectionTitle(stringResource(R.string.settings_accent))
    val dynamic = appearance.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    AccentPicker(
        selected = appearance.accent, custom = appearance.customAccent, dimmed = dynamic,
        onSelect = { choice ->
            if (choice == AccentChoice.CUSTOM) customOpen = true
            else preferences.changeAppearance { it.copy(accent = choice) }
        },
    )
    Hint(stringResource(R.string.settings_accent_current, stringResource(appearance.accent.nameRes())))
    if (dynamic) Hint(stringResource(R.string.settings_accent_dynamic_note))
    val custom = appearance.customAccent
    val palette = palette(Downwind.colors.kind)
    val adjusted = !dynamic && appearance.accent == AccentChoice.CUSTOM && custom != null &&
        deriveAccent(custom, palette).accent != custom
    if (adjusted) Hint(stringResource(R.string.settings_accent_adjusted))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        SwitchRow(stringResource(R.string.settings_dynamic), appearance.dynamicColor) { on ->
            preferences.changeAppearance { it.copy(dynamicColor = on) }
        }
        Hint(stringResource(R.string.settings_dynamic_hint))
    }
    SwitchRow(stringResource(R.string.settings_gradients), appearance.gradients) { on ->
        preferences.changeAppearance { it.copy(gradients = on) }
    }
    Hint(stringResource(R.string.settings_gradients_hint))
    SectionTitle(stringResource(R.string.settings_typography))
    SegmentedControl(
        TypographyChoice.entries, appearance.typography,
        label = { stringResource(if (it == TypographyChoice.DOWNWIND) R.string.typography_downwind else R.string.typography_system) },
        onSelect = { choice -> preferences.changeAppearance { it.copy(typography = choice) } },
    )
    Hint(stringResource(R.string.settings_typography_hint))
    SectionTitle(stringResource(R.string.settings_density))
    SegmentedControl(
        DensityChoice.entries, appearance.density,
        label = {
            stringResource(
                when (it) {
                    DensityChoice.COMPACT -> R.string.density_compact
                    DensityChoice.BALANCED -> R.string.density_balanced
                    DensityChoice.SPACIOUS -> R.string.density_spacious
                },
            )
        },
        onSelect = { choice -> preferences.changeAppearance { it.copy(density = choice) } },
    )
    Hint(stringResource(R.string.settings_density_hint))
    SectionTitle(stringResource(R.string.settings_preview))
    AppearancePreview()
    OutlinedButton(onClick = { resetOpen = true }) { Text(stringResource(R.string.settings_reset)) }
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
            resetOpen = false
        },
        onDismiss = { resetOpen = false },
        dismiss = stringResource(R.string.custom_cancel),
    )
}

@Composable
private fun ExperienceSettings(preferences: AppPreferences) {
    val profile = preferences.profile ?: ExperienceProfile.SIMPLE
    SectionTitle(stringResource(R.string.profile_title))
    ChoiceGroup(
        ExperienceProfile.entries, profile,
        label = { stringResource(it.title) },
        detail = { stringResource(it.detail) },
        onSelect = { preferences.profile = it },
    )
    if (profile != ExperienceProfile.SIMPLE) {
        SectionTitle(stringResource(R.string.settings_terminology))
        ChoiceGroup(
            Terminology.entries, preferences.terminology,
            label = {
                stringResource(
                    if (it == Terminology.FRIENDLY) R.string.terminology_friendly
                    else R.string.terminology_technical,
                )
            },
            onSelect = { preferences.terminology = it },
        )
    }
    Hint(stringResource(R.string.settings_terminology_hint))
    SectionTitle(stringResource(R.string.settings_motion))
    SegmentedControl(
        MotionChoice.entries, preferences.motion,
        label = {
            stringResource(
                when (it) {
                    MotionChoice.SYSTEM -> R.string.motion_system
                    MotionChoice.REDUCED -> R.string.motion_reduced
                    MotionChoice.OFF -> R.string.motion_off
                },
            )
        },
        onSelect = { preferences.motion = it },
    )
    Hint(stringResource(R.string.settings_motion_hint))
    SwitchRow(stringResource(R.string.settings_haptics), preferences.haptics) { preferences.haptics = it }
    Hint(stringResource(R.string.settings_haptics_hint))
    SwitchRow(stringResource(R.string.settings_tips), preferences.tips) { preferences.tips = it }
    SwitchRow(stringResource(R.string.settings_thumbnails), preferences.thumbnails) { preferences.thumbnails = it }
    Hint(stringResource(R.string.settings_thumbnails_hint))
}

@Composable
private fun Engine(model: EngineViewModel) {
    val installed = model.installedEngine
    Text(
        if (installed == null) stringResource(R.string.status_engine_reading)
        else stringResource(
            R.string.engine_in_use,
            stringResource(
                if (installed.bundled) R.string.status_engine_bundled else R.string.status_engine_updated,
                installed.version,
            ),
        ),
    )
    model.bundledVersion?.let { Hint(stringResource(R.string.engine_bundled_with, it)) }
    LastCheck(model)
    val downloading = model.queue.active != null
    val free = !model.busy && !downloading
    OutlinedButton(enabled = !model.busy, onClick = model::checkForUpdate) {
        Text(stringResource(R.string.engine_check))
    }
    model.availableUpdate?.let { version ->
        Button(enabled = free, onClick = model::installUpdate) {
            Text(stringResource(R.string.engine_install, version))
        }
    }
    if (installed?.bundled == false) {
        OutlinedButton(enabled = free, onClick = model::rollback) { Text(stringResource(R.string.engine_earlier)) }
    }
    if (downloading) Hint(stringResource(R.string.engine_busy_hint))
    model.message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (model.cancellable) {
        OutlinedButton(onClick = model::cancelUpdate) { Text(stringResource(R.string.engine_cancel)) }
    }
}
