package me.ditom.downwind.download

import java.io.File
import java.io.IOException
import java.util.Properties
import me.ditom.downwind.media.MediaPostprocessFailure
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.storage.PublicationName
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferRole

/**
 * QUEUED: waits for its turn; only these start on their own. RUNNING: the active job, or one that died with
 * its process. PAUSED: the user stopped it; its data is kept. INTERRUPTED: something else stopped it; its
 * data is kept. FAILED and CANCELLED hold no data and can be retried from the start. CANCELLING: the user
 * cancelled; only cleanup remains. PUBLISHING: copying into or committing to MediaStore. A finished download
 * leaves the journal for the history.
 */
internal enum class JobPhase { QUEUED, RUNNING, PAUSED, INTERRUPTED, FAILED, CANCELLED, CANCELLING, PUBLISHING }

internal data class CompletedStream(
    val sha256: String,
    val durationMs: Long,
    val codecs: Set<String>,
    val m4a: Boolean,
)

/**
 * [key] names the source stream (an itag) and [identity] the upstream representation it came from (the
 * `lmt` value). Partial bytes are reused only when key, exact size and a non-empty identity all match.
 */
internal data class StreamRecord(
    val role: TransferRole,
    val key: String,
    val bytes: Long,
    val identity: String,
    val completed: CompletedStream? = null,
)

/** Persistent state of one download. It never holds signed media URLs. */
internal data class DownloadRecord(
    val id: String,
    val createdAtMillis: Long,
    val source: String,
    val format: String,
    val title: String,
    val displayName: String,
    val mimeType: String,
    val streams: List<StreamRecord>,
    val phase: JobPhase = JobPhase.RUNNING,
    val reason: String? = null,
    val publishStartedAtSeconds: Long? = null,
    val pendingUri: String? = null,
    val outputSha256: String? = null,
    val outputBytes: Long? = null,
    /** Position in the queue; lower runs first. */
    val order: Long = createdAtMillis,
    /** Last change of the job's state. Kept data expires this long after it. */
    val updatedAtMillis: Long = createdAtMillis,
) {
    fun stream(role: TransferRole) = streams.first { it.role == role }

    fun withStream(next: StreamRecord) = copy(streams = streams.map { if (it.role == next.role) next else it })

    val complete get() = streams.all { it.completed != null }

    fun withoutPublication() = copy(publishStartedAtSeconds = null, pendingUri = null, outputSha256 = null,
        outputBytes = null)
}

/**
 * One directory per job under [root]: `job.properties` and one directory per stream. Records are replaced
 * atomically. Anything that does not parse strictly is treated as damaged and discarded with its data.
 */
internal class DownloadJournal(val root: File) {
    fun directory(id: String) = File(root, id)

    fun streamDirectory(id: String, role: TransferRole) = File(directory(id), role.name.lowercase())

    @Synchronized
    fun save(record: DownloadRecord) {
        require(valid(record)) { "Invalid download record" }
        writeAtomically(File(directory(record.id), RECORD), write(record))
    }

    @Synchronized
    fun load(id: String): DownloadRecord? = try {
        if (!uuid.matches(id)) null
        else readProperties(File(directory(id), RECORD), MAX_RECORD_BYTES)?.let(::read)?.takeIf { it.id == id }
    } catch (_: Exception) {
        null
    }

    /** Every job directory, with its record or null when the record is missing or damaged. */
    @Synchronized
    fun entries(): List<Pair<String, DownloadRecord?>> =
        root.listFiles().orEmpty().filter { it.isDirectory }.map { it.name to load(it.name) }

    /** The other jobs' records: the entries a job's publication clean-up must not mistake for its own. */
    fun others(record: DownloadRecord): List<DownloadRecord> =
        entries().mapNotNull { it.second }.filter { it.id != record.id }

    /** Bytes of this job's streams that are on the device. */
    fun keptBytes(record: DownloadRecord) = record.streams.sumOf { stream ->
        val name = if (stream.completed != null) RetainedJob.MEDIA else RetainedJob.MEDIA + ".part"
        val file = File(streamDirectory(record.id, stream.role), name)
        if (file.isFile) minOf(file.length(), stream.bytes) else 0L
    }

    /** Deletes the job's downloaded data and returns the record without it. The record is not saved. */
    @Synchronized
    fun releaseData(record: DownloadRecord): DownloadRecord {
        require(valid(record)) { "Invalid download record" }
        for (stream in record.streams) streamDirectory(record.id, stream.role).deleteRecursively()
        return record.copy(streams = record.streams.map { it.copy(completed = null) })
    }

