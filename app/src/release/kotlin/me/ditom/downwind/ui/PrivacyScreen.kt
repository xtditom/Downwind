package me.ditom.downwind.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.ditom.downwind.R
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.ui.theme.Downwind

/**
 * A summary of what the app does with data, in plain facts that the code and the docs support. The full Privacy Policy
 * is `PRIVACY.md` in the repository, linked below ([DocumentLinks]). The page is the same in every experience profile.
 */
@Composable
internal fun PrivacyScreen(activity: ComponentActivity) {
    var failed by rememberSaveable { mutableStateOf(false) }
    DocumentPage(stringResource(R.string.about_privacy)) {
        StatusPanel(
            pills = listOf(R.string.document_in_development, R.string.document_provisional),
            text = stringResource(R.string.privacy_banner),
        )
        SettingsGroup(stringResource(R.string.privacy_device_title)) {
            InfoPanel { Text(stringResource(R.string.privacy_device_text)) }
        }
        SettingsGroup(stringResource(R.string.privacy_network_title)) {
            Hint(stringResource(R.string.privacy_network_intro))
            RowGroup {
                Destination(R.string.privacy_dest_youtube, R.string.privacy_net_youtube)
                RowDivider()
                Destination(R.string.privacy_dest_images, R.string.privacy_net_images)
                RowDivider()
                Destination(R.string.privacy_dest_github, R.string.privacy_net_github)
            }
        }
        SettingsGroup(stringResource(R.string.privacy_stored_title)) {
            InfoPanel(gap = Downwind.spacing.m) {
                Entry(R.string.privacy_store_settings, R.string.privacy_stored_settings)
                Entry(R.string.privacy_store_queue, R.string.privacy_stored_queue)
                Entry(R.string.privacy_store_lookup, R.string.privacy_stored_lookup)
                Entry(R.string.privacy_store_images, R.string.privacy_stored_images)
                Entry(R.string.privacy_store_files, R.string.privacy_stored_files, MediaPublisher.FOLDER)
            }
        }
        SettingsGroup(stringResource(R.string.privacy_controls_title)) {
            InfoPanel(gap = Downwind.spacing.m) {
                Entry(R.string.privacy_control_images, R.string.privacy_control_images_text)
                Entry(R.string.privacy_control_engine, R.string.privacy_control_engine_text)
                Entry(R.string.privacy_control_app, R.string.privacy_control_app_text)
            }
        }
        OutlinedButton(onClick = { failed = !open(activity, DocumentLinks.PRIVACY_POLICY) }) {
            Text(stringResource(R.string.privacy_open_document))
        }
        if (failed) Text(stringResource(R.string.about_no_browser))
    }
}

/** The status of a document page: word pills and one plain sentence, on a hairline panel. */
@Composable
internal fun StatusPanel(pills: List<Int>, text: String) {
    InfoPanel {
        PillRow { pills.forEach { TextPill(stringResource(it)) } }
        Text(text)
    }
}

/** One place the app connects to: its name, then what for and when. */
@Composable
private fun Destination(name: Int, text: Int) {
    Column(
        Modifier.fillMaxWidth().padding(Downwind.spacing.m),
        verticalArrangement = Arrangement.spacedBy(Downwind.spacing.xs),
    ) {
        Text(stringResource(name), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(text))
    }
}

@Composable
private fun Entry(title: Int, text: Int, vararg args: Any) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(text, *args))
    }
}
