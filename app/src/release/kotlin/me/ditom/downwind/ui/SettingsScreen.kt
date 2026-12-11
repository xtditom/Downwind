package me.ditom.downwind.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.EngineViewModel
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.MotionChoice
import me.ditom.downwind.R
import me.ditom.downwind.SettingsCategory
import me.ditom.downwind.Terminology
import me.ditom.downwind.ThemeChoice

internal val SettingsCategory.title
    get() = when (this) {
        SettingsCategory.APPEARANCE -> R.string.settings_appearance
        SettingsCategory.EXPERIENCE -> R.string.settings_experience
        SettingsCategory.ENGINE -> R.string.settings_engine
    }

/** The categories that have settings today. Asked for one, it shows that one open and the others closed. */
@Composable
internal fun SettingsScreen(
    model: EngineViewModel, preferences: AppPreferences, requested: SettingsCategory?, onShown: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(SettingsCategory.entries.map { it.name }) }
    LaunchedEffect(model) { model.refresh() }
    LaunchedEffect(requested) {
        if (requested != null) {
            open = listOf(requested.name)
            onShown()
        }
    }
    // A focused category is at most a few headings down, so no scrolling is needed to reach it.
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SettingsCategory.entries.forEach { category ->
            val expanded = category.name in open
            ExpandableSection(
                stringResource(category.title), expanded,
                { open = if (expanded) open - category.name else open + category.name },
            ) {
                when (category) {
                    SettingsCategory.APPEARANCE -> Appearance(preferences)
                    SettingsCategory.EXPERIENCE -> ExperienceSettings(preferences)
                    SettingsCategory.ENGINE -> Engine(model)
                }
            }
        }
    }
}

@Composable
private fun Appearance(preferences: AppPreferences) {
    SectionTitle(stringResource(R.string.settings_theme))
    ChoiceGroup(
        ThemeChoice.entries, preferences.theme,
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
        onSelect = { preferences.theme = it },
    )
    SectionTitle(stringResource(R.string.settings_motion))
    ChoiceGroup(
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
    SwitchRow(stringResource(R.string.settings_tips), preferences.tips) { preferences.tips = it }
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
