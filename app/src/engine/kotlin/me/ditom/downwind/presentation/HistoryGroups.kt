package me.ditom.downwind.presentation

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Restrained date groups for History: today, yesterday, the rest of the last week, and anything older. */
internal enum class HistoryGroup { TODAY, YESTERDAY, THIS_WEEK, EARLIER }

/**
 * The group of something finished at [completedMillis], judged by calendar days in [zone], so a download at 23:59 is
 * "yesterday" a minute later. A time ahead of [nowMillis] (the clock was changed) counts as today.
 */
internal fun historyGroup(completedMillis: Long, nowMillis: Long, zone: ZoneId): HistoryGroup {
    val day = Instant.ofEpochMilli(completedMillis).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    return when (ChronoUnit.DAYS.between(day, today)) {
        in Long.MIN_VALUE..0L -> HistoryGroup.TODAY
        1L -> HistoryGroup.YESTERDAY
        in 2L..6L -> HistoryGroup.THIS_WEEK
        else -> HistoryGroup.EARLIER
    }
}

/** [items] newest first, split into consecutive groups; empty groups are left out. */
internal fun <T> groupHistory(items: List<T>, completedMillis: (T) -> Long, nowMillis: Long, zone: ZoneId): List<Pair<HistoryGroup, List<T>>> {
    val sorted = items.sortedByDescending(completedMillis)
    return HistoryGroup.entries.mapNotNull { group ->
        sorted.filter { historyGroup(completedMillis(it), nowMillis, zone) == group }.takeIf { it.isNotEmpty() }?.let { group to it }
    }
}
