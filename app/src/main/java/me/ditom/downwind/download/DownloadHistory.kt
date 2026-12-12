package me.ditom.downwind.download

import java.io.File
import java.util.Properties

/**
 * One completed download. [id] is the job's, so recording the same publication twice replaces the entry
 * instead of adding one. [uri] refers to the saved file, which belongs to the user.
 */
internal data class HistoryEntry(
    val id: String,
    val source: String,
    val format: String,
    val title: String,
    val mimeType: String,
    val displayName: String,
    val bytes: Long,
    val completedAtMillis: Long,
    val uri: String,
    /** False when recovery found the committed file but could not match it to the job's output. */
    val verified: Boolean = true,
    /**
     * True only when the user deleted the file in the app and chose to keep this entry for redownload. Never inferred
     * from a file that is missing. Entries written before this existed have no such key and read as false.
     */
    val deleted: Boolean = false,
) {
    companion object {
        fun of(
            record: DownloadRecord, uri: String, displayName: String, bytes: Long, completedAtMillis: Long,
            verified: Boolean = true,
        ) = HistoryEntry(record.id, record.source, record.format, record.title, record.mimeType, displayName,
            bytes, completedAtMillis, uri, verified)
    }
}

/** One file per entry under [root]. Removing an entry never touches the saved media. */
internal class DownloadHistory(private val root: File, private val limit: Int = 500) {
    @Synchronized
    fun add(entry: HistoryEntry) {
        require(valid(entry)) { "Invalid history entry" }
        writeAtomically(file(entry.id), Properties().apply {
            setProperty("version", "1")
            setProperty("id", entry.id)
            setProperty("source", entry.source)
            setProperty("format", entry.format)
            setProperty("title", entry.title)
            setProperty("mime", entry.mimeType)
            setProperty("name", entry.displayName)
            setProperty("bytes", entry.bytes.toString())
            setProperty("completed", entry.completedAtMillis.toString())
            setProperty("uri", entry.uri)
            setProperty("verified", entry.verified.toString())
            if (entry.deleted) setProperty("deleted", "true")
        })
        list().drop(limit).forEach { remove(it.id) }
    }

    /** Newest first. Damaged entries are skipped. */
    @Synchronized
    fun list(): List<HistoryEntry> = root.listFiles().orEmpty()
        .filter { it.name.endsWith(SUFFIX) }
        .mapNotNull { load(it.name.removeSuffix(SUFFIX)) }
        .sortedWith(compareByDescending<HistoryEntry> { it.completedAtMillis }.thenBy { it.id })

    @Synchronized
    fun load(id: String): HistoryEntry? {
        if (!uuid.matches(id)) return null
        val properties = readProperties(file(id), MAX_BYTES) ?: return null
        return runCatching {
            fun get(key: String) = checkNotNull(properties.getProperty(key))
            check(get("version") == "1" && get("id") == id)
            HistoryEntry(id, get("source"), get("format"), get("title"), get("mime"), get("name"),
                get("bytes").toLong(), get("completed").toLong(), get("uri"), get("verified") == "true",
                properties.getProperty("deleted") == "true")
                .takeIf(::valid)
        }.getOrNull()
    }

    /** Marks an entry as deleted by the user in the app. False when there is no such entry. */
    @Synchronized
    fun markDeleted(id: String): Boolean {
        val entry = load(id) ?: return false
        if (!entry.deleted) add(entry.copy(deleted = true))
        return true
    }

    @Synchronized
    fun remove(id: String): Boolean = uuid.matches(id) && file(id).let { it.delete() || !it.exists() }

    private fun file(id: String) = File(root, id + SUFFIX)

    private fun valid(entry: HistoryEntry) = with(entry) {
        uuid.matches(id) && token.matches(source) && token.matches(format) &&
            title.length in 1..300 && title.none { it.isISOControl() } &&
            displayName.length in 1..300 && displayName.none { it.isISOControl() || it == '/' } &&
            bytes > 0 && completedAtMillis > 0 && uri.length <= 256 && uri.startsWith("content://media/")
    }

    private companion object {
        const val SUFFIX = ".properties"
        const val MAX_BYTES = 16 * 1024
        val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        val token = Regex("[A-Za-z0-9._-]{1,64}")
    }
}
