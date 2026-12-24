package me.ditom.downwind.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import java.text.DateFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.R
import me.ditom.downwind.appupdate.ApkProblem
import me.ditom.downwind.appupdate.AppRelease
import me.ditom.downwind.appupdate.AppUpdates
import me.ditom.downwind.appupdate.CheckResult
import me.ditom.downwind.appupdate.PageReason
import me.ditom.downwind.appupdate.UpdateProblem
import me.ditom.downwind.appupdate.UpdateStep
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.presentation.NetworkSnapshot
import me.ditom.downwind.presentation.showsReleaseBuild
import me.ditom.downwind.presentation.showsReleaseDigests
import me.ditom.downwind.ui.components.PrimaryButton

/**
 * Downwind's own updates: what the last check found, then the two approvals, to download and to install. Every
 * profile has every action, warning and error; Advanced and Full add detail about the release.
 */
@Composable
internal fun AppUpdateScreen(
    activity: ComponentActivity,
    updates: AppUpdates,
    preferences: AppPreferences,
    network: NetworkSnapshot,
    queue: QueueState,
    onOpenQueue: () -> Unit,
) {
    var failed by rememberSaveable { mutableStateOf(false) }
    val profile = LocalExperience.current.profile
    val releasesPage = { failed = !open(activity, DocumentLinks.RELEASES) }
    DocumentPage(stringResource(R.string.update_title)) {
        InfoPanel {
            Text(stringResource(R.string.update_installed, rememberVersion(activity)))
            Status(updates)
            val step = updates.step
            if (step == UpdateStep.IDLE || step == UpdateStep.READY) {
                PrimaryButton(
                    stringResource(R.string.update_check_button), { updates.check(network) },
                    busy = updates.checking, busyText = stringResource(R.string.update_checking),
                    quiet = updates.knowledge.release != null,
                )
            }
        }

        updates.problem?.let { problem ->
            InfoPanel(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(stringResource(problem.text()))
                updates.rejection?.takeIf { problem == UpdateProblem.REJECTED && showsReleaseBuild(profile) }?.let {
                    Hint(stringResource(R.string.update_problem_code, it.name))
                }
                if (problem !in listOf(UpdateProblem.OFFLINE, UpdateProblem.BUSY, UpdateProblem.NOT_ENDED)) {
                    OutlinedButton(onClick = releasesPage) { Text(stringResource(R.string.update_releases_page)) }
                }
            }
        }

        if (updates.knowledge.result == CheckResult.RELEASES_PAGE && updates.knowledge.release == null) {
            InfoPanel {
                Text(stringResource(updates.knowledge.page.text()))
                if (!updates.knowledge.complete) Hint(stringResource(R.string.update_also_incomplete))
                OutlinedButton(onClick = releasesPage) { Text(stringResource(R.string.update_releases_page)) }
            }
        }

        updates.knowledge.release?.let { release ->
            SettingsGroup(stringResource(R.string.update_available, release.versionName)) {
                InfoPanel {
                    Release(release, showsReleaseBuild(profile), showsReleaseDigests(profile))
                    Action(activity, updates, release, queue, onOpenQueue) { failed = true }
                }
            }
            if (release.notes.isNotEmpty()) {
                SettingsGroup(stringResource(R.string.update_whats_new)) {
                    InfoPanel { release.notes.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) } }
                }
            }
        }

        InfoPanel {
            FlowSwitchRow(
                stringResource(R.string.update_switch), preferences.appUpdateCheck, { preferences.appUpdateCheck = it },
                summary = stringResource(R.string.update_switch_hint),
            )
        }
        if (failed) Text(stringResource(R.string.about_no_browser))
    }
}

/** How the last check ended, in one heading and at most one sentence, and when it was. */
@Composable
private fun Status(updates: AppUpdates) {
    val known = updates.knowledge
    val (title, detail) = when {
        updates.checking -> R.string.update_checking to null
        known.result == null -> R.string.update_not_checked to null
        known.result == CheckResult.NO_NEWER -> R.string.update_no_newer to null
        known.result == CheckResult.INCOMPLETE -> R.string.update_incomplete to R.string.update_incomplete_text
        known.result == CheckResult.FAILED -> R.string.update_failed to R.string.update_failed_text
        else -> R.string.update_newer to if (known.complete) null else R.string.update_also_incomplete
    }
    Text(
        stringResource(title), style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
    )
    detail?.let { Hint(stringResource(it)) }
    if (known.result != null && !updates.checking) {
        val at = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(known.atMillis))
        Hint(stringResource(R.string.update_checked_at, at))
    }
}

