package me.ditom.downwind.ui

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.AudioFileChoice
import me.ditom.downwind.DownloadPreferences
import me.ditom.downwind.FrameRateChoice
import me.ditom.downwind.MediaKindChoice
import me.ditom.downwind.QualityChoice
import me.ditom.downwind.R
import me.ditom.downwind.VideoFileChoice
import me.ditom.downwind.download.MAX_CONCURRENT_JOBS
import me.ditom.downwind.presentation.collapsesFormatOptions
import me.ditom.downwind.ui.components.RowAction
import me.ditom.downwind.ui.components.SegmentedControl

/**
 * Preferences: what a new listing starts with selected, how many downloads may run at once, and whether a finished
 * download is announced. Nothing here changes a queued download or removes a choice from a video; a lower limit stops no
 * running download, and a higher one lets waiting downloads start when the queue is running.
 */
@Composable
internal fun PreferencesSettings(preferences: AppPreferences, resetOpen: Boolean, onResetClosed: () -> Unit) {
    val downloads = preferences.downloads
    SettingsPage(stringResource(R.string.settings_preferences)) {
        SettingsGroup(stringResource(R.string.prefs_group_type)) {
            SegmentedControl(
                MediaKindChoice.entries, downloads.kind,
                label = { stringResource(it.nameRes()) },
                onSelect = { kind -> preferences.changeDownloads { it.copy(kind = kind) } },
            )
            Hint(profileText(R.string.prefs_type_hint_simple, R.string.prefs_type_hint))
        }

        SettingsGroup(stringResource(R.string.prefs_group_quality)) {
            Hint(stringResource(R.string.prefs_quality_hint))
            OptionRows(
                QualityChoice.entries, downloads.quality,
                label = { it.displayName() },
                onSelect = { quality -> preferences.changeDownloads { it.copy(quality = quality) } },
            )
            FlowSwitchRow(
                stringResource(R.string.prefs_avoid_unplayable), downloads.avoidUnplayable,
                { on -> preferences.changeDownloads { it.copy(avoidUnplayable = on) } },
                summary = profileText(
                    R.string.prefs_avoid_unplayable_hint_simple, R.string.prefs_avoid_unplayable_hint,
                    R.string.prefs_avoid_unplayable_hint_full,
                ),
            )
        }

        FormatOptions(preferences, downloads)

        ConcurrentOptions(preferences)

        NotificationOptions(preferences)
    }
    if (resetOpen) ConfirmDialog(
        title = stringResource(R.string.reset_preferences_title),
        text = stringResource(R.string.reset_preferences_text),
        confirm = stringResource(R.string.reset_confirm),
        onConfirm = {
            preferences.resetPreferences()
            onResetClosed()
        },
        onDismiss = onResetClosed,
        dismiss = stringResource(R.string.custom_cancel),
        destructive = true,
    )
}

/** Frame rate and file formats. Simple keeps them under "More options", open already when one of them is set. */
@Composable
private fun FormatOptions(preferences: AppPreferences, downloads: DownloadPreferences) {
    val collapsed = collapsesFormatOptions(LocalExperience.current.profile)
    var open by rememberSaveable {
        mutableStateOf(
            downloads.frameRate != FrameRateChoice.AUTOMATIC || downloads.videoFile != VideoFileChoice.AUTOMATIC ||
                downloads.audioFile != AudioFileChoice.AUTOMATIC,
        )
    }
    if (collapsed) Disclosure(stringResource(R.string.prefs_more_options), open) { open = !open }
    if (collapsed && !open) return

    SettingsGroup(stringResource(R.string.prefs_group_frame_rate)) {
        SegmentedControl(
            FrameRateChoice.entries, downloads.frameRate,
            label = {
                stringResource(if (it == FrameRateChoice.AUTOMATIC) R.string.prefs_automatic else R.string.prefs_standard_rate)
            },
            onSelect = { rate -> preferences.changeDownloads { it.copy(frameRate = rate) } },
        )
        Hint(profileText(R.string.prefs_frame_rate_hint_simple, R.string.prefs_frame_rate_hint))
    }

    SettingsGroup(stringResource(R.string.prefs_group_video_format)) {
        SegmentedControl(
            VideoFileChoice.entries, downloads.videoFile,
            label = {
                when (it) {
                    VideoFileChoice.AUTOMATIC -> stringResource(R.string.prefs_automatic)
                    VideoFileChoice.MP4 -> "MP4"
                    VideoFileChoice.WEBM -> "WebM"
                }
            },
            onSelect = { file -> preferences.changeDownloads { it.copy(videoFile = file) } },
        )
        Hint(profileText(R.string.prefs_video_format_hint_simple, R.string.prefs_video_format_hint))
    }

    SettingsGroup(stringResource(R.string.prefs_group_audio_format)) {
        SegmentedControl(
            AudioFileChoice.entries, downloads.audioFile,
            label = { it.displayName() },
            onSelect = { file -> preferences.changeDownloads { it.copy(audioFile = file) } },
        )
        Hint(profileText(R.string.prefs_audio_format_hint_simple, R.string.prefs_audio_format_hint))
    }
}

/** How many downloads may run at once. In every profile; only the depth of the hint differs. */
@Composable
private fun ConcurrentOptions(preferences: AppPreferences) {
    SettingsGroup(stringResource(R.string.prefs_group_concurrent)) {
        SegmentedControl(
            (1..MAX_CONCURRENT_JOBS).toList(), preferences.concurrentDownloads,
            label = { it.toString() },
            onSelect = { preferences.concurrentDownloads = it },
        )
        Hint(profileText(R.string.prefs_concurrent_hint_simple, R.string.prefs_concurrent_hint, R.string.prefs_concurrent_hint_full))
    }
}

@Composable
private fun NotificationOptions(preferences: AppPreferences) {
    val context = LocalContext.current
    // Read again when the window regains focus, so a change made in Android's settings is seen on return.
    val focused = LocalWindowInfo.current.isWindowFocused
    val shown = remember(focused) {
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }
    SettingsGroup(stringResource(R.string.prefs_group_notifications)) {
        FlowSwitchRow(
            stringResource(R.string.prefs_notify), preferences.notifyCompleted, { preferences.notifyCompleted = it },
            summary = stringResource(R.string.prefs_notify_hint),
        )
        if (!shown) Hint(stringResource(R.string.prefs_notifications_off))
        val label = stringResource(R.string.prefs_notification_settings)
        RowAction(label, label, {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                )
            } catch (_: ActivityNotFoundException) {
                // No such screen on this Android; the line above still says what is wrong.
            }
        })
    }
}

internal fun MediaKindChoice.nameRes() =
    if (this == MediaKindChoice.VIDEO) R.string.format_video else R.string.format_audio

@Composable
internal fun QualityChoice.displayName(): String = when (this) {
    QualityChoice.AUTOMATIC -> stringResource(R.string.prefs_automatic)
    QualityChoice.P2160 -> stringResource(R.string.prefs_quality_4k)
    else -> "${height}p"
}

@Composable
internal fun AudioFileChoice.displayName(): String =
    if (this == AudioFileChoice.AUTOMATIC) stringResource(R.string.prefs_automatic) else name
