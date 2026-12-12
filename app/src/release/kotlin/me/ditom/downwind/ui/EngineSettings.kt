package me.ditom.downwind.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import me.ditom.downwind.EngineViewModel
import me.ditom.downwind.R
import me.ditom.downwind.ui.components.PrimaryButton
import me.ditom.downwind.ui.components.RowAction
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.Radii
import me.ditom.downwind.ui.components.hairlineCard
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape

/**
 * Engine & Updates: which yt-dlp is in use, and the controls that change it. They behave exactly as before: nothing
 * checks for an update unless the user taps Check, and an install or a rollback waits while a download runs.
 */
@Composable
internal fun EngineSettings(model: EngineViewModel) {
    val installed = model.installedEngine
    val downloading = model.queue.active != null
    val free = !model.busy && !downloading
    SettingsPage(stringResource(R.string.settings_engine)) {
        SettingsGroup(stringResource(R.string.settings_group_engine)) {
            Column(
                Modifier.fillMaxWidth().hairlineCard(RoundedCornerShape(Radii.medium)).padding(Downwind.spacing.m),
                verticalArrangement = Arrangement.spacedBy(Downwind.spacing.s),
            ) {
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
            }
        }
        SettingsGroup(stringResource(R.string.settings_group_updates)) {
            Hint(profileText(R.string.engine_updates_note_simple, R.string.engine_updates_note, R.string.engine_updates_note_full))
            val check = stringResource(R.string.engine_check)
            RowAction(check, check, model::checkForUpdate, Modifier.fillMaxWidth(), enabled = !model.busy)
            model.availableUpdate?.let { version ->
                PrimaryButton(
                    stringResource(R.string.engine_install, version), onClick = model::installUpdate,
                    modifier = Modifier.fillMaxWidth(), enabled = free,
                )
            }
            if (installed?.bundled == false) {
                val earlier = stringResource(R.string.engine_earlier)
                RowAction(earlier, earlier, model::rollback, Modifier.fillMaxWidth(), enabled = free)
            }
            if (downloading) Hint(stringResource(R.string.engine_busy_hint))
            model.message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (model.cancellable) {
                val cancel = stringResource(R.string.engine_cancel)
                RowAction(cancel, cancel, model::cancelUpdate, Modifier.fillMaxWidth())
            }
        }
    }
}
