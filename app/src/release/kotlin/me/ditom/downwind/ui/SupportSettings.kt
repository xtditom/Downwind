package me.ditom.downwind.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.EngineViewModel
import me.ditom.downwind.R
import me.ditom.downwind.ReportSource
import me.ditom.downwind.diagnosticFacts
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.engine.LastFailureStore
import me.ditom.downwind.journalFacts
import me.ditom.downwind.problem
import me.ditom.downwind.presentation.NetworkSnapshot
import me.ditom.downwind.presentation.SettingsCategory
import me.ditom.downwind.presentation.StatusLevel
import me.ditom.downwind.presentation.StatusReport
import me.ditom.downwind.presentation.SupportAction
import me.ditom.downwind.presentation.SystemFacts
import me.ditom.downwind.presentation.ageBand
import me.ditom.downwind.presentation.cause
import me.ditom.downwind.presentation.readiness
import me.ditom.downwind.presentation.recentProblems
import me.ditom.downwind.presentation.renderReport
import me.ditom.downwind.presentation.supportDepth
import me.ditom.downwind.presentation.topics
import me.ditom.downwind.presentation.Limitation
import me.ditom.downwind.readSystemFacts
import me.ditom.downwind.ui.components.RowAction
import me.ditom.downwind.ui.theme.Downwind

/**
 * Settings > Support & Diagnostics. What is read here is local and read on request: Android's answers about this app when
 * the page opens, comes forward again or "Check again" is tapped, and the queue as it already is in memory. Nothing is
 * sent, written or changed, and no setting of Android is touched: the actions only open Android's own screens.
 * The depth of each part comes from [supportDepth]; the screen does not branch on the profile.
 */
