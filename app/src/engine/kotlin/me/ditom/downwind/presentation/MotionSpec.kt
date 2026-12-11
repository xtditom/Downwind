package me.ditom.downwind.presentation

import kotlin.math.roundToInt

/** Reduced motion keeps changes visible but shorter and without travel. */
private const val REDUCED_SHARE = 0.6

/** How long a change of [base] milliseconds takes at [level]: as designed, shorter, or instant. */
internal fun motionMillis(base: Int, level: MotionLevel): Int = when (level) {
    MotionLevel.FULL -> base
    MotionLevel.REDUCED -> (base * REDUCED_SHARE).roundToInt()
    MotionLevel.NONE -> 0
}

/** Only full motion moves, scales or stretches things; reduced motion fades. */
internal val MotionLevel.travels get() = this == MotionLevel.FULL

/** Whether anything at all animates. */
internal val MotionLevel.animates get() = this != MotionLevel.NONE
