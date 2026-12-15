package me.ditom.downwind.ui

import android.webkit.WebView
import me.ditom.downwind.ExperienceProfile
import androidx.compose.runtime.remember
import me.ditom.downwind.presentation.EngineComponent
import me.ditom.downwind.presentation.collapsesComponents
import me.ditom.downwind.presentation.engineComponents
import me.ditom.downwind.presentation.showsComponentDetail
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.EngineViewModel
import me.ditom.downwind.R
import me.ditom.downwind.UpdateCheckChoice
import me.ditom.downwind.presentation.EngineActions
import me.ditom.downwind.presentation.EngineKind
import me.ditom.downwind.presentation.EngineSnapshot
import me.ditom.downwind.presentation.RecoveryState
import me.ditom.downwind.presentation.UpdateCheckRecord
import me.ditom.downwind.presentation.UpdateState
import me.ditom.downwind.presentation.engineActions
import me.ditom.downwind.presentation.engineSnapshot
import me.ditom.downwind.presentation.recoveryState
import me.ditom.downwind.presentation.showsRecoveryPanel
import me.ditom.downwind.presentation.showsCheckDetails
import me.ditom.downwind.presentation.showsSafeguards
import me.ditom.downwind.presentation.showsVersionRail
import me.ditom.downwind.presentation.updateState
import me.ditom.downwind.ui.components.PrimaryButton
import me.ditom.downwind.ui.components.RowAction
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.Radii

/**
 * Engine: which yt-dlp is in use, what the last update check found and the controls that change the engine. The
 * rules: nothing checks for an update unless the user taps Check or turned on the check on opening, nothing installs
 * without Install, and an install or a rollback waits while a download runs. What each part says comes from
 * [me.ditom.downwind.presentation] and from facts the app already holds; no check, test or result is made up.
 */
@Composable
internal fun EngineSettings(model: EngineViewModel, preferences: AppPreferences) {
    val profile = LocalExperience.current.profile
    val installed = model.installedEngine
    val downloading = model.queue.active != null
    val record = model.lastCheck
    val installable = model.availableUpdate
    val snapshot = engineSnapshot(installed?.version, installed?.bundled ?: true, model.bundledVersion)
    val state = updateState(model.updateChecking, record, installed?.version, installable)
    val actions = engineActions(model.busy, downloading, installed?.bundled, installable)
    DocumentPage(stringResource(R.string.settings_engine)) {
        SettingsGroup(stringResource(R.string.engine_group_snapshot)) {
            SnapshotPanel(snapshot, showRail = showsVersionRail(profile))
        }
        SettingsGroup(stringResource(R.string.settings_group_updates)) {
            UpdatesPanel(model, state, actions, record, installable)
            Text(stringResource(R.string.engine_check_when), style = MaterialTheme.typography.labelLarge)
            OptionRows(
                UpdateCheckChoice.entries, preferences.updateCheck,
                label = {
                    stringResource(
                        if (it == UpdateCheckChoice.MANUAL) R.string.engine_check_manual else R.string.engine_check_on_open,
                    )
                },
                onSelect = { preferences.updateCheck = it },
                detail = {
                    stringResource(
                        if (it == UpdateCheckChoice.MANUAL) R.string.engine_check_manual_hint
                        else R.string.engine_check_on_open_hint,
                    )
                },
            )
        }
        val recovery = recoveryState(installed?.bundled, downloading, model.busy)
        if (showsRecoveryPanel(profile, recovery)) SettingsGroup(stringResource(R.string.engine_group_recovery)) {
            RecoveryPanel(model, recovery, actions.canRecover)
        }
        SettingsGroup(stringResource(R.string.engine_group_components)) {
            ComponentsPanel(profile, engineComponents(installed?.version, installed?.bundled == false))
        }
    }
}

/** The names and versions the app already records, so nothing is started to draw them. */
@Composable
private fun ComponentsPanel(profile: ExperienceProfile, components: List<EngineComponent>) {
    var open by rememberSaveable { mutableStateOf(false) }
    val collapsed = collapsesComponents(profile)
    if (collapsed) Disclosure(stringResource(R.string.engine_components_show), open) { open = !open }
    if (collapsed && !open) return
    val detailed = showsComponentDetail(profile)
    // A query of the installed package only; it does not load a WebView.
    val webView = remember(detailed) { if (detailed) WebView.getCurrentWebViewPackage()?.versionName else null }
    InfoPanel {
        components.forEach { component ->
            val version = component.version ?: stringResource(R.string.engine_component_updated)
            DetailRow(
                component.name,
                if (detailed) "$version\n" + stringResource(R.string.engine_component_licence, component.identifier)
                else version,
            )
        }
        webView?.let { DetailRow(stringResource(R.string.engine_webview), it) }
    }
}