@Composable
internal fun SupportSettings(
    activity: ComponentActivity,
    model: EngineViewModel,
    preferences: AppPreferences,
    status: StatusReport,
    network: NetworkSnapshot,
    onOpenPage: (SettingsCategory) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenUpdates: () -> Unit,
) {
    val experience = LocalExperience.current
    val depth = supportDepth(experience.profile)
    val spacing = Downwind.spacing

    // Android's answers are read off the main thread, when the page is shown, comes forward again or is asked to check.
    var system by remember { mutableStateOf<SystemFacts?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(refresh) { system = withContext(Dispatchers.IO) { readSystemFacts(activity) } }

    val queue = model.queue
    val now = remember(queue, refresh) { System.currentTimeMillis() }
    val facts = remember(queue) { journalFacts(queue) }
    val allProblems = remember(facts, now) { recentProblems(facts, now, MOST_PROBLEMS) }
    val lastFailure = remember { LastFailureStore(activity) }
    val lookup = remember(refresh, now) { lastFailure.read()?.problem(now) }
    val checks = readiness(status, system ?: SystemFacts.UNREAD)

    val act: (SupportAction) -> Unit = { action ->
        when (action) {
            SupportAction.CONNECTIVITY -> openConnectivity(activity)
            SupportAction.ENGINE_PAGE -> onOpenPage(SettingsCategory.ENGINE)
            SupportAction.FILES_PAGE -> onOpenPage(SettingsCategory.FILES)
            SupportAction.APP_NOTIFICATIONS -> openAndroid(activity, Settings.ACTION_APP_NOTIFICATION_SETTINGS) {
                putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
            }
            SupportAction.APP_INFO -> openAndroid(activity, Settings.ACTION_APPLICATION_DETAILS_SETTINGS) {
                data = "package:${activity.packageName}".toUri()
            }
            SupportAction.UPDATE_PAGE -> onOpenUpdates()
            SupportAction.NONE -> Unit
        }
    }

    SettingsPage(stringResource(R.string.settings_support)) {
        SettingsGroup(stringResource(R.string.support_readiness)) {
            Hint(stringResource(R.string.support_readiness_note))
            RowGroup {
                checks.forEachIndexed { index, check ->
                    if (index > 0) RowDivider()
                    ReadinessRow(check, system ?: SystemFacts.UNREAD, depth, model.installedEngine, system == null, act)
                }
            }
            Hint(stringResource(R.string.support_readiness_limits))
            RowAction(
                text = stringResource(R.string.support_check_again),
                description = stringResource(R.string.support_check_again),
                onClick = {
                    model.refresh()
                    refresh++
                },
            )
        }

        SettingsGroup(stringResource(R.string.support_problems)) {
            val shown = allProblems.take(depth.problems)
            if (shown.isEmpty() && lookup == null) Hint(stringResource(R.string.support_problems_none))
            else RowGroup {
                lookup?.let {
                    ProblemRow(
                        StatusLevel.ATTENTION, stringResource(R.string.support_lookup), it.failure.cause(), it.age,
                        next = stringResource(
                            if (it.laterSuccess) R.string.support_lookup_note_worked else R.string.support_lookup_note,
                        ),
                        code = listOfNotNull("LISTING_${it.failure.name}", it.code).joinToString(" "), depth = depth,
                    )
                }
                shown.forEachIndexed { index, problem ->
                    if (index > 0 || lookup != null) RowDivider()
                    ProblemRow(
                        if (problem.phase == JobPhase.FAILED) StatusLevel.PROBLEM else StatusLevel.ATTENTION,
                        stringResource(
                            if (problem.phase == JobPhase.FAILED) R.string.support_phase_failed
                            else R.string.support_phase_interrupted,
                        ),
                        problem.cause, problem.age, problem.next?.let { stringResource(it.text) }, problem.code, depth,
                    )
                }
            }
            if (shown.isNotEmpty()) RowAction(
                text = stringResource(R.string.support_problems_queue),
                description = stringResource(R.string.support_problems_queue), onClick = onOpenQueue,
            )
        }

        SettingsGroup(stringResource(R.string.support_trouble)) {
            RowGroup {
                topics(checks, allProblems, lookup).forEachIndexed { index, entry ->
                    if (index > 0) RowDivider()
                    var expanded by rememberSaveable(entry.topic.name) {
                        mutableStateOf(depth.expandMatching && entry.appliesNow)
                    }
                    TopicRow(entry.topic, entry.appliesNow, expanded, { expanded = !expanded }, depth)
                }
            }
        }

        ReportGroup(activity, model, preferences, network, depth.includedOpen)

        SettingsGroup(stringResource(R.string.support_issue)) {
            var failed by remember { mutableStateOf(false) }
            Hint(stringResource(R.string.support_issue_help))
            RowGroup {
                val title = stringResource(R.string.support_issue_open)
                LinkRow(
                    icon = R.drawable.ic_about_source, title = title,
                    text = stringResource(R.string.support_issue_address),
                    description = stringResource(R.string.support_issue_description),
                    trailing = R.drawable.ic_open_external,
                    onClick = { failed = !open(activity, "${DocumentLinks.REPOSITORY}/issues") },
                )
            }
            Hint(stringResource(R.string.support_issue_public))
            if (failed) Text(stringResource(R.string.about_no_browser))
        }

        SettingsGroup(stringResource(R.string.support_limits)) {
            InfoPanel {
                Limitation.entries.forEach {
                    Text(stringResource(it.text()), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        InfoPanel {
            TextPill(stringResource(R.string.support_in_development))
            Hint(stringResource(R.string.support_in_development_text))
        }
    }
}

private const val MOST_PROBLEMS = 8

/** The limitations in this alpha, each stated once. The register in the design system lists the source of each. */
@Composable
private fun Limitation.text() = when (this) {
    Limitation.ALPHA -> R.string.support_limit_alpha
    Limitation.YOUTUBE_ONLY -> R.string.support_limit_youtube
    Limitation.ONE_AT_A_TIME -> R.string.support_limit_one
    Limitation.ENGINE_UPDATES -> R.string.support_limit_engine
    Limitation.BACKGROUND ->
        if (supportDepth(LocalExperience.current.profile).technical) R.string.support_limit_background_full
        else R.string.support_limit_background
    Limitation.PLAYBACK -> R.string.support_limit_playback
}

/**
 * The report: built only when asked, shown exactly as it will be copied or shared, and sent nowhere by the app. Copy uses
 * the clipboard and Share uses Android's share sheet, so the user chooses where it goes.
 */
@Composable
private fun ReportGroup(
    activity: ComponentActivity, model: EngineViewModel, preferences: AppPreferences, network: NetworkSnapshot,
    includedOpen: Boolean,
) {
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var included by rememberSaveable(includedOpen) { mutableStateOf(includedOpen) }
    val profile = LocalExperience.current.profile

    val create = {
        // Everything is taken from the app's state now; the reading itself runs off the main thread.
        val source = ReportSource(
            profile = profile, downloads = preferences.downloads, notifyCompleted = preferences.notifyCompleted,
            network = network, system = SystemFacts.UNREAD, queue = model.queue, installed = model.installedEngine,
            bundledEngine = model.bundledVersion, lastCheck = model.lastCheck,
            lookup = LastFailureStore(activity).read(),
            concurrentDownloads = preferences.concurrentDownloads,
        )
        scope.launch {
            try {
                report = withContext(Dispatchers.IO) {
                    renderReport(diagnosticFacts(activity, source.copy(system = readSystemFacts(activity))))
                }
                failed = false
            } catch (_: RuntimeException) {
                failed = true
            }
            copied = false
        }
        Unit
    }

    SettingsGroup(stringResource(R.string.support_report)) {
        Hint(stringResource(R.string.support_report_note))
        val text = report
        if (text == null) {
            RowAction(
                text = stringResource(R.string.support_report_create),
                description = stringResource(R.string.support_report_create), onClick = create,
            )
        } else {
            InfoPanel {
                SelectionContainer {
                    Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s)) {
                RowAction(
                    text = stringResource(if (copied) R.string.support_report_copied else R.string.support_report_copy),
                    description = stringResource(R.string.support_report_copy),
                    onClick = {
                        activity.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.support_report), text))
                        copied = true
                    },
                    emphasised = true,
                )
                RowAction(
                    text = stringResource(R.string.support_report_share),
                    description = stringResource(R.string.support_report_share),
                    onClick = { share(activity, text) },
                )
                RowAction(
                    text = stringResource(R.string.support_report_update),
                    description = stringResource(R.string.support_report_update), onClick = create,
                )
            }
        }
        if (failed) Text(stringResource(R.string.support_report_error), color = MaterialTheme.colorScheme.error)
        Disclosure(stringResource(R.string.support_report_included_title), included) { included = !included }
        if (included) {
            Hint(stringResource(R.string.support_report_included))
            Hint(stringResource(R.string.support_report_left_out))
        }
    }
}

private fun ReportSource.copy(system: SystemFacts) = ReportSource(
    profile, downloads, notifyCompleted, network, system, queue, installed, bundledEngine, lastCheck, lookup,
    concurrentDownloads,
)

/** Android's share sheet with the text only: no file, no permission, and the user picks where it goes. */
private fun share(activity: ComponentActivity, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    try {
        activity.startActivity(Intent.createChooser(send, activity.getString(R.string.support_report_share_title)))
    } catch (_: ActivityNotFoundException) {
        // No app can take text: the report stays on screen to copy.
    }
}

/** Opens one of Android's own settings screens for this app. It changes nothing itself; a missing screen is ignored. */
private fun openAndroid(activity: ComponentActivity, action: String, configure: Intent.() -> Unit) {
    try {
        activity.startActivity(Intent(action).apply(configure))
    } catch (_: ActivityNotFoundException) {
        try {
            activity.startActivity(Intent(Settings.ACTION_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            // Nothing to open on this phone.
        }
    }
}