@Composable
private fun Release(release: AppRelease, build: Boolean, digests: Boolean) {
    val date = release.releasedAt.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
    Text(stringResource(R.string.update_released_size, date, sizeOf(release.apkBytes)))
    if (build) Hint(stringResource(R.string.update_build, release.stage.label, release.versionCode))
    if (digests) {
        DetailRow(stringResource(R.string.update_file_digest), release.apkSha256)
        DetailRow(stringResource(R.string.update_signer_digest), release.signerSha256)
    }
}

/** The one thing that can be done with the found release right now. */
@Composable
private fun Action(
    activity: ComponentActivity,
    updates: AppUpdates,
    release: AppRelease,
    queue: QueueState,
    onOpenQueue: () -> Unit,
    onNoSettings: () -> Unit,
) {
    when (updates.step) {
        UpdateStep.IDLE -> PrimaryButton(stringResource(R.string.update_download), updates::download)
        UpdateStep.DOWNLOADING -> {
            val progress = stringResource(
                R.string.update_downloading, sizeOf(updates.downloadedBytes), sizeOf(release.apkBytes),
            )
            Text(progress)
            LinearProgressIndicator(
                progress = { updates.downloadedBytes.toFloat() / release.apkBytes },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = progress },
            )
            OutlinedButton(onClick = updates::discardDownload) { Text(stringResource(R.string.update_cancel)) }
        }
        UpdateStep.VERIFYING -> {
            Text(stringResource(R.string.update_verifying))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        UpdateStep.READY -> {
            Text(stringResource(R.string.update_ready), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.update_ready_text), style = MaterialTheme.typography.bodyMedium)
            val busy = queue.activeJobs.isNotEmpty() || queue.changingEngine
            if (updates.permissionNeeded) {
                Text(stringResource(R.string.update_permission_text))
                OutlinedButton(onClick = { if (!updates.openPermissionSettings(activity)) onNoSettings() }) {
                    Text(stringResource(R.string.update_permission_button))
                }
            }
            if (busy) {
                Text(stringResource(R.string.update_wait_downloads))
                OutlinedButton(onClick = onOpenQueue) { Text(stringResource(R.string.strip_open)) }
            }
            PrimaryButton(stringResource(R.string.update_install), updates::install, enabled = !busy)
            OutlinedButton(onClick = updates::discardDownload) { Text(stringResource(R.string.update_delete)) }
        }
        UpdateStep.INSTALLING -> {
            Text(stringResource(R.string.update_installing))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        UpdateStep.CONFIRMING -> {
            Text(stringResource(R.string.update_confirming), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.update_confirming_text), style = MaterialTheme.typography.bodyMedium)
            if (updates.canShowQuestion) {
                PrimaryButton(stringResource(R.string.update_show_question), updates::showQuestion)
            }
            OutlinedButton(onClick = updates::cancelInstall) { Text(stringResource(R.string.update_cancel_install)) }
            Hint(stringResource(R.string.update_confirming_stuck))
        }
    }
}

/** A size in megabytes to one decimal; release files are tens of megabytes. */
private fun sizeOf(bytes: Long) = "%.1f MB".format(bytes / 1_000_000.0)

private fun UpdateProblem.text() = when (this) {
    UpdateProblem.OFFLINE -> R.string.update_offline
    UpdateProblem.DOWNLOAD -> R.string.update_problem_download
    UpdateProblem.STORAGE -> R.string.update_problem_storage
    UpdateProblem.REJECTED -> R.string.update_problem_rejected
    UpdateProblem.BUSY -> R.string.update_wait_downloads
    UpdateProblem.DECLINED -> R.string.update_problem_declined
    UpdateProblem.BLOCKED -> R.string.update_problem_blocked
    UpdateProblem.CONFLICT -> R.string.update_problem_conflict
    UpdateProblem.INCOMPATIBLE -> R.string.update_problem_incompatible
    UpdateProblem.INSTALL -> R.string.update_problem_install
    UpdateProblem.NOT_ENDED -> R.string.update_problem_not_ended
}

private fun PageReason?.text() = when (this) {
    PageReason.NOT_FOR_DEVICE -> R.string.update_page_device
    PageReason.OTHER_SIGNER -> R.string.update_page_signer
    PageReason.NEWER_FORMAT, null -> R.string.update_page_format
}
