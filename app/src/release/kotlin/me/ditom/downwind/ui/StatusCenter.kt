package me.ditom.downwind.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.presentation.travels
import me.ditom.downwind.ui.components.frosted
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.theme.Radii
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.ditom.downwind.EngineViewModel
import me.ditom.downwind.R
import me.ditom.downwind.presentation.CheckOutcome
import me.ditom.downwind.presentation.NetworkState
import me.ditom.downwind.presentation.StatusLevel

private val StatusLevel.label
    get() = when (this) {
        StatusLevel.CHECKING -> R.string.status_checking
        StatusLevel.PROBLEM -> R.string.status_problem
        StatusLevel.ATTENTION -> R.string.status_attention
        StatusLevel.UNKNOWN -> R.string.status_unknown
        StatusLevel.READY -> R.string.status_ready
    }

/**
 * Each state has its own shape and its own colour, so neither is the only cue. The colours are the theme's status
 * colours and never follow the accent: ready is green, attention amber, problem red, unknown grey and checking blue.
 */
@Composable
internal fun StatusGlyph(level: StatusLevel, description: String?) {
    val colors = Downwind.colors
    if (level == StatusLevel.CHECKING) {
        CircularProgressIndicator(
            Modifier.size(22.dp).semantics { if (description != null) contentDescription = description },
            color = colors.info,
            strokeWidth = 2.dp,
        )
        return
    }
    val (icon, color) = when (level) {
        StatusLevel.READY -> R.drawable.ic_status_ready to colors.success
        StatusLevel.ATTENTION -> R.drawable.ic_status_attention to colors.warning
        StatusLevel.PROBLEM -> R.drawable.ic_status_problem to colors.error
        else -> R.drawable.ic_status_unknown to colors.unknown
    }
    Icon(painterResource(icon), description, tint = color)
}

@Composable
internal fun StatusButton(level: StatusLevel, onClick: () -> Unit) {
    val description = stringResource(R.string.status_icon, stringResource(level.label))
    IconButton(onClick = onClick) { StatusGlyph(level, description) }
}

/**
 * What is currently known, in a small translucent popup that opens from the status glyph. It does not start the
 * engine or make a request; only "Check engine updates" uses the network, through the same verified check as Settings.
 */
@Composable
internal fun StatusDialog(
    activity: ComponentActivity, model: EngineViewModel, level: StatusLevel, network: NetworkState,
    onRefresh: () -> Unit, onManage: () -> Unit, onDismiss: () -> Unit,
) {
    LaunchedEffect(model) {
        onRefresh()
        model.refresh()
    }
    val motion = LocalExperience.current.motion
    val spacing = Downwind.spacing
    val density = LocalDensity.current
    val top = with(density) { WindowInsets.statusBars.getTop(density) + 52.dp.roundToPx() }
    val inset = with(density) { spacing.l.roundToPx() }
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    val millis = motionMillis(MotionTokens.STATUS_CENTER, motion)
    Popup(
        alignment = Alignment.TopEnd,
        offset = IntOffset(-inset, top),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = visible,
            enter = if (motion == MotionLevel.NONE) EnterTransition.None
            else fadeIn(tween(millis)) + if (motion.travels) scaleIn(tween(millis), 0.92f, TransformOrigin(1f, 0f)) else EnterTransition.None,
            exit = ExitTransition.None,
        ) {
            Column(
                Modifier.widthIn(max = 320.dp).heightIn(max = 520.dp)
                    .frosted(RoundedCornerShape(Radii.large), opacity = 0.97f)
                    .verticalScroll(rememberScrollState())
                    .padding(spacing.l),
                verticalArrangement = Arrangement.spacedBy(spacing.m),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
                    StatusGlyph(level, null)
                    Column {
                        Text(stringResource(R.string.status_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                        Text(
                            stringResource(level.label), style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
                Entry(
                    stringResource(R.string.status_network),
                    stringResource(
                        when (network) {
                            NetworkState.VALIDATED -> R.string.status_network_validated
                            NetworkState.UNVALIDATED -> R.string.status_network_unvalidated
                            NetworkState.NONE -> R.string.status_network_none
                            NetworkState.UNKNOWN -> R.string.status_network_unknown
                        },
                    ),
                )
                Engine(model)
                LastCheck(model)
                val version = rememberVersion(activity)
                Entry(stringResource(R.string.brand_wordmark), stringResource(R.string.extras_version, version))
                model.message?.let { Hint(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                Column {
                    TextButton(onClick = { openConnectivity(activity) }) { Text(stringResource(R.string.status_connectivity)) }
                    TextButton(enabled = !model.busy, onClick = model::checkForUpdate) { Text(stringResource(R.string.status_check_now)) }
                    TextButton(onClick = onManage) { Text(stringResource(R.string.status_manage)) }
                    TextButton(onClick = {
                        onRefresh()
                        model.refresh()
                    }) { Text(stringResource(R.string.status_refresh)) }
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.status_close)) }
                }
            }
        }
    }
}

@Composable
private fun Entry(title: String, value: String) {
    Column {
        SectionTitle(title)
        Text(value)
    }
}

@Composable
private fun Engine(model: EngineViewModel) {
    val installed = model.installedEngine
    val lines = listOfNotNull(
        if (installed == null) stringResource(R.string.status_engine_reading)
        else stringResource(
            if (installed.bundled) R.string.status_engine_bundled else R.string.status_engine_updated,
            installed.version,
        ),
        if (model.queue.changingEngine) stringResource(R.string.status_engine_changing) else null,
        if (model.queue.active != null) stringResource(R.string.status_engine_busy) else null,
    )
    Entry(stringResource(R.string.status_engine), lines.joinToString("\n"))
}

@Composable
internal fun LastCheck(model: EngineViewModel) {
    val check = model.lastCheck
    val text = if (check == null) stringResource(R.string.status_check_never)
    else when (check.outcome) {
        CheckOutcome.NEWER_AVAILABLE ->
            stringResource(R.string.status_check_newer, dateTime(check.atMillis), check.version.orEmpty())
        CheckOutcome.NO_NEWER -> stringResource(R.string.status_check_none, dateTime(check.atMillis))
        CheckOutcome.FAILED -> stringResource(R.string.status_check_failed, dateTime(check.atMillis))
    }
    Entry(stringResource(R.string.status_check), text)
}

@Composable
internal fun rememberVersion(activity: ComponentActivity): String = androidx.compose.runtime.remember(activity) {
    activity.packageManager.getPackageInfo(activity.packageName, 0).let { "${it.versionName} (${it.longVersionCode})" }
}

private fun openConnectivity(activity: ComponentActivity) {
    try {
        activity.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        activity.startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}