    @Synchronized
    fun delete(id: String): Boolean {
        val directory = File(root, id)
        // Only direct children of the journal root are removed.
        if (directory.parentFile != root || id.isEmpty() || id.contains('/') || id == "." || id == "..") return false
        return try {
            directory.deleteRecursively() || !directory.exists()
        } catch (_: SecurityException) {
            false
        }
    }

    companion object {
        const val RECORD = "job.properties"
        const val RETENTION_MILLIS = 7L * 24 * 60 * 60 * 1000
        // Version 1 records, from builds with one kept job, have no queue position or update time.
        private const val VERSION = "2"
        private const val MAX_RECORD_BYTES = 16 * 1024
        private const val MAX_STREAM_BYTES = 4L shl 30
        private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private val token = Regex("[A-Za-z0-9._-]{1,64}")
        private val digits = Regex("[0-9]{1,20}")
        private val hex = Regex("[0-9a-f]{64}")
        private val codecs = setOf("h264", "vp9", "av1", "aac", "opus")
        private val mimeTypes = setOf("video/mp4", "audio/mp4", "video/webm", "audio/ogg")
        private val roleSets = setOf(
            listOf(TransferRole.VIDEO_ONLY, TransferRole.AUDIO_ONLY), listOf(TransferRole.AUDIO_ONLY),
        )

        fun valid(record: DownloadRecord): Boolean = with(record) {
            uuid.matches(id) && createdAtMillis > 0 && token.matches(source) && token.matches(format) &&
                title.length in 1..300 && title.none { it.isISOControl() } &&
                PublicationName.parse(displayName)?.let { it.displayName == displayName && it.mimeType == mimeType } == true &&
                mimeType in mimeTypes && streams.map { it.role } in roleSets && streams.all { stream ->
                    Regex("[0-9]{1,6}").matches(stream.key) && stream.bytes in 1..MAX_STREAM_BYTES &&
                        (stream.identity.isEmpty() || digits.matches(stream.identity)) && stream.completed?.let {
                            hex.matches(it.sha256) && it.durationMs > 0 && it.codecs.isNotEmpty() && codecs.containsAll(it.codecs)
                        } != false
                } && (reason == null || token.matches(reason)) && (publishStartedAtSeconds ?: 1) > 0 &&
                (pendingUri == null || pendingUri.length <= 256 && pendingUri.startsWith("content://media/")) &&
                (outputSha256 == null || hex.matches(outputSha256)) && (outputBytes ?: 1) > 0 &&
                order >= 0 && updatedAtMillis > 0
        }

        private fun write(record: DownloadRecord) = Properties().apply {
            fun set(key: String, value: Any?) { if (value != null) setProperty(key, value.toString()) }
            set("version", VERSION)
            set("id", record.id)
            set("created", record.createdAtMillis)
            set("source", record.source)
            set("format", record.format)
            set("title", record.title)
            set("name", record.displayName)
            set("mime", record.mimeType)
            set("streams", record.streams.joinToString(",") { it.role.name })
            for (stream in record.streams) {
                val prefix = "stream.${stream.role.name}."
                set(prefix + "key", stream.key)
                set(prefix + "bytes", stream.bytes)
                set(prefix + "identity", stream.identity)
                stream.completed?.let {
                    set(prefix + "sha256", it.sha256)
                    set(prefix + "duration", it.durationMs)
                    set(prefix + "codecs", it.codecs.sorted().joinToString(","))
                    set(prefix + "m4a", it.m4a)
                }
            }
            set("phase", record.phase.name)
            set("reason", record.reason)
            set("publish.started", record.publishStartedAtSeconds)
            set("publish.uri", record.pendingUri)
            set("publish.sha256", record.outputSha256)
            set("publish.bytes", record.outputBytes)
            set("order", record.order)
            set("updated", record.updatedAtMillis)
        }

        private fun read(properties: Properties): DownloadRecord? {
            val used = mutableSetOf<String>()
            fun opt(key: String): String? = properties.getProperty(key)?.also { used += key }
            fun req(key: String): String = checkNotNull(opt(key))
            fun long(key: String): Long? = opt(key)?.let { check(digits.matches(it)); it.toLong() }
            fun bool(key: String): Boolean = when (req(key)) { "true" -> true; "false" -> false; else -> error("bool") }
            val version = req("version")
            check(version == VERSION || version == "1")
            val roles = req("streams").split(',').map { TransferRole.valueOf(it) }
            val streams = roles.map { role ->
                val prefix = "stream.${role.name}."
                val sha = opt(prefix + "sha256")
                StreamRecord(role, req(prefix + "key"), checkNotNull(long(prefix + "bytes")), req(prefix + "identity"),
                    sha?.let {
                        CompletedStream(it, checkNotNull(long(prefix + "duration")),
                            req(prefix + "codecs").split(',').toSet(), bool(prefix + "m4a"))
                    })
            }
            val created = checkNotNull(long("created"))
            val record = DownloadRecord(
                id = req("id"),
                createdAtMillis = created,
                source = req("source"),
                format = req("format"),
                title = req("title"),
                displayName = req("name"),
                mimeType = req("mime"),
                streams = streams,
                phase = JobPhase.valueOf(req("phase")),
                reason = opt("reason"),
                publishStartedAtSeconds = long("publish.started"),
                pendingUri = opt("publish.uri"),
                outputSha256 = opt("publish.sha256"),
                outputBytes = long("publish.bytes"),
                order = if (version == VERSION) checkNotNull(long("order")) else created,
                updatedAtMillis = if (version == VERSION) checkNotNull(long("updated")) else created,
            )
            // Strict: an unknown key means the record is not one this build wrote.
            check(properties.stringPropertyNames() == used && valid(record))
            return record
        }
    }
}

