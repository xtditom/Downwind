package me.ditom.downwind.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.CancellationSignal
import android.os.Environment
import android.os.OperationCanceledException
import android.provider.BaseColumns._ID
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns.DISPLAY_NAME
import android.provider.MediaStore.MediaColumns.IS_PENDING
import android.provider.MediaStore.MediaColumns.MIME_TYPE
import android.provider.MediaStore.MediaColumns.RELATIVE_PATH
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal enum class PublicationFailure {
    INVALID_NAME, INVALID_SOURCE, CREATE_FAILED, COPY_FAILED, VERIFICATION_FAILED, COMMIT_FAILED, CANCELLED, DEADLINE,
}

internal sealed interface PublicationResult {
    data class Published(val uri: Uri, val displayName: String, val mimeType: String, val bytes: Long) : PublicationResult

    // The file is committed. A failed metadata read must not trigger another publication.
    data class CommittedMetadataUnavailable(val uri: Uri, val bytes: Long) : PublicationResult

    // A non-null URI means the provider did not confirm removal of the new entry.
    data class Failure(val reason: PublicationFailure, val cleanupUnconfirmed: Uri? = null) : PublicationResult
}

/**
 * Lets a retained job record each publication step before the next one starts, so recovery after process
 * death can find this job's own entry. A listener that throws aborts the publication and its pending entry.
 */
internal interface PublicationListener {
    /** Before the pending entry is created. */
    fun starting() {}

    /** The pending entry exists. Nothing has been copied yet. */
    fun pending(uri: Uri) {}

    /** The pending copy matched the source. [sha256] and [bytes] identify what is about to be committed. */
    fun verified(sha256: ByteArray, bytes: Long) {}

    companion object {
        val NONE = object : PublicationListener {}
    }
}

