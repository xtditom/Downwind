package me.ditom.downwind.presentation

/** An ordinary notice goes by itself; an important one stays until the user dismisses it. */
internal enum class NoticeKind { ORDINARY, IMPORTANT }

/** [serial] makes two notices with the same text different, so the newer one restarts the countdown. */
internal data class TimedNotice(val text: String, val kind: NoticeKind, val serial: Long)

internal const val ORDINARY_NOTICE_MILLIS = 5_000L

/**
 * How long a notice stays: null for one that must be dismissed. [recommendedMillis] is what Android's accessibility
 * settings ask for the same text; the notice never goes sooner than either.
 */
internal fun noticeMillis(kind: NoticeKind, recommendedMillis: Long?): Long? = when (kind) {
    NoticeKind.IMPORTANT -> null
    NoticeKind.ORDINARY -> maxOf(ORDINARY_NOTICE_MILLIS, recommendedMillis ?: 0L)
}

/** The shrinking line is motion: it is drawn unless animations are off, in which case time simply runs out. */
internal fun showsCountdown(motion: MotionLevel) = motion != MotionLevel.NONE
