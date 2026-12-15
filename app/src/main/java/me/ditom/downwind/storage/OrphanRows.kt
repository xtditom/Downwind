package me.ditom.downwind.storage

import me.ditom.downwind.download.DownloadRecord

/**
 * Which of this app's pending Downloads rows ([rows]: id and display name) are the leftovers of a publication of
 * [displayName] that died before its entry was recorded. MediaStore may number a colliding name, for example
 * "name (1).mp4". A row that another job owns ([others]: recorded as its entry, or exactly its file name) is never
 * ours to remove, although it may look like a numbered variant: "Song.mp4" and "Song (1).mp4" can be two videos
 * published at the same time. When a name cannot be told apart the row is left; Android drops abandoned pending rows.
 */
internal fun orphanRows(
    displayName: String, rows: List<Pair<Long, String>>, uri: (Long) -> String, others: Collection<DownloadRecord>,
): List<Long> {
    val name = PublicationName.parse(displayName)?.displayName ?: return emptyList()
    val stem = Regex.escape(name.substringBeforeLast('.'))
    val extension = Regex.escape(name.substringAfterLast('.'))
    val ownName = Regex("$stem( \\([0-9]{1,4}\\))?\\.$extension")
    val theirNames = others.mapTo(HashSet()) { it.displayName }
    val theirUris = others.mapNotNullTo(HashSet()) { it.pendingUri }
    return rows.filter { (id, rowName) -> ownName.matches(rowName) && rowName !in theirNames && uri(id) !in theirUris }
        .map { it.first }
}
