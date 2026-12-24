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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import me.ditom.downwind.EngineViewModel
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.R
import me.ditom.downwind.presentation.CheckOutcome
import me.ditom.downwind.presentation.IssueKind
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.ReleaseVersion
import me.ditom.downwind.presentation.NetworkKind
import me.ditom.downwind.presentation.StatusComponent
import me.ditom.downwind.presentation.StatusDestination
import me.ditom.downwind.presentation.StatusDetail
import me.ditom.downwind.presentation.StatusIssue
import me.ditom.downwind.presentation.StatusLevel
import me.ditom.downwind.presentation.StatusReport
import me.ditom.downwind.presentation.StatusRow
import me.ditom.downwind.presentation.destination
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.presentation.showsStatusWord
import me.ditom.downwind.presentation.travels
import me.ditom.downwind.ui.components.frosted
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.theme.Radii
import me.ditom.downwind.ui.components.ControlShapes
import me.ditom.downwind.ui.components.shapedClickable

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
internal fun StatusButton(level: StatusLevel, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val description = stringResource(R.string.status_icon, stringResource(level.label))
    IconButton(onClick = onClick, modifier = modifier) { StatusGlyph(level, description) }
}

/**
 * What is currently known, in a small translucent popup that opens from the status glyph: one tappable row per
 * component, each leading to where it can be looked at. It starts nothing and makes no request. Simple shows names
 * and icons; Advanced and Full add a short word for each state.
 */
@Composable
internal fun StatusDialog(
    report: StatusReport, profile: ExperienceProfile,
    onOpen: (StatusDestination) -> Unit, onReview: () -> Unit, onRefresh: () -> Unit, onDismiss: () -> Unit,
) {
    LaunchedEffect(Unit) { onRefresh() }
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
                verticalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                Text(
                    stringResource(R.string.status_title),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().semantics { heading() },
                )
                // Rows change by themselves when the network does; a screen reader is told.
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    report.rows.forEach { row ->
                        StatusRowItem(row, showsStatusWord(profile, row)) { onOpen(row.component.destination) }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = if (report.issues.isEmpty()) Arrangement.Center else Arrangement.SpaceEvenly,
                ) {
                    TextButton(onClick = onRefresh) { Text(stringResource(R.string.status_refresh)) }
                    if (report.issues.isNotEmpty()) {
                        TextButton(onClick = onReview) { Text(stringResource(R.string.status_review)) }
                    }
                }
            }
        }
    }
}

/**
 * A whole row opens its destination, with a ripple as the only sign. The status icon is at the right edge; its
 * description is the state in words, so a screen reader hears it whichever profile is on.
 */
@Composable
private fun StatusRowItem(row: StatusRow, detailed: Boolean, onClick: () -> Unit) {
    val spacing = Downwind.spacing
    val detail = stringResource(row.detail.label)
    val action = stringResource(row.component.destination.action)
    Row(
        Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).clip(RoundedCornerShape(Radii.medium))
            .shapedClickable(ControlShapes.medium, onClickLabel = action, role = Role.Button, onClick = onClick)
            .padding(horizontal = spacing.m, vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Icon(
            painterResource(row.icon), contentDescription = null, modifier = Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(stringResource(row.name), style = MaterialTheme.typography.bodyLarge)
            if (detailed) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        StatusGlyph(row.level, detail)
    }
}

/**
 * The actual issues, each with a short explanation and a way to deal with it. It closes by itself when none is left,
 * for example when the connection comes back while it is open.
 */
@Composable
internal fun IssuesDialog(issues: List<StatusIssue>, onOpen: (StatusDestination) -> Unit, onDismiss: () -> Unit) {
    LaunchedEffect(issues.isEmpty()) { if (issues.isEmpty()) onDismiss() }
    val spacing = Downwind.spacing
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.widthIn(max = 360.dp)
                .frosted(RoundedCornerShape(Radii.large), opacity = 0.97f)
                .verticalScroll(rememberScrollState())
                .padding(spacing.l),
            verticalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            Text(
                stringResource(R.string.status_review_title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().semantics { heading() },
            )
            issues.forEachIndexed { index, issue ->
                if (index > 0) HorizontalDivider(color = Downwind.colors.hairline)
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Text(stringResource(issue.kind.title), style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (issue.kind == IssueKind.ENGINE_UPDATE) profileText(
                            R.string.issue_engine_update_text_simple, issue.kind.text, args = arrayOf(issue.version.orEmpty()),
                        )
                        else stringResource(issue.kind.text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { onOpen(issue.destination) }) { Text(stringResource(issue.destination.action)) }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.status_done))
            }
        }
    }
}

