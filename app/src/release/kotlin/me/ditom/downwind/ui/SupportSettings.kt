package me.ditom.downwind.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.ditom.downwind.R

/** Support &amp; Diagnostics is a later substage: the page only says so. It reads, collects and sends nothing. */
@Composable
internal fun SupportSettings() {
    SettingsPage(stringResource(R.string.settings_support)) {
        InfoPanel {
            TextPill(stringResource(R.string.support_in_development))
            Hint(stringResource(R.string.support_in_development_text))
        }
    }
}
