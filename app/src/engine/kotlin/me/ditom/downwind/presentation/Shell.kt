package me.ditom.downwind.presentation

import me.ditom.downwind.DownloadsTabChoice
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.StartScreen
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.QueueState

internal enum class DownloadsTab { QUEUE, HISTORY }

/**
 * The tab shown on entering Downloads without asking for one: the chosen one, or on Automatic the Queue while it holds
 * any entry and History otherwise.
 */
internal fun defaultTab(queue: QueueState, choice: DownloadsTabChoice = DownloadsTabChoice.AUTOMATIC) = when (choice) {
    DownloadsTabChoice.QUEUE -> DownloadsTab.QUEUE
    DownloadsTabChoice.HISTORY -> DownloadsTab.HISTORY
    DownloadsTabChoice.AUTOMATIC ->
        if (queue.items.isNotEmpty() || queue.active != null) DownloadsTab.QUEUE else DownloadsTab.HISTORY
}

/**
 * Notices a successful download leaving the queue with nothing in it. It hears how each job ended and then sees the
 * queue, and only that pairing counts, so removing or cancelling an entry never moves the user.
 */
internal class QueueDrain {
    private var finished: String? = null

    fun jobEnded(id: String, savedFile: Boolean) {
        finished = id.takeIf { savedFile }
    }

    /** True once: for the first state after a success that holds no job, whether running, waiting or stopped. */
    fun emptiedBy(queue: QueueState): Boolean {
        val id = finished ?: return false
        if (queue.active?.id == id) return false
        finished = null
        return queue.active == null && queue.items.isEmpty()
    }
}

/** Whether an emptied Queue that is on screen gives way to History. A user who opens on Queue stays there. */
internal fun movesToHistory(queueOnScreen: Boolean, choice: DownloadsTabChoice) =
    queueOnScreen && choice != DownloadsTabChoice.QUEUE

/** Whether a fresh start opens Downloads. [lastShown] is the name of the destination last on screen. */
internal fun startsOnDownloads(start: StartScreen, lastShown: String?) = when (start) {
    StartScreen.HOME -> false
    StartScreen.DOWNLOADS -> true
    StartScreen.LAST_USED -> lastShown == "DOWNLOADS"
}

/** Jobs that are running or waiting their turn. Stopped and failed entries are not counted. */
internal fun activeJobCount(queue: QueueState): Int {
    val active = queue.active ?: return queue.waiting
    return 1 + queue.items.count { it.record.id != active.id && it.record.phase == JobPhase.QUEUED }
}

/**
 * Whether the running-download strip is shown. It points at the queue, so it is hidden while the queue itself is
 * what is on screen, and while a full-screen page (Settings, About) covers the destinations. [turnedOff] is Home with
 * the strip switched off.
 */
internal fun stripVisible(
    hasActive: Boolean, destinationsShown: Boolean, queueOnScreen: Boolean, turnedOff: Boolean = false,
) = hasActive && destinationsShown && !queueOnScreen && !turnedOff

/** Local tips. Each describes something the app does today. */
internal enum class Tip(val profiles: Set<ExperienceProfile> = ExperienceProfile.entries.toSet()) {
    SHARE,
    PASTE,
    CHECK_FIRST,
    SAVED_IN,
    PROFILES,
    /** Where the variants a curated list leaves out are found. */
    ALL_FORMATS(setOf(ExperienceProfile.SIMPLE, ExperienceProfile.ADVANCED)),
    TERMINOLOGY,
    STREAM_DETAILS(setOf(ExperienceProfile.FULL)),
    QUEUE_CONTROLS,
    HISTORY,
    ENGINE_UPDATES,
}

internal fun tipsFor(profile: ExperienceProfile) = Tip.entries.filter { profile in it.profiles }

/**
 * The tip at rotation position [index]. The position outlives a profile change and the lists can differ, so it is
 * wrapped into whatever [tips] holds now. The caller animates the [Tip] itself, never a position: a transition still
 * showing the previous tip then needs nothing from the new list.
 */
internal fun tipAt(tips: List<Tip>, index: Int): Tip = tips[index.mod(tips.size)]

/**
 * Whether the tip on Home may move to the next one. It never moves while the user is typing or has a lookup or a
 * listing in front of them, while the screen is not in front, while the tip is pressed, when motion is off, or while
 * a screen reader is exploring (then nothing on screen changes by itself).
 */
internal fun tipMayRotate(
    typing: Boolean, lookupActive: Boolean, listingShown: Boolean, resumed: Boolean, pressed: Boolean,
    motionOff: Boolean, touchExploration: Boolean,
) = !typing && !lookupActive && !listingShown && resumed && !pressed && !motionOff && !touchExploration
