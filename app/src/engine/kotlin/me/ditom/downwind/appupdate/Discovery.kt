package me.ditom.downwind.appupdate

import me.ditom.downwind.presentation.ReleaseVersion

/*
 * Finding a newer release, and what the app may then say. A check that could not read everything it had to is never
 * reported as "no newer version".
 */

/** What one check found. */
internal sealed interface Discovery {
    /** [complete] is false when another release could not be read, so an even newer one may exist. */
    data class Found(val release: AppRelease, val complete: Boolean) : Discovery
    data class ReleasesPage(val reason: PageReason, val complete: Boolean) : Discovery

    /** Every release that could be newer was read, and none is. */
    data object NoNewer : Discovery
    data object Incomplete : Discovery
    data object Failed : Discovery
}

/**
 * Reads the feed, then the manifest of every release it lists that this installation could accept: the same stage or
 * a more mature one, and not the installed release itself. [feed] and [manifest] answer null when they could not read.
 * Once [expired] nothing more is read.
 */
internal fun discover(
    installed: InstalledApp,
    feed: () -> ByteArray?,
    manifest: (tag: String) -> Map<String, Any?>?,
    expired: () -> Boolean,
): Discovery {
    val listed = feed()?.let(ReleaseFeed::parse)
    // Downwind has releases, so a feed that lists none is not an answer.
    if (listed == null || listed.tags.isEmpty()) return Discovery.Failed
    val eligible = listed.tags.filter { tag ->
        val stage = ReleaseVersion.parse(tag.drop(1))?.stage
        tag != installed.tag && stage != null && stage >= installed.stage
    }
    // A full feed that no longer reaches the installed release may have left a newer one out.
    var complete = listed.entries < FEED_ENTRIES || installed.tag in listed.tags
    val found = ArrayList<Candidate>()
    for (tag in eligible) {
        if (expired()) {
            complete = false
            break
        }
        val result = manifest(tag)?.let { candidate(tag, it, installed) } ?: Candidate.Unreadable
        if (result == Candidate.Unreadable) complete = false else found += result
    }
    val installable = found.filterIsInstance<Candidate.Installable>().maxByOrNull { it.release.versionCode }
    if (installable != null) return Discovery.Found(installable.release, complete)
    val page = found.filterIsInstance<Candidate.ForReleasesPage>().maxByOrNull { it.versionCode }
    return when {
        page != null -> Discovery.ReleasesPage(page.reason, complete)
        complete -> Discovery.NoNewer
        else -> Discovery.Incomplete
    }
}

/** How the last check ended. */
internal enum class CheckResult { NEWER, NO_NEWER, INCOMPLETE, FAILED, RELEASES_PAGE }

/** What the app knows about newer releases. [result] is null before the first check. */
internal data class UpdateKnowledge(
    val result: CheckResult? = null,
    val atMillis: Long = 0,
    /** A release that can be downloaded, from this check or an earlier one. */
    val release: AppRelease? = null,
    val complete: Boolean = true,
    val page: PageReason? = null,
) {
    /** A check that did not read everything never takes away what an earlier one found. */
    fun after(discovery: Discovery, nowMillis: Long): UpdateKnowledge = when (discovery) {
        is Discovery.Found -> UpdateKnowledge(CheckResult.NEWER, nowMillis, discovery.release, discovery.complete)
        is Discovery.ReleasesPage -> UpdateKnowledge(
            CheckResult.RELEASES_PAGE, nowMillis, release.takeUnless { discovery.complete },
            discovery.complete, discovery.reason,
        )
        Discovery.NoNewer -> UpdateKnowledge(CheckResult.NO_NEWER, nowMillis)
        Discovery.Incomplete -> UpdateKnowledge(CheckResult.INCOMPLETE, nowMillis, release, complete = false)
        Discovery.Failed -> UpdateKnowledge(CheckResult.FAILED, nowMillis, release, complete = false)
    }

    /** Once the installed app has reached what was found, none of it applies any more. */
    fun forInstalled(versionCode: Long): UpdateKnowledge =
        if (release != null && release.versionCode <= versionCode) UpdateKnowledge() else this
}

/** What the Status Center and the Support page may say about the app's own updates. */
internal enum class AppUpdateStatus { NOT_CHECKED, CHECKING, NO_NEWER, AVAILABLE, INCOMPLETE }

internal fun appUpdateStatus(knowledge: UpdateKnowledge, checking: Boolean): AppUpdateStatus = when {
    checking -> AppUpdateStatus.CHECKING
    knowledge.release != null || knowledge.result == CheckResult.RELEASES_PAGE -> AppUpdateStatus.AVAILABLE
    knowledge.result == CheckResult.NO_NEWER -> AppUpdateStatus.NO_NEWER
    knowledge.result == null -> AppUpdateStatus.NOT_CHECKED
    else -> AppUpdateStatus.INCOMPLETE
}