/** The engine in use, large, with where it came from. An installed update also shows the bundled engine it can fall back to. */
@Composable
private fun SnapshotPanel(snapshot: EngineSnapshot, showRail: Boolean) {
    InfoPanel {
        if (snapshot.kind == EngineKind.READING) {
            Text(stringResource(R.string.status_engine_reading))
            return@InfoPanel
        }
        val version = stringResource(R.string.engine_version, snapshot.version.orEmpty())
        val rail = showRail && snapshot.kind == EngineKind.UPDATED && snapshot.fallbackVersion != null
        Text(
            stringResource(R.string.engine_snapshot_label), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (rail) {
            // The first stop of the rail is the large version itself, so no version is written twice.
            VersionRail(
                version, stringResource(R.string.engine_rail_active),
                stringResource(R.string.engine_version, snapshot.fallbackVersion.orEmpty()),
                stringResource(R.string.engine_rail_bundled),
            )
        } else {
            Text(version, style = MaterialTheme.typography.headlineSmall)
            TextPill(
                stringResource(
                    if (snapshot.kind == EngineKind.BUNDLED) R.string.engine_chip_bundled else R.string.engine_chip_updated,
                ),
            )
        }
        Hint(profileText(R.string.engine_scope_simple, R.string.engine_scope))
    }
}

/**
 * Two linked versions: the engine in use (a filled node) and the bundled engine behind it (an open node). It is drawn
 * from the same two facts the page already shows, so it adds a picture and no claim.
 */
@Composable
private fun VersionRail(active: String, activeNote: String, bundled: String, bundledNote: String) {
    Column {
        RailStop(active, activeNote, filled = true, top = true, bottom = false, large = true)
        RailStop(bundled, bundledNote, filled = false, top = false, bottom = true)
    }
}

@Composable
private fun RailStop(version: String, note: String, filled: Boolean, top: Boolean, bottom: Boolean, large: Boolean = false) {
    val line = Downwind.colors.outline
    val node = MaterialTheme.colorScheme.onSurface
    val surface = MaterialTheme.colorScheme.surface
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.m)) {
        Canvas(Modifier.width(14.dp).fillMaxHeight()) {
            val x = size.width / 2
            val y = (if (large) 19.dp else 12.dp).toPx()
            // The line runs down from the first node and up into the second, so the two read as one connected rail.
            if (top) drawLine(line, Offset(x, y), Offset(x, size.height), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            if (bottom) drawLine(line, Offset(x, 0f), Offset(x, y), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            val radius = 5.dp.toPx()
            if (filled) drawCircle(node, radius, Offset(x, y))
            else {
                drawCircle(surface, radius, Offset(x, y))
                drawCircle(node, radius, Offset(x, y), style = Stroke(2.dp.toPx()))
            }
        }
        Column(Modifier.padding(bottom = if (top) Downwind.spacing.s else 0.dp)) {
            Text(version, style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleSmall)
            Hint(note)
        }
    }
}

@Composable
private fun UpdatesPanel(
    model: EngineViewModel, state: UpdateState, actions: EngineActions, record: UpdateCheckRecord?, installable: String?,
) {
    val profile = LocalExperience.current.profile
    val time = record?.atMillis?.let { dateTime(it) }
    val found = installable ?: record?.version
    InfoPanel {
        // The status is one live region, so a screen reader announces a finished check without a second message.
        Column(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(Downwind.spacing.xs),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s)) {
                StateMark(state)
                Text(stateTitle(state, found), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            }
            Hint(stateDetail(state, time))
        }
        if (showsCheckDetails(profile)) {
            DetailRow(
                stringResource(R.string.engine_detail_last_check),
                time ?: stringResource(R.string.engine_detail_never),
            )
            DetailRow(stringResource(R.string.engine_detail_source), stringResource(R.string.engine_source))
        }
        if (actions.showInstall) {
            PrimaryButton(
                stringResource(R.string.engine_install, installable.orEmpty()), onClick = model::installUpdate,
                modifier = Modifier.fillMaxWidth(), enabled = actions.canInstall,
            )
        }
        val check = stringResource(if (record == null) R.string.engine_check else R.string.engine_check_again)
        RowAction(check, check, model::checkForUpdate, Modifier.fillMaxWidth(), enabled = actions.canCheck)
        if (actions.showBusyHint && actions.showInstall) Hint(stringResource(R.string.engine_busy_hint))
        model.message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        if (model.busy && !model.updateChecking) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (model.cancellable) {
            val cancel = stringResource(R.string.engine_cancel)
            RowAction(cancel, cancel, model::cancelUpdate, Modifier.fillMaxWidth())
        }
        Hint(profileText(R.string.engine_updates_note_simple, R.string.engine_updates_note))
        if (showsSafeguards(profile)) Safeguards()
    }
}

@Composable
private fun StateMark(state: UpdateState) {
    val scheme = MaterialTheme.colorScheme
    if (state == UpdateState.CHECKING) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        return
    }
    val (icon, tint) = when (state) {
        UpdateState.AVAILABLE, UpdateState.FOUND_EARLIER -> R.drawable.ic_download to Downwind.colors.info
        UpdateState.FAILED -> R.drawable.ic_status_attention to Downwind.colors.warning
        UpdateState.NO_NEWER -> R.drawable.ic_status_none to scheme.onSurfaceVariant
        else -> R.drawable.ic_status_unknown to scheme.onSurfaceVariant
    }
    Icon(painterResource(icon), null, Modifier.size(20.dp), tint = tint)
}