internal class MediaPublisher(
    private val resolver: ContentResolver,
    private val openOutput: (Uri) -> OutputStream? = { resolver.openOutputStream(it, "wt") },
) {
    private val downloads = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** Run off the UI thread. The caller keeps the staged source open and unchanged until this call returns. */
    fun publish(
        source: StagedMedia,
        requestedName: String,
        cancellation: CancellationSignal = CancellationSignal(),
        deadlineExpired: () -> Boolean = { false },
        listener: PublicationListener = PublicationListener.NONE,
        onProgress: (Long) -> Unit = {},
    ): PublicationResult {
        val name = PublicationName.parse(requestedName) ?: return PublicationResult.Failure(PublicationFailure.INVALID_NAME)
        val bytes = source.media.bytes
        var pending: Uri? = null
        var commitStarted = false
        var failure = PublicationFailure.INVALID_SOURCE
        fun checkpoint() {
            cancellation.throwIfCanceled()
            if (deadlineExpired()) throw PublicationDeadline()
        }
        try {
            checkpoint()
            if (bytes <= 0 || !source.file.isFile || source.file.length() != bytes) {
                return PublicationResult.Failure(failure)
            }

            failure = PublicationFailure.CREATE_FAILED
            listener.starting()
            // MediaStore assigns a unique on-disk name when inserting a new row.
            val uri = resolver.insert(downloads, ContentValues().apply {
                put(DISPLAY_NAME, name.displayName)
                put(MIME_TYPE, name.mimeType)
                put(RELATIVE_PATH, DESTINATION)
                put(IS_PENDING, 1)
            }) ?: return PublicationResult.Failure(failure)
            pending = uri
            val entry = readEntry(uri) ?: throw IOException("Missing pending entry")
            if (!entry.pending || entry.path != DESTINATION || entry.mimeType != name.mimeType ||
                entry.displayName.isBlank()
            ) throw IOException("Unexpected pending entry metadata")
            listener.pending(uri)

            failure = PublicationFailure.COPY_FAILED
            checkpoint()
            val original = source.file.inputStream().use { input ->
                val output = openOutput(uri) ?: throw IOException("Provider did not open the pending file")
                output.use { fingerprint(input, bytes, ::checkpoint, it, onProgress) }
            }

            failure = PublicationFailure.VERIFICATION_FAILED
            checkpoint()
            val copy = resolver.openInputStream(uri)?.use { fingerprint(it, bytes, ::checkpoint) }
            if (copy == null || !MessageDigest.isEqual(original, copy)) throw IOException("Pending file differs from source")
            listener.verified(original, bytes)

            failure = PublicationFailure.COMMIT_FAILED
            checkpoint()
            // Once this update begins, neither cancellation nor deadline expiry rolls it back.
            commitStarted = true
            val publishedValues = ContentValues().apply { put(IS_PENDING, 0) }
            if (resolver.update(uri, publishedValues, "$IS_PENDING = ?", arrayOf("1")) == 1) {
                return readPublished(uri, bytes) ?: PublicationResult.CommittedMetadataUnavailable(uri, bytes)
            }
        } catch (_: OperationCanceledException) {
            failure = PublicationFailure.CANCELLED
        } catch (_: PublicationDeadline) {
            failure = PublicationFailure.DEADLINE
        } catch (_: Exception) {
            // Preserve the failed stage and run the same pending-row cleanup for I/O and provider failures.
        }

        if (commitStarted && pending != null) {
            readPublished(pending, bytes)?.let { return it }
        }
        return PublicationResult.Failure(failure, pending?.takeUnless(::removePending))
    }

    private fun fingerprint(
        input: InputStream,
        expectedBytes: Long,
        checkpoint: () -> Unit,
        output: OutputStream? = null,
        onProgress: (Long) -> Unit = {},
    ): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        // Progress is reported once per buffer, so the buffer grows with the file.
        val buffer = ByteArray((expectedBytes / 256).coerceIn(8L * 1024, 256L * 1024).toInt())
        var bytes = 0L
        while (true) {
            checkpoint()
            val count = input.read(buffer)
            if (count == -1) break
            if (count > expectedBytes - bytes) throw IOException("File exceeds expected byte count")
            checkpoint()
            output?.write(buffer, 0, count)
            digest.update(buffer, 0, count)
            bytes += count
            onProgress(bytes)
        }
        if (bytes != expectedBytes) throw IOException("File is shorter than expected")
        return digest.digest()
    }

    private class PublicationDeadline : Exception()

    private data class Entry(val displayName: String, val mimeType: String, val path: String, val pending: Boolean)

    private fun readPublished(uri: Uri, bytes: Long): PublicationResult.Published? = runCatching {
        readEntry(uri)?.takeIf { !it.pending }?.let {
            PublicationResult.Published(uri, it.displayName, it.mimeType, bytes)
        }
    }.getOrNull()

    private fun readEntry(uri: Uri): Entry? = resolver.query(
        uri, arrayOf(DISPLAY_NAME, MIME_TYPE, RELATIVE_PATH, IS_PENDING), null, null, null,
    )?.use { cursor ->
        if (!cursor.moveToFirst() || cursor.isNull(0) || cursor.isNull(1) || cursor.isNull(2) || cursor.isNull(3)) null
        else Entry(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getInt(3) == 1)
    }

    private fun removePending(uri: Uri): Boolean {
        if (runCatching { resolver.delete(uri, "$IS_PENDING = ?", arrayOf("1")) }.getOrNull() == 1) return true
        return runCatching {
            resolver.query(uri, arrayOf(_ID), null, null, null)?.use { !it.moveToFirst() } == true
        }.getOrDefault(false)
    }

    companion object {
        /** Where downloads are saved, as the app names it to people. Text that names the folder takes it from here. */
        val FOLDER = "${Environment.DIRECTORY_DOWNLOADS}/Downwind"
        /** The same folder as MediaStore records it. */
        val DESTINATION = "$FOLDER/"
    }
}
