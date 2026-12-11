package me.ditom.downwind.presentation

import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.QueueState

internal enum class DownloadsTab { QUEUE, HISTORY }

/** The tab shown on entering Downloads: Queue while it holds any entry, otherwise History. */
internal fun defaultTab(queue: QueueState) =
    if (queue.items.isNotEmpty() || queue.active != null) DownloadsTab.QUEUE else DownloadsTab.HISTORY

/** Jobs that are running or waiting their turn. Stopped and failed entries are not counted. */
internal fun activeJobCount(queue: QueueState): Int {
    val active = queue.active ?: return queue.waiting
    return 1 + queue.items.count { it.record.id != active.id && it.record.phase == JobPhase.QUEUED }
}

/**
 * Whether the running-download strip is shown. It points at the queue, so it is hidden while the queue itself is
 * what is on screen, and while a full-screen page (Settings, About) covers the destinations.
 */
internal fun stripVisible(hasActive: Boolean, destinationsShown: Boolean, queueOnScreen: Boolean) =
    hasActive && destinationsShown && !queueOnScreen

/** Local tips. Each describes something the app does today. */
internal enum class Tip(val profiles: Set<ExperienceProfile> = ExperienceProfile.entries.toSet()) {
    SHARE,
    PASTE,
    CHECK_FIRST,
    SAVED_IN,
    PROFILES,
    MORE_OPTIONS(setOf(ExperienceProfile.SIMPLE)),
    ALTERNATIVES(setOf(ExperienceProfile.ADVANCED, ExperienceProfile.FULL)),
    TERMINOLOGY(setOf(ExperienceProfile.ADVANCED, ExperienceProfile.FULL)),
    STREAM_DETAILS(setOf(ExperienceProfile.FULL)),
    QUEUE_CONTROLS,
    HISTORY,
    ENGINE_UPDATES,
}

internal fun tipsFor(profile: ExperienceProfile) = Tip.entries.filter { profile in it.profiles }

/**
 * Whether the tip on Home may move to the next one. It never moves while the user is typing or has a lookup or a
 * listing in front of them, while the screen is not in front, while the tip is pressed, when motion is off, or while
 * a screen reader is exploring (then nothing on screen changes by itself).
 */
internal fun tipMayRotate(
    typing: Boolean, lookupActive: Boolean, listingShown: Boolean, resumed: Boolean, pressed: Boolean,
    motionOff: Boolean, touchExploration: Boolean,
) = !typing && !lookupActive && !listingShown && resumed && !pressed && !motionOff && !touchExploration
