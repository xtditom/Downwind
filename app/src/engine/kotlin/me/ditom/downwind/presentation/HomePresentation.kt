package me.ditom.downwind.presentation

import me.ditom.downwind.engine.YouTubeFormat

/**
 * The format a Redownload starts from: the one the file was saved in, only if this listing still offers exactly that.
 * Otherwise null, and the screen says so; another format is never put in its place without telling the user.
 */
internal fun redownloadChoice(formats: List<YouTubeFormat>, savedSuffix: String): YouTubeFormat? =
    formats.firstOrNull { it.filenameSuffix == savedSuffix }

/** Where Home is in its one task. */
internal enum class HomeStage { IDLE, CHECKING, RESULT }

/** A failed check counts as a result: its message and Retry are content, and belong near the top too. */
internal fun homeStage(checking: Boolean, showingOutcome: Boolean) = when {
    checking -> HomeStage.CHECKING
    showingOutcome -> HomeStage.RESULT
    else -> HomeStage.IDLE
}

/** The share of the available height at which the middle of the wordmark and link group rests while idle. */
internal const val HOME_IDLE_FOCUS = 0.25f

/**
 * The space above the wordmark and link group, in pixels. While idle the group's middle sits at a quarter of
 * [availablePx], but never so low that it would not fit; during a check, with results, with the keyboard open, or on a
 * window too short to spare any, the group starts at the top. Content never moves below where it started.
 */
internal fun homeTopSpace(stage: HomeStage, availablePx: Float, groupPx: Float, keyboard: Boolean): Float {
    if (stage != HomeStage.IDLE || keyboard || availablePx <= 0f) return 0f
    return (availablePx * HOME_IDLE_FOCUS - groupPx / 2f).coerceIn(0f, maxOf(0f, availablePx - groupPx))
}
