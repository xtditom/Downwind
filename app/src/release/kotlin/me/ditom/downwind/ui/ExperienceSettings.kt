package me.ditom.downwind.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.ditom.downwind.AfterAddChoice
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.DownloadsTabChoice
import me.ditom.downwind.NavLabelChoice
import me.ditom.downwind.StartScreen
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.MotionChoice
import me.ditom.downwind.QualityPresentation
import me.ditom.downwind.R
import me.ditom.downwind.ui.components.LocalHaptics
import me.ditom.downwind.ui.components.SegmentedControl
import me.ditom.downwind.ui.theme.Downwind

/**
 * Experience: the profile as three cards that compare what each shows, then the rest in three groups. Changing the profile
 * changes what the screens show and which of these are offered; it never erases a stored preference.
 */
@Composable
internal fun ExperienceSettings(preferences: AppPreferences, resetOpen: Boolean, onResetClosed: () -> Unit) {
    val profile = preferences.profile ?: ExperienceProfile.SIMPLE
    val haptics = LocalHaptics.current
    val spacing = Downwind.spacing
    SettingsPage(stringResource(R.string.settings_experience)) {
        SettingsGroup(stringResource(R.string.profile_title)) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(spacing.s + spacing.rowExtra)) {
                ExperienceProfile.entries.forEach { option ->
                    ProfileCard(option, option == profile) {
                        if (option != profile) haptics.tick()
                        preferences.profile = option
                    }
                }
            }
        }

        NavigationOptions(preferences)

        SettingsGroup(stringResource(R.string.settings_group_motion)) {
            SegmentedControl(
                MotionChoice.entries, preferences.motion,
                label = { stringResource(it.nameRes()) },
                onSelect = { preferences.motion = it },
            )
            Hint(
                profileText(
                    R.string.settings_motion_hint, R.string.settings_motion_hint_detailed,
                    R.string.settings_motion_hint_full,
                ),
            )
            FlowSwitchRow(
                stringResource(R.string.settings_haptics), preferences.haptics, { preferences.haptics = it },
                summary = profileText(R.string.settings_haptics_hint_simple, R.string.settings_haptics_hint),
            )
        }

        SettingsGroup(stringResource(R.string.settings_group_home)) {
            FlowSwitchRow(
                stringResource(R.string.settings_strip), preferences.navigation.strip,
                { on -> preferences.changeNavigation { it.copy(strip = on) } },
                summary = profileText(R.string.settings_strip_hint_simple, R.string.settings_strip_hint),
            )
            FlowSwitchRow(
                stringResource(R.string.settings_tips), preferences.tips, { preferences.tips = it },
                summary = profileText(R.string.settings_tips_hint, R.string.settings_tips_hint_detailed),
            )
            FlowSwitchRow(
                profileText(R.string.settings_thumbnails_simple, R.string.settings_thumbnails),
                preferences.thumbnails, { preferences.thumbnails = it },
                summary = profileText(
                    R.string.settings_thumbnails_hint_simple, R.string.settings_thumbnails_hint,
                    R.string.settings_thumbnails_hint_full,
                ),
            )
        }

        SettingsGroup(stringResource(R.string.settings_group_format)) {
            OptionRows(
                QualityPresentation.entries, preferences.qualityPresentation,
                label = {
                    stringResource(
                        when (it) {
                            QualityPresentation.AUTOMATIC -> R.string.presentation_automatic
                            QualityPresentation.FRIENDLY_BADGES -> R.string.presentation_badges
                            QualityPresentation.NORMAL_TEXT -> R.string.presentation_text
                        },
                    )
                },
                onSelect = { preferences.qualityPresentation = it },
                detail = {
                    when (it) {
                        QualityPresentation.AUTOMATIC ->
                            profileText(R.string.presentation_automatic_hint_simple, R.string.presentation_automatic_hint)
                        QualityPresentation.FRIENDLY_BADGES ->
                            profileText(R.string.presentation_badges_hint_simple, R.string.presentation_badges_hint)
                        QualityPresentation.NORMAL_TEXT ->
                            profileText(R.string.presentation_text_hint_simple, R.string.presentation_text_hint)
                    }
                },
            )
        }
    }
    if (resetOpen) ConfirmDialog(
        title = stringResource(R.string.reset_experience_title),
        text = stringResource(R.string.reset_experience_text),
        confirm = stringResource(R.string.reset_confirm),
        onConfirm = {
            preferences.resetExperience()
            onResetClosed()
        },
        onDismiss = onResetClosed,
        dismiss = stringResource(R.string.custom_cancel),
        destructive = true,
    )
}

/** Where the app opens and where it moves to. None of it changes what a screen offers. */
@Composable
private fun NavigationOptions(preferences: AppPreferences) {
    val navigation = preferences.navigation
    SettingsGroup(stringResource(R.string.settings_group_navigation)) {
        LabelledChoice(
            stringResource(R.string.settings_start), StartScreen.entries, navigation.start,
            label = {
                stringResource(
                    when (it) {
                        StartScreen.HOME -> R.string.nav_home
                        StartScreen.DOWNLOADS -> R.string.nav_downloads
                        StartScreen.LAST_USED -> R.string.settings_start_last
                    },
                )
            },
            onSelect = { start -> preferences.changeNavigation { it.copy(start = start) } },
        )
        LabelledChoice(
            stringResource(R.string.settings_downloads_tab), DownloadsTabChoice.entries, navigation.downloadsTab,
            label = {
                stringResource(
                    when (it) {
                        DownloadsTabChoice.AUTOMATIC -> R.string.prefs_automatic
                        DownloadsTabChoice.QUEUE -> R.string.tab_queue
                        DownloadsTabChoice.HISTORY -> R.string.tab_history
                    },
                )
            },
            onSelect = { tab -> preferences.changeNavigation { it.copy(downloadsTab = tab) } },
            hint = profileText(R.string.settings_downloads_tab_hint_simple, R.string.settings_downloads_tab_hint),
        )
        LabelledChoice(
            stringResource(R.string.settings_after_add), AfterAddChoice.entries, navigation.afterAdd,
            label = {
                stringResource(
                    if (it == AfterAddChoice.STAY) R.string.settings_after_add_stay else R.string.settings_after_add_queue,
                )
            },
            onSelect = { after -> preferences.changeNavigation { it.copy(afterAdd = after) } },
        )
        LabelledChoice(
            stringResource(R.string.settings_nav_labels), NavLabelChoice.entries, navigation.labels,
            label = {
                stringResource(
                    if (it == NavLabelChoice.ICONS_ONLY) R.string.settings_nav_icons else R.string.settings_nav_both,
                )
            },
            onSelect = { labels -> preferences.changeNavigation { it.copy(labels = labels) } },
        )
    }
}

/** A short name over its choices, so several can share one group. */
@Composable
private fun <T> LabelledChoice(
    title: String, options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit,
    hint: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Downwind.spacing.xs)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        SegmentedControl(options, selected, label = label, onSelect = onSelect)
        hint?.let { Hint(it) }
    }
}
