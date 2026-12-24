package me.ditom.downwind.ui

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import me.ditom.downwind.ui.theme.MinTouchTarget
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.DensityChoice
import me.ditom.downwind.EngineViewModel
import me.ditom.downwind.LibraryViewModel
import me.ditom.downwind.MediaKindChoice
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.MotionChoice
import me.ditom.downwind.R
import me.ditom.downwind.presentation.NetworkSnapshot
import me.ditom.downwind.presentation.SettingsCategory
import me.ditom.downwind.presentation.StatusReport
import me.ditom.downwind.ThemeChoice
import me.ditom.downwind.presentation.DirectoryLine
import me.ditom.downwind.presentation.animates
import me.ditom.downwind.presentation.directoryLines
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.ui.components.nameRes
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens

/*
 * Settings is a directory of categories, each a page of its own. To add a category: add it to [SettingsCategory], give it
 * its title, icon, description and summary below, and add its page to the `when` in [SettingsScreen]. The directory lists
 * every entry of the enum, so nothing else changes and nothing empty is ever shown.
 */

internal val SettingsCategory.title
    get() = when (this) {
        SettingsCategory.APPEARANCE -> R.string.settings_appearance
        SettingsCategory.PREFERENCES -> R.string.settings_preferences
        SettingsCategory.EXPERIENCE -> R.string.settings_experience
        SettingsCategory.FILES -> R.string.settings_files
        SettingsCategory.ENGINE -> R.string.settings_engine
        SettingsCategory.SUPPORT -> R.string.settings_support
    }

private val SettingsCategory.icon
    get() = when (this) {
        SettingsCategory.APPEARANCE -> R.drawable.ic_settings_appearance
        SettingsCategory.PREFERENCES -> R.drawable.ic_settings_preferences
        SettingsCategory.EXPERIENCE -> R.drawable.ic_settings_experience
        SettingsCategory.FILES -> R.drawable.ic_settings_files
        SettingsCategory.ENGINE -> R.drawable.ic_status_engine
        SettingsCategory.SUPPORT -> R.drawable.ic_settings_support
    }

/** The description under a directory row. Simple has its own wording where [directoryLines] shows one. */
@Composable
private fun SettingsCategory.about() = when (this) {
    // Simple reads the current choices here instead.
    SettingsCategory.APPEARANCE -> stringResource(R.string.settings_appearance_about)
    SettingsCategory.PREFERENCES ->
        profileText(R.string.settings_preferences_about_simple, R.string.settings_preferences_about)
    SettingsCategory.EXPERIENCE ->
        profileText(R.string.settings_experience_about_simple, R.string.settings_experience_about)
    SettingsCategory.FILES -> profileText(R.string.settings_files_about_simple, R.string.settings_files_about)
    SettingsCategory.ENGINE -> profileText(R.string.settings_engine_about_simple, R.string.settings_engine_about)
    SettingsCategory.SUPPORT -> stringResource(R.string.settings_support_about)
}

/** The page's Reset, if it has one, as a quiet action for the top bar. */
@Composable
internal fun SettingsBarActions(page: SettingsCategory?, onReset: () -> Unit) {
    val description = when (page) {
        SettingsCategory.APPEARANCE -> R.string.settings_reset
        SettingsCategory.PREFERENCES -> R.string.settings_reset_preferences
        SettingsCategory.EXPERIENCE -> R.string.settings_reset_experience
        else -> return
    }
    val label = stringResource(R.string.settings_reset_short)
    val text = stringResource(description)
    TextButton(
        onClick = onReset,
        modifier = Modifier.heightIn(min = MinTouchTarget).semantics { contentDescription = text },
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
    ) { Text(label, style = MaterialTheme.typography.labelLarge) }
}

/** The directory, or the page [page] when one is open. Pages cross-fade; with motion off they switch at once. */
@Composable
internal fun SettingsScreen(
    model: EngineViewModel, preferences: AppPreferences, page: SettingsCategory?, onOpen: (SettingsCategory) -> Unit,
    resetFor: SettingsCategory?, onResetClosed: () -> Unit,
    library: LibraryViewModel, onOpenQueue: () -> Unit, onTextSizeChanged: () -> Unit,
    activity: ComponentActivity, status: StatusReport, network: NetworkSnapshot, onOpenUpdates: () -> Unit,
) {
    // Reads the engine's local files only; nothing here checks for an update or touches the network.
    LaunchedEffect(model) { model.refresh() }
    val motion = LocalExperience.current.motion
    Crossfade(
        targetState = page,
        modifier = Modifier.fillMaxSize(),
        animationSpec = if (motion.animates) tween(motionMillis(MotionTokens.SETTINGS_PAGE, motion)) else snap(),
        label = "settingsPage",
    ) { shown ->
        when (shown) {
            null -> SettingsDirectory(model, preferences, onOpen)
            SettingsCategory.APPEARANCE ->
                AppearanceSettings(preferences, resetFor == SettingsCategory.APPEARANCE, onResetClosed, onTextSizeChanged)
            SettingsCategory.PREFERENCES ->
                PreferencesSettings(preferences, resetFor == SettingsCategory.PREFERENCES, onResetClosed)
            SettingsCategory.EXPERIENCE ->
                ExperienceSettings(preferences, resetFor == SettingsCategory.EXPERIENCE, onResetClosed)
            SettingsCategory.FILES -> FilesSettings(preferences, library, onOpenQueue)
            SettingsCategory.ENGINE -> EngineSettings(model, preferences)
            SettingsCategory.SUPPORT -> SupportSettings(activity, model, preferences, status, network, onOpen, onOpenQueue, onOpenUpdates)
        }
    }
}