@Composable
private fun stateTitle(state: UpdateState, version: String?): String = when (state) {
    UpdateState.NOT_CHECKED -> stringResource(R.string.engine_state_not_checked)
    UpdateState.CHECKING -> stringResource(R.string.engine_state_checking)
    UpdateState.NO_NEWER -> stringResource(R.string.engine_state_none)
    UpdateState.AVAILABLE -> stringResource(R.string.engine_state_available, version.orEmpty())
    UpdateState.FOUND_EARLIER -> stringResource(R.string.engine_state_found_earlier, version.orEmpty())
    UpdateState.FAILED -> stringResource(R.string.engine_state_failed)
}

/**
 * The line under the status. It states what the last check did and never calls the engine up to date. Advanced and Full show
 * the time of the check in the Last check row, so the line there leaves it out.
 */
@Composable
private fun stateDetail(state: UpdateState, time: String?): String {
    val inRow = showsCheckDetails(LocalExperience.current.profile)
    val stated = if (inRow) null else time
    return when (state) {
        UpdateState.NOT_CHECKED -> profileText(R.string.engine_detail_not_checked_simple, R.string.engine_detail_not_checked)
        UpdateState.CHECKING -> stringResource(R.string.engine_detail_checking)
        UpdateState.NO_NEWER ->
            if (stated == null) stringResource(R.string.engine_detail_none_untimed)
            else stringResource(R.string.engine_detail_none, stated)
        UpdateState.AVAILABLE ->
            if (stated == null) stringResource(R.string.engine_detail_available_untimed)
            else stringResource(R.string.engine_detail_available, stated)
        UpdateState.FOUND_EARLIER ->
            if (stated == null) stringResource(R.string.engine_detail_found_earlier_untimed)
            else stringResource(R.string.engine_detail_found_earlier, stated)
        UpdateState.FAILED ->
            if (stated == null) stringResource(R.string.engine_detail_failed_untimed)
            else stringResource(R.string.engine_detail_failed, stated)
    }
}

/**
 * What is checked when an update is installed, for the Full profile. Each line describes a rule the app applies before an
 * update is used, as the engine update document records it; none says that a check has already passed.
 */
@Composable
private fun Safeguards() {
    var open by rememberSaveable { mutableStateOf(false) }
    Disclosure(stringResource(R.string.engine_safeguards_title), open) { open = !open }
    if (!open) return
    Column(verticalArrangement = Arrangement.spacedBy(Downwind.spacing.s)) {
        Hint(stringResource(R.string.engine_safeguards_intro))
        listOf(
            R.string.engine_safe_signature_title to R.string.engine_safe_signature,
            R.string.engine_safe_sha_title to R.string.engine_safe_sha,
            R.string.engine_safe_version_title to R.string.engine_safe_version,
            R.string.engine_safe_offline_title to R.string.engine_safe_offline,
            R.string.engine_safe_fallback_title to R.string.engine_safe_fallback,
        ).forEach { (title, text) ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                Hint(stringResource(text))
            }
        }
        Hint(stringResource(R.string.engine_safeguards_limit))
    }
}

/**
 * Use earlier engine, apart from the updates above: a quieter panel with a bar at its edge. It says what the action is for
 * and whether it is available now. The button keeps the behaviour it had, and there is no new way to recover.
 */
@Composable
private fun RecoveryPanel(model: EngineViewModel, state: RecoveryState, canRecover: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radii.medium)
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).background(scheme.surfaceVariant)
            .border(Borders.hairline, Downwind.colors.hairline, shape),
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(Downwind.colors.outline))
        Column(
            Modifier.weight(1f).padding(Downwind.spacing.m),
            verticalArrangement = Arrangement.spacedBy(Downwind.spacing.s),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s)) {
                Icon(painterResource(R.drawable.ic_engine_recovery), null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                Text(stringResource(R.string.engine_earlier), style = MaterialTheme.typography.titleMedium)
            }
            Hint(profileText(R.string.engine_recovery_about_simple, R.string.engine_recovery_about))
            when (state) {
                RecoveryState.UNKNOWN -> Hint(stringResource(R.string.engine_recovery_unknown))
                RecoveryState.NOT_NEEDED -> Hint(stringResource(R.string.engine_recovery_not_needed))
                RecoveryState.WAITING, RecoveryState.AVAILABLE -> {
                    val earlier = stringResource(R.string.engine_earlier)
                    RowAction(earlier, earlier, model::rollback, Modifier.fillMaxWidth(), enabled = canRecover)
                    if (state == RecoveryState.WAITING && !model.busy) Hint(stringResource(R.string.engine_busy_hint))
                }
            }
        }
    }
}
