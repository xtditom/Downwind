package me.ditom.downwind.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import me.ditom.downwind.R
import me.ditom.downwind.engine.InstalledEngine
import me.ditom.downwind.presentation.AgeBand
import me.ditom.downwind.presentation.Answer
import me.ditom.downwind.presentation.Check
import me.ditom.downwind.presentation.CheckState
import me.ditom.downwind.presentation.Finding
import me.ditom.downwind.presentation.NetworkKind
import me.ditom.downwind.presentation.ProblemCause
import me.ditom.downwind.presentation.ReadinessItem
import me.ditom.downwind.presentation.StandbyBucket
import me.ditom.downwind.presentation.StatusLevel
import me.ditom.downwind.presentation.SupportAction
import me.ditom.downwind.presentation.SupportDepth
import me.ditom.downwind.presentation.SystemFacts
import me.ditom.downwind.presentation.Topic
import me.ditom.downwind.ui.components.ControlShapes
import me.ditom.downwind.ui.components.RowAction
import me.ditom.downwind.ui.components.shapedToggleable
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget

/*
 * The parts of Settings > Support & Diagnostics: one readiness row, one problem row and one troubleshooting entry, plus the
 * words for the states the rules in presentation/SupportRules.kt produce. Which of them show, and how many, is decided by
 * those rules; nothing here asks which profile is active except to choose between the wordings of one statement.
 */

private val CheckState.level
    get() = when (this) {
        CheckState.VERIFIED -> StatusLevel.READY
        CheckState.ATTENTION -> StatusLevel.ATTENTION
        CheckState.PROBLEM -> StatusLevel.PROBLEM
        CheckState.UNKNOWN, CheckState.UNAVAILABLE, CheckState.UNCHECKED -> StatusLevel.UNKNOWN
    }

private val CheckState.label
    get() = when (this) {
        CheckState.VERIFIED -> R.string.support_state_verified
        CheckState.ATTENTION -> R.string.support_state_attention
        CheckState.PROBLEM -> R.string.support_state_problem
        CheckState.UNKNOWN -> R.string.support_state_unknown
        CheckState.UNAVAILABLE -> R.string.support_state_unavailable
        CheckState.UNCHECKED -> R.string.support_state_unchecked
    }

private val ReadinessItem.title
    get() = when (this) {
        ReadinessItem.NETWORK -> R.string.status_network
        ReadinessItem.ENGINE -> R.string.status_engine
        ReadinessItem.NOTIFICATIONS -> R.string.support_item_notifications
        ReadinessItem.STORAGE -> R.string.support_item_storage
        ReadinessItem.BACKGROUND -> R.string.support_item_background
        ReadinessItem.YOUTUBE -> R.string.support_item_youtube
        ReadinessItem.APP -> R.string.support_item_app
    }

private val SupportAction.label
    get() = when (this) {
        SupportAction.CONNECTIVITY -> R.string.support_action_connection
        SupportAction.ENGINE_PAGE -> R.string.support_action_engine
        SupportAction.APP_NOTIFICATIONS -> R.string.support_action_notifications
        SupportAction.FILES_PAGE -> R.string.support_action_files
        SupportAction.APP_INFO -> R.string.support_action_app
        SupportAction.UPDATE_PAGE -> R.string.support_action_update
        SupportAction.NONE -> R.string.support_unknown
    }

private val NetworkKind.nameRes
    get() = when (this) {
        NetworkKind.WIFI -> R.string.status_net_wifi
        NetworkKind.MOBILE -> R.string.status_net_mobile
        NetworkKind.ETHERNET -> R.string.status_net_ethernet
        NetworkKind.VPN -> R.string.status_net_vpn
        else -> R.string.support_net_other
    }