@Composable
private fun SettingsDirectory(model: EngineViewModel, preferences: AppPreferences, onOpen: (SettingsCategory) -> Unit) {
    val spacing = Downwind.spacing
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(spacing.page),
            verticalArrangement = Arrangement.spacedBy(spacing.s + spacing.rowExtra),
        ) {
            val profile = LocalExperience.current.profile
            SettingsCategory.entries.forEach { category ->
                val lines = directoryLines(profile, category, model.availableUpdate != null)
                // Simple's one line is drawn as a description; only an update notice takes the stronger summary style.
                val alone = lines.size == 1
                SettingsDirectoryRow(
                    icon = category.icon,
                    title = stringResource(category.title),
                    description = when {
                        DirectoryLine.DESCRIPTION in lines -> category.about()
                        alone && DirectoryLine.SUMMARY in lines -> summary(category, model, preferences)
                        else -> null
                    },
                    summary = when {
                        DirectoryLine.UPDATE_NOTICE in lines -> stringResource(R.string.status_detail_update)
                        !alone && DirectoryLine.SUMMARY in lines -> summary(category, model, preferences)
                        else -> null
                    },
                    onClick = { onOpen(category) },
                )
            }
        }
    }
}

/** The current choices of a category, in one line. With dynamic colours on, the wallpaper is the accent, so it says so. */
@Composable
private fun summary(category: SettingsCategory, model: EngineViewModel, preferences: AppPreferences): String =
    when (category) {
        SettingsCategory.APPEARANCE -> {
            val appearance = preferences.appearance
            val dynamic = appearance.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            profileText(
                R.string.settings_appearance_summary_simple, R.string.settings_appearance_summary,
                args = arrayOf(
                    stringResource(appearance.theme.nameRes()),
                    if (dynamic) profileText(R.string.settings_summary_wallpaper, R.string.settings_dynamic)
                    else stringResource(appearance.accent.nameRes()),
                    stringResource(appearance.density.nameRes()),
                ),
            )
        }
        SettingsCategory.PREFERENCES -> {
            val downloads = preferences.downloads
            stringResource(
                R.string.settings_preferences_summary, stringResource(downloads.kind.nameRes()),
                if (downloads.kind == MediaKindChoice.VIDEO) downloads.quality.displayName()
                else downloads.audioFile.displayName(),
            )
        }
        SettingsCategory.EXPERIENCE -> stringResource(
            R.string.settings_experience_summary,
            stringResource((preferences.profile ?: me.ditom.downwind.ExperienceProfile.SIMPLE).title),
            stringResource(preferences.motion.nameRes()),
        )
        SettingsCategory.ENGINE -> {
            val installed = model.installedEngine
            if (installed == null) stringResource(R.string.status_engine_reading)
            else {
                val base = stringResource(
                    R.string.settings_engine_summary, installed.version,
                    stringResource(if (installed.bundled) R.string.engine_kind_bundled else R.string.engine_kind_updated),
                )
                if (model.availableUpdate != null) stringResource(R.string.settings_engine_summary_update, base) else base
            }
        }
        SettingsCategory.FILES -> MediaPublisher.FOLDER
        SettingsCategory.SUPPORT -> stringResource(R.string.support_summary)
    }

internal fun ThemeChoice.nameRes() = when (this) {
    ThemeChoice.SYSTEM -> R.string.theme_system_short
    ThemeChoice.LIGHT -> R.string.theme_light
    ThemeChoice.DARK -> R.string.theme_dark
    ThemeChoice.OLED -> R.string.theme_oled
}

internal fun DensityChoice.nameRes() = when (this) {
    DensityChoice.COMPACT -> R.string.density_compact
    DensityChoice.BALANCED -> R.string.density_balanced
    DensityChoice.SPACIOUS -> R.string.density_spacious
}

internal fun MotionChoice.nameRes() = when (this) {
    MotionChoice.SYSTEM -> R.string.motion_system
    MotionChoice.NORMAL -> R.string.motion_normal
    MotionChoice.REDUCED -> R.string.motion_reduced
    MotionChoice.OFF -> R.string.motion_off
}
