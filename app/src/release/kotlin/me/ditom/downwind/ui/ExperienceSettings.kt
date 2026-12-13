package me.ditom.downwind.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.ditom.downwind.AppPreferences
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

        SettingsGroup(stringResource(R.string.settings_group_motion)) {
            SegmentedControl(
                MotionChoice.entries, preferences.motion,
                label = { stringResource(it.nameRes()) },
                onSelect = { preferences.motion = it },
            )
            Hint(profileText(R.string.settings_motion_hint, R.string.settings_motion_hint_detailed))
            FlowSwitchRow(
                stringResource(R.string.settings_haptics), preferences.haptics, { preferences.haptics = it },
                summary = profileText(R.string.settings_haptics_hint_simple, R.string.settings_haptics_hint),
            )
        }

        SettingsGroup(stringResource(R.string.settings_group_home)) {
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