/** The one line a check says about itself, in the wording of the profile. */
@Composable
private fun Check.text(engine: InstalledEngine?): String = when (finding) {
    Finding.NETWORK_OK -> profileText(
        R.string.support_net_ok, R.string.support_net_ok_advanced, R.string.support_net_ok_full,
        stringResource(network.nameRes),
    )
    Finding.NETWORK_LIMITED -> profileText(R.string.support_net_limited_simple, R.string.support_net_limited)
    Finding.NETWORK_NONE -> stringResource(R.string.support_net_none)
    Finding.NETWORK_UNKNOWN -> stringResource(R.string.support_net_unknown)
    Finding.ENGINE_OK -> profileText(
        R.string.support_engine_ok, R.string.support_engine_ok_advanced, R.string.support_engine_ok_full,
        engine?.version.orEmpty(),
        stringResource(if (engine?.bundled == false) R.string.engine_kind_updated else R.string.engine_kind_bundled),
    )
    Finding.ENGINE_UPDATE -> stringResource(R.string.support_engine_update)
    Finding.ENGINE_CHANGING -> stringResource(R.string.support_engine_changing)
    Finding.ENGINE_CHECK_FAILED -> stringResource(R.string.support_engine_check_failed)
    Finding.ENGINE_UNKNOWN -> stringResource(R.string.support_engine_unknown)
    Finding.NOTIFICATIONS_ON -> stringResource(R.string.support_notif_on)
    Finding.NOTIFICATIONS_OFF -> stringResource(R.string.support_notif_off)
    Finding.NOTIFICATIONS_UNKNOWN, Finding.STORAGE_UNKNOWN, Finding.BACKGROUND_UNKNOWN ->
        stringResource(if (state == CheckState.UNAVAILABLE) R.string.support_state_unavailable else R.string.support_unknown)
    Finding.STORAGE_PLENTY -> profileText(R.string.support_space_plenty, R.string.support_space_plenty, R.string.support_space_plenty_full)
    Finding.STORAGE_LOW -> profileText(R.string.support_space_low, R.string.support_space_low, R.string.support_space_low_full)
    Finding.STORAGE_VERY_LOW ->
        profileText(R.string.support_space_very_low, R.string.support_space_very_low, R.string.support_space_very_low_full)
    Finding.BACKGROUND_NONE_FOUND -> stringResource(R.string.support_bg_none)
    Finding.BACKGROUND_RESTRICTED -> stringResource(R.string.support_bg_restricted)
    Finding.BACKGROUND_LIMITED -> stringResource(R.string.support_bg_limited)
    Finding.YOUTUBE_NOT_TESTED -> stringResource(R.string.support_youtube_note)
    Finding.APP_NOT_CHECKED -> stringResource(R.string.support_app_note)
    Finding.APP_CHECKING -> stringResource(R.string.update_checking)
    Finding.APP_NO_NEWER -> stringResource(R.string.update_no_newer)
    Finding.APP_UPDATE -> stringResource(R.string.issue_app_update_text)
    Finding.APP_CHECK_INCOMPLETE -> stringResource(R.string.update_incomplete)
}

/** The supporting fact for Advanced and Full: only where Android gave a real answer behind the line. */
@Composable
private fun Check.facts(system: SystemFacts, depth: SupportDepth): List<String> {
    if (!depth.facts || item != ReadinessItem.BACKGROUND) return emptyList()
    val on = stringResource(R.string.support_on)
    val off = stringResource(R.string.support_off)
    return buildList {
        when (system.batteryOptimised) {
            Answer.YES -> add(stringResource(R.string.support_fact_battery, on))
            Answer.NO -> add(stringResource(R.string.support_fact_battery, off))
            else -> Unit
        }
        if (depth.technical && system.standby != StandbyBucket.UNKNOWN &&
            system.standby != StandbyBucket.UNAVAILABLE
        ) add(stringResource(R.string.support_fact_standby, system.standby.name.lowercase().replace('_', ' ')))
    }
}

/**
 * One readiness row: the status glyph, what is checked, what was found and, where Android's own screen can change it,
 * one action. While [loading] the Android answers are still being read. TalkBack reads the row as one sentence.
 */
@Composable
internal fun ReadinessRow(
    check: Check, system: SystemFacts, depth: SupportDepth, engine: InstalledEngine?, loading: Boolean,
    onAction: (SupportAction) -> Unit,
) {
    val spacing = Downwind.spacing
    val reading = loading && check.item in ANDROID_ITEMS
    val title = stringResource(check.item.title)
    val state = stringResource(if (reading) R.string.support_checking else check.state.label)
    val text = if (reading) state else check.text(engine)
    val facts = if (reading) emptyList() else check.facts(system, depth)
    Column(
        Modifier.fillMaxWidth().padding(spacing.m),
        verticalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                contentDescription = (listOf(title, state, text) + facts).distinct().joinToString(". ")
            },
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
            verticalAlignment = Alignment.Top,
        ) {
            StatusGlyph(if (reading) StatusLevel.CHECKING else check.state.level, null)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(text, style = MaterialTheme.typography.bodyMedium)
                facts.forEach { Hint(it) }
            }
        }
        if (!reading && check.action != SupportAction.NONE) {
            val label = stringResource(check.action.label)
            RowAction(
                text = label, description = stringResource(R.string.support_action_description, title, label),
                onClick = { onAction(check.action) },
            )
        }
    }
}

private val ANDROID_ITEMS = setOf(ReadinessItem.NOTIFICATIONS, ReadinessItem.STORAGE, ReadinessItem.BACKGROUND)

private val ProblemCause.text
    get() = when (this) {
        ProblemCause.STORAGE -> R.string.support_cause_storage
        ProblemCause.CONNECTION -> R.string.support_cause_connection
        ProblemCause.SECURE_CONNECTION -> R.string.support_cause_secure_connection
        ProblemCause.SERVER_REPLY -> R.string.support_cause_server_reply
        ProblemCause.TOO_LARGE -> R.string.support_cause_too_large
        ProblemCause.FORMAT_UNAVAILABLE -> R.string.support_cause_format_unavailable
        ProblemCause.BAD_MEDIA -> R.string.support_cause_bad_media
        ProblemCause.PROCESSING -> R.string.support_cause_processing
        ProblemCause.SAVING -> R.string.support_cause_saving
        ProblemCause.ENGINE -> R.string.support_cause_engine
        ProblemCause.YOUTUBE_CHANGED -> R.string.support_cause_youtube_changed
        ProblemCause.REFUSED -> R.string.support_cause_refused
        ProblemCause.VIDEO_ACCESS -> R.string.support_cause_video_access
        ProblemCause.LINK -> R.string.support_cause_link
        ProblemCause.WEBVIEW -> R.string.support_cause_webview
        ProblemCause.STOPPED -> R.string.support_cause_stopped
        ProblemCause.APP_STOPPED -> R.string.support_cause_app_stopped
        ProblemCause.EXPIRED -> R.string.support_cause_expired
        ProblemCause.OTHER -> R.string.support_cause_other
    }