/**
 * The live record of one job. Every change is written before the caller continues. A user's cancel or pause
 * is sticky: later updates cannot turn it back into a running job. After [discard], nothing is written.
 */
internal class JobHandle(private val journal: DownloadJournal, initial: DownloadRecord) {
    private var current = initial
    private var cancelling = initial.phase == JobPhase.CANCELLING
    private var pausing = false
    private var discarded = false

    val id = initial.id

    @Synchronized
    fun record() = current

    @Synchronized
    fun update(change: (DownloadRecord) -> DownloadRecord) {
        val changed = change(current)
        settle {
            when {
                cancelling -> changed.copy(phase = JobPhase.CANCELLING)
                pausing -> changed.copy(phase = JobPhase.PAUSED)
                else -> changed
            }
        }
    }

    /** Writes the job's final state, which replaces a recorded cancel or pause. */
    @Synchronized
    fun settle(change: (DownloadRecord) -> DownloadRecord) {
        if (discarded) throw IOException("Download record was discarded")
        val next = change(current)
        journal.save(next)
        current = next
    }

    /** Records the user's cancellation. Best effort: failing to write it must not delay the stop. */
    @Synchronized
    fun markCancelling() {
        if (discarded || cancelling) return
        cancelling = true
        mark(JobPhase.CANCELLING)
    }

    /** Records the user's pause, so that a process death before the job stops does not look like a failure. */
    @Synchronized
    fun markPausing() {
        if (discarded || cancelling) return
        pausing = true
        mark(JobPhase.PAUSED)
    }

