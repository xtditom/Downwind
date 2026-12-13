package me.ditom.downwind.presentation

import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.named

/**
 * The format a Redownload starts from: the one the file was saved in, only if this listing still offers exactly that.
 * Otherwise null, and the screen says so; another format is never put in its place without telling the user.
 */
internal fun redownloadChoice(formats: List<YouTubeFormat>, savedSuffix: String): YouTubeFormat? =
    formats.named(savedSuffix)

/** Where Home is in its one task. */
internal enum class HomeStage { IDLE, CHECKING, RESULT }

/** Whether checking the same link again can end differently. A link that is not a video link cannot. */
internal fun canRetryLookup(reason: ListingFailure) = reason != ListingFailure.UNSUPPORTED_URL

/** Only a found video moves Home to its result arrangement; a check, and a check that failed, leave the group in place. */
internal fun homeStage(checking: Boolean, found: Boolean) = when {
    checking -> HomeStage.CHECKING
    found -> HomeStage.RESULT
    else -> HomeStage.IDLE
}

/** The share of the available height at which the middle of the wordmark and link group rests before a result. */
internal const val HOME_IDLE_FOCUS = 0.25f

/**
 * The space above the wordmark and link group, in pixels. Without a result the group's middle rests at a quarter of
 * [restingPx], the height there is without the keyboard, so that checking does not move it. [availablePx] is the height
 * there is now: with the keyboard open the group moves up only as far as needed to stay whole above it. With a result it
 * starts at the top. It never moves below where it rests.
 */
internal fun homeTopSpace(stage: HomeStage, restingPx: Float, availablePx: Float, groupPx: Float): Float {
    if (stage == HomeStage.RESULT || availablePx <= 0f) return 0f
    val rest = maxOf(0f, restingPx * HOME_IDLE_FOCUS - groupPx / 2f)
    return rest.coerceAtMost(maxOf(0f, availablePx - groupPx))
}
