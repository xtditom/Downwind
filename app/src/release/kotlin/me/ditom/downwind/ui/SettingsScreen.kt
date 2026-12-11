package me.ditom.downwind.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.SettingsViewModel
import me.ditom.downwind.ThemeChoice

@Composable
internal fun SettingsScreen(model: SettingsViewModel) {
    val context = LocalContext.current
    val preferences = remember(context) { AppPreferences.get(context) }
    LaunchedEffect(model) { model.refresh() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionTitle("Appearance")
        Column(Modifier.selectableGroup()) {
            ThemeChoice.entries.forEach { choice ->
                val selected = preferences.theme == choice
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(selected = selected, role = Role.RadioButton) { preferences.theme = choice }
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Text(choice.label)
                }
            }
        }
        Engine(model)
        SectionTitle("About")
        val version = remember(context) {
            context.packageManager.getPackageInfo(context.packageName, 0).let { "${it.versionName} (${it.longVersionCode})" }
        }
        Text("Downwind $version")
        Hint("Downloads and processes media on this device. No account, ads or analytics.")
        Hint("Download only videos you are allowed to.")
    }
}

@Composable
private fun Engine(model: SettingsViewModel) {
    SectionTitle("Download engine")
    val installed = model.installedEngine
    Text(
        if (installed == null) "Reading the engine version…"
        else "In use: yt-dlp ${installed.version}${if (installed.bundled) " (bundled)" else " (updated)"}",
    )
    model.bundledVersion?.let { Hint("Bundled with the app: yt-dlp $it") }
    val downloading = model.queue.active != null
    val free = !model.busy && !downloading
    OutlinedButton(enabled = !model.busy, onClick = model::checkForUpdate) { Text("Check for engine update") }
    model.availableUpdate?.let { version ->
        Button(enabled = free, onClick = model::installUpdate) { Text("Install yt-dlp $version") }
    }
    if (installed?.bundled == false) {
        OutlinedButton(enabled = free, onClick = model::rollback) { Text("Use earlier engine") }
    }
    if (downloading) Hint("The engine can be changed when nothing is downloading.")
    model.message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (model.cancellable) OutlinedButton(onClick = model::cancelUpdate) { Text("Cancel update") }
}