    private fun mark(phase: JobPhase) {
        try {
            settle { it.copy(phase = phase) }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun isCancelling() = cancelling

    @Synchronized
    fun isPausing() = pausing

    @Synchronized
    fun discard(): Boolean {
        discarded = true
        return journal.delete(id)
    }

    fun streamDirectory(role: TransferRole) = journal.streamDirectory(id, role)
}

/**
 * Whether a stopped job keeps its data for Resume. Failures that a later attempt can overcome keep it:
 * connection loss, timeouts, an expired or refused media URL, storage and engine faults, publication
 * steps, and an interruption that was not the user's choice. A user cancellation, a policy or size
 * refusal, media that failed validation and a changed source discard it.
 */
internal fun DownloadOutcome.retainable(): Boolean = when (this) {
    is DownloadOutcome.Saved, is DownloadOutcome.SavedWithoutMetadata -> false
    is DownloadOutcome.Cancelled -> interrupted
    is DownloadOutcome.TransferFailed -> reason in setOf(
        TransferFailure.INTERRUPTED, TransferFailure.DEADLINE, TransferFailure.TLS, TransferFailure.UNEXPECTED_RESPONSE,
        TransferFailure.STORAGE, TransferFailure.ENGINE, TransferFailure.BUSY,
    )
    is DownloadOutcome.PostprocessingFailed -> failure.reason in setOf(
        MediaPostprocessFailure.DEADLINE, MediaPostprocessFailure.STORAGE, MediaPostprocessFailure.BUSY,
    )
    is DownloadOutcome.PublicationFailed -> failure.reason in setOf(
        PublicationFailure.CREATE_FAILED, PublicationFailure.COPY_FAILED, PublicationFailure.VERIFICATION_FAILED,
        PublicationFailure.COMMIT_FAILED, PublicationFailure.DEADLINE,
    )
}

/** MediaStore access for recovery. Every method acts only on entries this job recorded or named. */
internal interface PublicationCheck {
    sealed interface State {
        /** The entry was committed. [verified] when its size and SHA-256 match the recorded output. */
        data class Committed(val displayName: String?, val mimeType: String?, val verified: Boolean) : State
        data object Pending : State
        data object Missing : State
        /** MediaStore gave no answer: nothing is known, so nothing may be forgotten. */
        data object Unknown : State
    }

    fun state(uri: String, bytes: Long?, sha256: String?): State

    /** Removes the entry only while it is still pending. True when no pending entry remains. */
    fun removePending(uri: String): Boolean

    /**
     * Removes this app's pending entries named for [displayName] (or MediaStore's numbered variant of it)
     * created since [sinceSeconds]: a publication that died before its entry was recorded. An entry that
     * [others] (the other jobs) own or are named for is never removed: two jobs publishing at once can have names
     * that look like numbered variants of each other ("Song.mp4" and "Song (1).mp4"). If the name is ambiguous the
     * entry stays; Android removes an abandoned pending entry itself.
     */
    fun removeOrphans(displayName: String, sinceSeconds: Long, others: Collection<DownloadRecord>): Boolean
}

/**
 * Removes the job's pending Downloads entry, if it recorded or named one. Committed entries are never
 * touched. Returns the record without publication state, or null when removal could not be confirmed.
 */
internal fun removePublication(
    check: PublicationCheck, record: DownloadRecord, others: Collection<DownloadRecord> = emptyList(),
): DownloadRecord? {
    val uri = record.pendingUri
    val removed = when {
        uri != null -> when (check.state(uri, record.outputBytes, record.outputSha256)) {
            PublicationCheck.State.Pending -> check.removePending(uri)
            PublicationCheck.State.Unknown -> false
            else -> true
        }
        record.publishStartedAtSeconds != null -> check.removeOrphans(record.displayName, record.publishStartedAtSeconds, others)
        else -> true
    }
    return if (removed) record.withoutPublication() else null
}

/**
 * Brings the journal and history to a consistent state after process death. Call once per process, before
 * any job runs. A committed publication becomes a history entry and is never copied again; a job that was
 * running becomes interrupted; queued and paused jobs keep their state. Nothing is started. Returns the
 * history entries added.
 */
internal fun recoverDownloads(
    journal: DownloadJournal, check: PublicationCheck, history: DownloadHistory, nowMillis: Long,
): List<HistoryEntry> {
    val saved = mutableListOf<HistoryEntry>()
    for ((id, loaded) in journal.entries()) {
        val record = loaded ?: run {
            journal.delete(id)
            null
        } ?: continue
        var next = record
        try {
            val uri = record.pendingUri
            val state = uri?.let { check.state(it, record.outputBytes, record.outputSha256) }
            if (uri != null && state is PublicationCheck.State.Committed) {
                val entry = HistoryEntry.of(record, uri, state.displayName ?: record.displayName,
                    record.outputBytes ?: record.streams.sumOf { it.bytes },
                    record.publishStartedAtSeconds?.times(1000) ?: nowMillis, state.verified)
                history.add(entry)
                journal.delete(id)
                saved += entry
                continue
            }
            // Without an answer the publication stays recorded and the next start asks again.
            if (state != PublicationCheck.State.Unknown &&
                (record.pendingUri != null || record.publishStartedAtSeconds != null)
            ) {
                next = removePublication(check, record, journal.others(record)) ?: next
            }
            next = when (next.phase) {
                JobPhase.CANCELLING -> journal.releaseData(next).copy(phase = JobPhase.CANCELLED, reason = null,
                    updatedAtMillis = nowMillis)
                JobPhase.RUNNING, JobPhase.PUBLISHING -> next.copy(phase = JobPhase.INTERRUPTED,
                    reason = next.reason ?: "PROCESS_STOPPED")
                else -> next
            }
            // A clock that moved backwards must not delete data.
            val expired = nowMillis - next.updatedAtMillis > DownloadJournal.RETENTION_MILLIS
            if (expired && journal.keptBytes(next) > 0) {
                next = journal.releaseData(next)
                if (next.phase != JobPhase.QUEUED) {
                    next = next.copy(phase = JobPhase.FAILED, reason = "EXPIRED", updatedAtMillis = nowMillis)
                }
            }
            if (next != record) journal.save(next)
        } catch (_: IOException) {
            // Keep the existing record for the next attempt rather than losing the user's data.
        } catch (_: RuntimeException) {
            // MediaStore failing for one job must not stop the others from being recovered.
        }
    }
    return saved
}