private val AgeBand.text
    get() = when (this) {
        AgeBand.HOUR -> R.string.support_age_hour
        AgeBand.DAY -> R.string.support_age_day
        AgeBand.WEEK -> R.string.support_age_week
        AgeBand.OLDER -> R.string.support_age_older
    }

/**
 * One stopped download, or the last failed link check: what went wrong in plain words, the next step the Queue already
 * offers and, by profile, when it happened and the exact code. It never shows a title, link or file name.
 */
@Composable
internal fun ProblemRow(
    level: StatusLevel, heading: String, cause: ProblemCause, age: AgeBand, next: String?, code: String?, depth: SupportDepth,
) {
    val spacing = Downwind.spacing
    val when_ = stringResource(age.text)
    val cause = stringResource(cause.text)
    Row(
        Modifier.fillMaxWidth().padding(spacing.m).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
        verticalAlignment = Alignment.Top,
    ) {
        StatusGlyph(level, null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(
                if (depth.facts) stringResource(R.string.support_problem_when, heading, when_) else heading,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(cause, style = MaterialTheme.typography.bodyMedium)
            next?.let { Hint(it) }
            if (depth.technical && code != null) Hint(code)
        }
    }
}

private val Topic.title
    get() = when (this) {
        Topic.CHECK_FAILS -> R.string.support_topic_check_title
        Topic.BACKGROUND -> R.string.support_topic_background_title
        Topic.SLOW -> R.string.support_topic_slow_title
        Topic.SPACE -> R.string.support_topic_space_title
        Topic.FILE -> R.string.support_topic_file_title
        Topic.ENGINE -> R.string.support_topic_engine_title
        Topic.NOTIFICATIONS -> R.string.support_topic_notifications_title
    }

private val Topic.steps
    get() = when (this) {
        Topic.CHECK_FAILS -> R.string.support_topic_check_do
        Topic.BACKGROUND -> R.string.support_topic_background_do
        Topic.SLOW -> R.string.support_topic_slow_do
        Topic.SPACE -> R.string.support_topic_space_do
        Topic.FILE -> R.string.support_topic_file_do
        Topic.ENGINE -> R.string.support_topic_engine_do
        Topic.NOTIFICATIONS -> R.string.support_topic_notifications_do
    }

private val Topic.cause
    get() = when (this) {
        Topic.CHECK_FAILS -> R.string.support_topic_check_cause
        Topic.BACKGROUND -> R.string.support_topic_background_cause
        Topic.SLOW -> R.string.support_topic_slow_cause
        Topic.SPACE -> R.string.support_topic_space_cause
        Topic.FILE -> R.string.support_topic_file_cause
        Topic.ENGINE -> R.string.support_topic_engine_cause
        Topic.NOTIFICATIONS -> R.string.support_topic_notifications_cause
    }

private val Topic.technical
    get() = when (this) {
        Topic.CHECK_FAILS -> R.string.support_topic_check_tech
        Topic.BACKGROUND -> R.string.support_topic_background_tech
        Topic.SLOW -> R.string.support_topic_slow_tech
        Topic.SPACE -> R.string.support_topic_space_tech
        Topic.FILE -> R.string.support_topic_file_tech
        Topic.ENGINE -> R.string.support_topic_engine_tech
        Topic.NOTIFICATIONS -> R.string.support_topic_notifications_tech
    }

/** One troubleshooting entry: its heading toggles the steps, then the cause and the technical note as the profile allows. */
@Composable
internal fun TopicRow(
    topic: Topic, appliesNow: Boolean, expanded: Boolean, onToggle: () -> Unit, depth: SupportDepth,
) {
    val spacing = Downwind.spacing
    val state = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
                .shapedToggleable(expanded, ControlShapes.small, role = Role.Button, onValueChange = { onToggle() })
                .semantics { stateDescription = state }
                .padding(horizontal = spacing.m, vertical = spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(stringResource(topic.title), style = MaterialTheme.typography.titleSmall)
                if (appliesNow) TextPill(stringResource(R.string.support_applies_now))
            }
            Icon(
                painterResource(R.drawable.ic_expand), null,
                Modifier.size(24.dp).rotate(if (expanded) 180f else 0f),
            )
        }
        if (expanded) Column(
            Modifier.padding(start = spacing.m, end = spacing.m, bottom = spacing.m),
            verticalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            Text(stringResource(topic.steps), style = MaterialTheme.typography.bodyMedium)
            if (depth.cause) Hint(stringResource(topic.cause))
            if (depth.technical) Hint(stringResource(topic.technical))
        }
    }
}
