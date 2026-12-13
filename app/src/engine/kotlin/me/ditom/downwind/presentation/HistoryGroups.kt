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

/** How a History card states when it finished, given the group heading above it: the heading already says the day. */
internal enum class HistoryStamp { TIME, WEEKDAY_AND_TIME, DATE_AND_TIME }

internal fun historyStamp(group: HistoryGroup) = when (group) {
    HistoryGroup.TODAY, HistoryGroup.YESTERDAY -> HistoryStamp.TIME
    HistoryGroup.THIS_WEEK -> HistoryStamp.WEEKDAY_AND_TIME
    HistoryGroup.EARLIER -> HistoryStamp.DATE_AND_TIME
}

/** The prominent action of a History card: Open the file, or, for an entry kept after an in-app deletion, Redownload. */
internal enum class HistoryPrimary { OPEN, REDOWNLOAD }

/** What a History card offers. Remove (the record only) is never conditional. */
internal data class HistoryActionState(
    val primary: HistoryPrimary, val primaryEnabled: Boolean, val share: Boolean, val copyLink: Boolean, val delete: Boolean,
)

/**
 * Files that are gone cannot be opened, shared or deleted; a link needs a real video ID. An entry kept after the user
 * deleted its file in the app ([deleted]) offers Redownload in place of Open, and only with a trustworthy video ID. A
 * file that is merely [fileMissing] (moved, renamed, deleted elsewhere, or not visible to the app) is never treated as
 * deleted and offers no Redownload: that it is gone is not established. A [fileChanged] one (renamed, moved or replaced
 * elsewhere) can still be opened and shared but not deleted from here: Downwind deletes only the file as it saved it.
 */
internal fun historyActions(
    fileMissing: Boolean, deleted: Boolean, source: String, fileChanged: Boolean = false,
): HistoryActionState {
    val link = sourceLink(source) != null
    return if (deleted) HistoryActionState(HistoryPrimary.REDOWNLOAD, link, share = false, copyLink = link, delete = false)
    else HistoryActionState(HistoryPrimary.OPEN, !fileMissing, !fileMissing, link, !fileMissing && !fileChanged)
}
