package me.ditom.downwind.download

import java.io.File
import java.io.FileOutputStream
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
    /**
     * The SHA-256 (lowercase hex) of the bytes the app published, checked against the pending file before it was
     * committed. Null for entries written before it was kept. It is only ever taken from that publication: hashing
     * the file later would trust whatever is there by then.
     */
    val sha256: String? = null,
    /** The job of the latest Redownload started from this entry, so that its identical result can take this place. */
    val redownloadJob: String? = null,
) {
    /**
     * Whether [new], the result of a Redownload started from this entry, takes its place: this entry's file was deleted
     * in the app, and [new] has the same source, the same format and provably the same content.
     */
    fun isReplacedBy(new: HistoryEntry) = deleted && !new.deleted && redownloadJob == new.id && id != new.id &&
        source == new.source && format == new.format && sha256 != null && sha256 == new.sha256

    companion object {
        fun of(
            record: DownloadRecord, uri: String, displayName: String, bytes: Long, completedAtMillis: Long,
            verified: Boolean = true,
        ) = HistoryEntry(record.id, record.source, record.format, record.title, record.mimeType, displayName,
            bytes, completedAtMillis, uri, verified, sha256 = record.outputSha256)
    }
}

/** Why an entry entered or left History, for the local event log. */
internal enum class HistoryEvent { ADDED, REMOVED, FILE_DELETED, LIMIT, REPLACED, CLEARED }

/**
 * The state of History as found on disk. [unreadable] files are kept but cannot be shown. [unexplained] entries were
 * recorded as added, never recorded as removed, and are gone: nothing in the app accounts for them.
 */
internal data class HistoryAudit(val entries: Int, val unreadable: Int, val unexplained: Int)

/**
 * One file per entry under [root]. Removing an entry never touches the saved media. [EVENTS] beside them records when
 * entries were added and why they left (times and random entry ids only; no titles, links or names), so that an entry
 * that vanishes can be explained. It stays on the device.
 */
internal class DownloadHistory(
    private val root: File,
    private val limit: Int = 500,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    @Synchronized
    fun add(entry: HistoryEntry) {
        require(valid(entry)) { "Invalid history entry" }
        val new = !file(entry.id).exists()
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
            entry.sha256?.let { setProperty("sha256", it) }
            entry.redownloadJob?.let { setProperty("redownload", it) }
        })
        if (new) record(HistoryEvent.ADDED, entry.id)
        // Only after the new entry is durably written: a process death between the two leaves both.
        list().filter { it.isReplacedBy(entry) }.forEach { remove(it.id, HistoryEvent.REPLACED) }
        // The entry just written is never the one trimmed, even if the clock was set back and it sorts as the oldest.
        list().filter { it.id != entry.id }.drop(limit - 1).forEach { remove(it.id, HistoryEvent.LIMIT) }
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
                properties.getProperty("deleted") == "true",
                // A damaged value costs the entry its fingerprint or its link, never the entry.
                properties.getProperty("sha256")?.takeIf(digest::matches),
                properties.getProperty("redownload")?.takeIf(uuid::matches))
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

    /**
     * Remembers that [job] is a Redownload of the entry [id]. Only a retained File deleted entry of the same source and
     * format is linked. False when nothing was linked.
     */
    @Synchronized
    fun markRedownload(id: String, job: DownloadRecord): Boolean {
        val entry = load(id) ?: return false
        if (!entry.deleted || entry.source != job.source || entry.format != job.format) return false
        add(entry.copy(redownloadJob = job.id))
        return true
    }

    @Synchronized
    fun remove(id: String, why: HistoryEvent = HistoryEvent.REMOVED): Boolean {
        if (!uuid.matches(id)) return false
        val file = file(id)
        if (!file.exists()) return true
        // Written first: if the process dies between the two, the entry is still there and nothing is unexplained.
        record(why, id)
        return file.delete() || !file.exists()
    }

    /**
     * Removes every readable entry; saved files are never touched. Returns how many could not be removed. An entry that
     * cannot be read is left where it is. Not locked as a whole, so that readers never wait for it: it removes what was
     * listed when it began, and an entry added meanwhile stays.
     */
    fun clear(): Int = list().count { !remove(it.id, HistoryEvent.CLEARED) }

    @Synchronized
    fun audit(): HistoryAudit {
        val files = root.listFiles().orEmpty().filter { it.name.endsWith(SUFFIX) }
        val present = files.map { it.name.removeSuffix(SUFFIX) }.toSet()
        val last = events().associate { it.second to it.first }
        return HistoryAudit(
            entries = list().size,
            unreadable = files.size - list().size,
            unexplained = last.count { (id, event) -> event == HistoryEvent.ADDED && id !in present },
        )
    }

    /** The latest events, oldest first, as `time event id` lines. */
    @Synchronized
    fun recentEvents(count: Int): List<String> = lines().takeLast(count)

    private fun events() = lines().mapNotNull { line ->
        val parts = line.split(' ')
        val event = parts.getOrNull(1)?.let { name -> HistoryEvent.entries.firstOrNull { it.name == name } }
        if (parts.size == 3 && event != null) event to parts[2] else null
    }

    private fun lines(): List<String> = runCatching {
        File(root, EVENTS).takeIf { it.isFile && it.length() <= MAX_LOG_BYTES }?.readLines()
    }.getOrNull().orEmpty()

    /** Best effort: a log that cannot be written must never stop History from changing. */
    private fun record(event: HistoryEvent, id: String) {
        runCatching {
            val log = File(root, EVENTS)
            if (log.length() > TRIM_LOG_BYTES) log.writeText(lines().takeLast(KEPT_EVENTS).joinToString("") { "$it\n" })
            FileOutputStream(log, true).use {
                it.write("${nowMillis()} ${event.name} $id\n".toByteArray())
                it.fd.sync()
            }
        }
    }

    private fun file(id: String) = File(root, id + SUFFIX)

    private fun valid(entry: HistoryEntry) = with(entry) {
        uuid.matches(id) && token.matches(source) && token.matches(format) &&
            title.length in 1..300 && title.none { it.isISOControl() } &&
            displayName.length in 1..300 && displayName.none { it.isISOControl() || it == '/' } &&
            bytes > 0 && completedAtMillis > 0 && uri.length <= 256 && uri.startsWith("content://media/")
    }

    private companion object {
        const val SUFFIX = ".properties"
        const val EVENTS = "events.log"
        // About 70 bytes an event: trimmed to the latest KEPT_EVENTS once it passes TRIM_LOG_BYTES.
        const val KEPT_EVENTS = 2_000
        const val TRIM_LOG_BYTES = 200_000L
        const val MAX_LOG_BYTES = 1L shl 20
        const val MAX_BYTES = 16 * 1024
        val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        val token = Regex("[A-Za-z0-9._-]{1,64}")
        val digest = Regex("[0-9a-f]{64}")
    }
}