private val StatusDestination.action
    get() = when (this) {
        StatusDestination.CONNECTIVITY -> R.string.status_open_connectivity
        StatusDestination.ENGINE_SETTINGS -> R.string.status_open_engine
        StatusDestination.ABOUT -> R.string.status_open_about
    }

private val IssueKind.title
    get() = when (this) {
        IssueKind.NO_CONNECTION -> R.string.issue_no_connection
        IssueKind.LIMITED_INTERNET -> R.string.issue_limited
        IssueKind.ENGINE_UPDATE -> R.string.issue_engine_update
        IssueKind.ENGINE_CHANGING -> R.string.issue_engine_changing
        IssueKind.ENGINE_CHECK_FAILED -> R.string.issue_engine_check_failed
        IssueKind.APP_UPDATE -> R.string.issue_app_update
    }

private val IssueKind.text
    get() = when (this) {
        IssueKind.NO_CONNECTION -> R.string.issue_no_connection_text
        IssueKind.LIMITED_INTERNET -> R.string.issue_limited_text
        IssueKind.ENGINE_UPDATE -> R.string.issue_engine_update_text
        IssueKind.ENGINE_CHANGING -> R.string.issue_engine_changing_text
        IssueKind.ENGINE_CHECK_FAILED -> R.string.issue_engine_check_failed_text
        IssueKind.APP_UPDATE -> R.string.issue_app_update_text
    }

private val StatusDetail.label
    get() = when (this) {
        StatusDetail.WORKING -> R.string.status_detail_working
        StatusDetail.LIMITED_INTERNET -> R.string.status_detail_limited
        StatusDetail.NO_CONNECTION -> R.string.status_detail_no_connection
        StatusDetail.NOT_KNOWN -> R.string.status_detail_not_known
        StatusDetail.CHECKING -> R.string.status_checking
        StatusDetail.UPDATE_AVAILABLE -> R.string.status_detail_update
        StatusDetail.UPDATE_CHECK_FAILED -> R.string.status_detail_check_failed
        StatusDetail.ENGINE_CHANGING -> R.string.status_detail_changing
        StatusDetail.NOT_CHECKED -> R.string.status_detail_not_checked
        StatusDetail.NO_NEWER_APP -> R.string.status_detail_no_newer
    }

/** The network row is named for what the connection is; Android can also report none or an unknown kind. */
private val StatusRow.name
    get() = when (component) {
        StatusComponent.NETWORK -> when (kind) {
            NetworkKind.WIFI -> R.string.status_net_wifi
            NetworkKind.MOBILE -> R.string.status_net_mobile
            NetworkKind.ETHERNET -> R.string.status_net_ethernet
            NetworkKind.VPN -> R.string.status_net_vpn
            else -> R.string.status_network
        }
        StatusComponent.ENGINE -> R.string.status_engine
        StatusComponent.APP -> R.string.status_app
    }

private val StatusRow.icon
    get() = when (component) {
        StatusComponent.NETWORK -> when (kind) {
            NetworkKind.WIFI -> R.drawable.ic_net_wifi
            NetworkKind.MOBILE -> R.drawable.ic_net_mobile
            NetworkKind.ETHERNET -> R.drawable.ic_net_ethernet
            NetworkKind.VPN -> R.drawable.ic_net_vpn
            NetworkKind.NONE -> R.drawable.ic_net_offline
            else -> R.drawable.ic_net_other
        }
        StatusComponent.ENGINE -> R.drawable.ic_status_engine
        // A small monochrome mark. The pictorial logo is shown only in Extras.
        StatusComponent.APP -> R.drawable.ic_status_app
    }

@Composable
internal fun rememberVersion(activity: ComponentActivity): String = androidx.compose.runtime.remember(activity) {
    activity.packageManager.getPackageInfo(activity.packageName, 0).let { "${it.versionName} (${it.longVersionCode})" }
}

/** The release date written in the version name, in the person's own date format; null when the name has none. */
@Composable
internal fun rememberReleaseDate(activity: ComponentActivity): String? = androidx.compose.runtime.remember(activity) {
    ReleaseVersion.parse(activity.packageManager.getPackageInfo(activity.packageName, 0).versionName)
        ?.date?.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG))
}

internal fun openConnectivity(activity: ComponentActivity) {
    try {
        activity.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        activity.startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}
