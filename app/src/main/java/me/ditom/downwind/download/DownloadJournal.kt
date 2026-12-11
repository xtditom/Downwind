package me.ditom.downwind.download

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.READ
import java.util.Properties
import me.ditom.downwind.media.MediaPostprocessFailure
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.storage.PublicationName
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferRole

/**
 * RUNNING: a job of this process, or one that died with it. INTERRUPTED: stopped and kept for Resume.
 * CANCELLING: the user cancelled; only cleanup remains. PUBLISHING: copying into or committing to MediaStore.
 */
internal enum class JobPhase { RUNNING, INTERRUPTED, CANCELLING, PUBLISHING }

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
        val directory = directory(record.id)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Could not create the job directory")
        val temporary = File(directory, "$RECORD.tmp")
        FileOutputStream(temporary).use { output ->
            write(record).store(output, null)
            output.fd.sync()
        }
        Files.move(temporary.toPath(), File(directory, RECORD).toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        try {
            FileChannel.open(directory.toPath(), READ).use { it.force(true) }
        } catch (_: IOException) {
            // Some hosts cannot open a directory. Android can, and the record file itself is synced.
        }
    }

    @Synchronized
    fun load(id: String): DownloadRecord? = try {
        val file = File(directory(id), RECORD)
        if (!uuid.matches(id) || !file.isFile || file.length() > MAX_RECORD_BYTES) null
        else read(Properties().apply { file.inputStream().use(::load) })?.takeIf { it.id == id }
    } catch (_: Exception) {
        null
    }

    /** Every job directory, with its record or null when the record is missing or damaged. */
    @Synchronized
    fun entries(): List<Pair<String, DownloadRecord?>> =
        root.listFiles().orEmpty().filter { it.isDirectory }.map { it.name to load(it.name) }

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
        private const val VERSION = "1"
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
                (outputSha256 == null || hex.matches(outputSha256)) && (outputBytes ?: 1) > 0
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
        }

        private fun read(properties: Properties): DownloadRecord? {
            val used = mutableSetOf<String>()
            fun opt(key: String): String? = properties.getProperty(key)?.also { used += key }
            fun req(key: String): String = checkNotNull(opt(key))
            fun long(key: String): Long? = opt(key)?.let { check(digits.matches(it)); it.toLong() }
            fun bool(key: String): Boolean = when (req(key)) { "true" -> true; "false" -> false; else -> error("bool") }
            check(req("version") == VERSION)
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
            val record = DownloadRecord(
                id = req("id"),
                createdAtMillis = checkNotNull(long("created")),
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
            )
            // Strict: an unknown key means the record is not one this build wrote.
            check(properties.stringPropertyNames() == used && valid(record))
            return record
        }
    }
}

/**
 * The live record of one job. Every change is written before the caller continues. A user cancellation
 * is sticky: later updates cannot turn it back into a resumable job. After [discard], nothing is written.
 */
internal class JobHandle(private val journal: DownloadJournal, initial: DownloadRecord) {
    private var current = initial
    private var cancelling = initial.phase == JobPhase.CANCELLING
    private var discarded = false

    val id = initial.id

    @Synchronized
    fun record() = current

    @Synchronized
    fun update(change: (DownloadRecord) -> DownloadRecord) {
        if (discarded) throw IOException("Download record was discarded")
        val changed = change(current)
        val next = if (cancelling) changed.copy(phase = JobPhase.CANCELLING) else changed
        journal.save(next)
        current = next
    }

    /** Records the user's cancellation. Best effort: failing to write it must not delay the stop. */
    @Synchronized
    fun markCancelling() {
        if (discarded || cancelling) return
        cancelling = true
        try {
            journal.save(current.copy(phase = JobPhase.CANCELLING))
            current = current.copy(phase = JobPhase.CANCELLING)
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun isCancelling() = cancelling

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
    }

    fun state(uri: String, bytes: Long?, sha256: String?): State

    /** Removes the entry only while it is still pending. True when no pending entry remains. */
    fun removePending(uri: String): Boolean

    /**
     * Removes this app's pending entries named for [displayName] (or MediaStore's numbered variant of it)
     * created since [sinceSeconds]: a publication that died before its entry was recorded.
     */
    fun removeOrphans(displayName: String, sinceSeconds: Long): Boolean
}

internal sealed interface Recovered {
    /** The job's file had been committed. Nothing is published again. */
    data class Saved(val record: DownloadRecord, val uri: String, val displayName: String?, val verified: Boolean) : Recovered

    /** Kept for Resume or Discard. */
    data class Retained(val record: DownloadRecord) : Recovered
}

/**
 * Brings the journal to a consistent state after process death or reopening. Call only while no job runs.
 * Returns at most one retained job and any publication found committed.
 */
internal fun recoverDownloads(journal: DownloadJournal, check: PublicationCheck, nowMillis: Long): List<Recovered> {
    val found = mutableListOf<Recovered>()
    for ((id, loaded) in journal.entries()) {
        val record = loaded ?: run {
            journal.delete(id)
            null
        } ?: continue
        val expired = nowMillis - record.createdAtMillis !in 0..DownloadJournal.RETENTION_MILLIS
        if (expired || record.phase == JobPhase.CANCELLING) {
            discardDownload(journal, check, record)
            continue
        }
        var next = record
        val uri = record.pendingUri
        if (uri != null) {
            when (val state = check.state(uri, record.outputBytes, record.outputSha256)) {
                is PublicationCheck.State.Committed -> {
                    journal.delete(id)
                    found += Recovered.Saved(record, uri, state.displayName, state.verified)
                    continue
                }
                PublicationCheck.State.Pending ->
                    if (check.removePending(uri)) next = next.withoutPublication()
                PublicationCheck.State.Missing -> next = next.withoutPublication()
            }
        } else if (record.publishStartedAtSeconds != null) {
            if (check.removeOrphans(record.displayName, record.publishStartedAtSeconds)) next = next.withoutPublication()
        }
        if (next.phase != JobPhase.INTERRUPTED) {
            next = next.copy(phase = JobPhase.INTERRUPTED, reason = next.reason ?: "PROCESS_STOPPED")
        }
        try {
            if (next != record) journal.save(next)
            found += Recovered.Retained(next)
        } catch (_: IOException) {
            // Keep the existing record for the next attempt rather than losing the user's data.
            found += Recovered.Retained(record)
        }
    }
    // One retained job at a time: keep the newest, discard older ones.
    val retained = found.filterIsInstance<Recovered.Retained>().sortedByDescending { it.record.createdAtMillis }
    retained.drop(1).forEach {
        discardDownload(journal, check, it.record)
        found -= it
    }
    return found
}

/** Removes a job and any pending entry it recorded. Committed entries are never touched. */
internal fun discardDownload(journal: DownloadJournal, check: PublicationCheck, record: DownloadRecord): Boolean {
    val uri = record.pendingUri
    val publication = when {
        uri != null -> check.state(uri, record.outputBytes, record.outputSha256) !is PublicationCheck.State.Pending ||
            check.removePending(uri)
        record.publishStartedAtSeconds != null -> check.removeOrphans(record.displayName, record.publishStartedAtSeconds)
        else -> true
    }
    return journal.delete(record.id) && publication
}
