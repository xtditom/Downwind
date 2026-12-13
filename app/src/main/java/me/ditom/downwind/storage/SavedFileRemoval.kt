package me.ditom.downwind.storage

import android.content.ContentResolver
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest
import android.content.ContentUris
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.app.RecoverableSecurityException
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns.DISPLAY_NAME
import android.provider.MediaStore.MediaColumns.RELATIVE_PATH
import android.system.ErrnoException
import android.system.Os
import androidx.core.net.toUri

/** The row MediaStore holds for a saved file. [trashed] is Android's bin (Android 11 and later). */
internal data class FoundFile(val displayName: String?, val folder: String?, val trashed: Boolean = false)

/**
 * What History recorded about a saved file. [bytes] is null when the recorded size cannot be relied on (an entry that
 * recovery could not verify), and the size is then not compared. [sha256] is the content the app published; without it
 * the file is never deleted.
 */
internal data class SavedFile(
    val uri: String, val displayName: String, val folder: String, val bytes: Long?, val sha256: String?,
)

/**
 * What a look-up can establish. [NotVisible] means the query returned no row for this app. Under scoped storage that
 * is true both when the file is gone and when it is no longer the app's to see (after a reinstall, for instance), so it
 * is never proof of absence. [Unreachable] means MediaStore gave no answer at all.
 */
internal sealed interface Finding {
    data class Present(val file: FoundFile) : Finding
    data object NotVisible : Finding
    data object Unreachable : Finding
}

/** What the removal needs from MediaStore, so the rules can be tested without a device. [C] is the user's consent request. */
internal interface SavedFiles<C> {
    /** Throws [SecurityException] when Android refuses even the look-up. */
    fun find(uri: String): Finding

    /**
     * The size of the file itself, read by opening it; null when it cannot be opened. The row's own size column is not
     * used: it keeps the old value after another app writes over the file.
     */
    fun openedSize(uri: String): Long?

    /**
     * The SHA-256 (lowercase hex) of the whole file, read now; null when it cannot be read or when it changed while it
     * was being read. Slow for large files: not for drawing a list, and not on the main thread.
     */
    fun sha256(uri: String): String?

    /** Rows removed. Throws [SecurityException] when this app may not remove the file without the user. */
    fun delete(uri: String): Int

    /** The request that lets the user allow removing the file, or null when Android offers none. */
    fun consentFor(uri: String, denied: SecurityException): C?
}

/** What happened, in the terms the user can be told. Only [Removed] and [AlreadyGone] state that the file is not there. */
internal sealed interface Removal<out C> {
    /** The delete removed the item, or Android's approved request did and the item is no longer visible. */
    data object Removed : Removal<Nothing>
    /** The item was seen by this call and was gone when the delete ran: absence established. */
    data object AlreadyGone : Removal<Nothing>
    /** No row is visible to the app. The file may be gone or may no longer be the app's to see; nothing was deleted. */
    data object NotVisible : Removal<Nothing>
    /**
     * The file under that identity is not as it was saved: its name, folder, size or content differ, because it was
     * renamed, moved, replaced or rewritten. Nothing was touched.
     */
    data object NotSavedFile : Removal<Nothing>
    /** History holds no content fingerprint for the file, so it cannot be shown to be the saved one. */
    data object NoFingerprint : Removal<Nothing>
    /** The content could not be read, or changed while it was being read. Nothing was touched. */
    data object Unverified : Removal<Nothing>
    /** Android refused and offers no way for the user to allow it. */
    data object Denied : Removal<Nothing>
    /** MediaStore did not answer. */
    data object AccessUnavailable : Removal<Nothing>
    /** An error while looking up or deleting. */
    data object Failed : Removal<Nothing>
    class NeedsConsent<C>(val consent: C) : Removal<C>
}

/** What happens to the History entry after a delete attempt. */
internal enum class HistoryChange { REMOVE_ENTRY, MARK_DELETED, KEEP_AS_IS }

/**
 * Only a confirmed in-app deletion ([Removal.Removed]) changes the entry: it is removed, or, if the user asked to keep it
 * for redownload, marked deleted. [Removal.AlreadyGone] (someone else removed it first), not visible, denied, cancelled,
 * unavailable, failed and not-the-saved-file all leave the entry as it is, so an uncertain outcome never loses a record.
 */
internal fun historyAfter(result: Removal<*>, keepForRedownload: Boolean) = when (result) {
    Removal.Removed -> if (keepForRedownload) HistoryChange.MARK_DELETED else HistoryChange.REMOVE_ENTRY
    else -> HistoryChange.KEEP_AS_IS
}

/** How a saved file looks now, for the History card and for Open and Share. */
internal enum class FileState {
    /** It opens and still has the saved name, folder and size. */
    AVAILABLE,
    /** Something opens under the saved identity, but it was renamed, moved, replaced or rewritten. */
    CHANGED,
    /** It cannot be seen or opened, or it is in Android's bin. Never proof that it was deleted. */
    UNAVAILABLE,
    /** MediaStore gave no answer, so nothing new is known. */
    UNKNOWN,
}

private fun SavedFile.stillMatches(found: FoundFile, size: Long) =
    found.displayName == displayName && found.folder == folder && (bytes == null || size == bytes)

internal fun savedFileState(files: SavedFiles<*>, saved: SavedFile): FileState = try {
    when (val finding = files.find(saved.uri)) {
        Finding.NotVisible -> FileState.UNAVAILABLE
        Finding.Unreachable -> FileState.UNKNOWN
        is Finding.Present -> {
            val size = if (finding.file.trashed) null else files.openedSize(saved.uri)
            when {
                size == null -> FileState.UNAVAILABLE
                saved.stillMatches(finding.file, size) -> FileState.AVAILABLE
                else -> FileState.CHANGED
            }
        }
    }
} catch (_: SecurityException) {
    FileState.UNAVAILABLE
} catch (_: RuntimeException) {
    FileState.UNKNOWN
}

/** Why the file under [saved]'s identity may not be removed now, or null when it is still as it was saved. */
private fun <C> objection(files: SavedFiles<C>, saved: SavedFile): Removal<Nothing>? {
    val found = when (val finding = files.find(saved.uri)) {
        is Finding.Present -> finding.file
        Finding.NotVisible -> return Removal.NotVisible
        Finding.Unreachable -> return Removal.AccessUnavailable
    }
    val size = files.openedSize(saved.uri) ?: return Removal.NotVisible
    return if (saved.stillMatches(found, size)) null else Removal.NotSavedFile
}

/**
 * Removes one saved file from the device, by the MediaStore identity History recorded. Before anything is deleted the
 * row must be visible and the file must open and still have the saved name, folder and size, and its content must have
 * the SHA-256 of what the app published: a file renamed over the saved one takes over its identity on Android, and may
 * have the same name and size. Only that single item is addressed; no folder, query or broad permission is involved. A
 * file that cannot be seen or opened is never reported as deleted or as gone. Reads the whole file: not for the main
 * thread.
 */
internal fun <C> removeSavedFile(files: SavedFiles<C>, saved: SavedFile): Removal<C> {
    val uri = saved.uri
    try {
        objection(files, saved)?.let { return it }
        val expected = saved.sha256 ?: return Removal.NoFingerprint
        val actual = files.sha256(uri) ?: return Removal.Unverified
        if (actual != expected) return Removal.NotSavedFile
        // Reading took time: another app may have renamed or moved the file meanwhile.
        objection(files, saved)?.let { return it }
    } catch (_: SecurityException) {
        return Removal.Denied
    } catch (_: RuntimeException) {
        return Removal.Failed
    }
    return try {
        if (files.delete(uri) > 0) Removal.Removed else afterEmptyDelete(files, uri)
    } catch (denied: SecurityException) {
        files.consentFor(uri, denied)?.let { Removal.NeedsConsent(it) } ?: Removal.Denied
    } catch (_: RuntimeException) {
        Removal.Failed
    }
}

/** The row was seen a moment ago and the delete removed nothing: gone only if it is now seen to be gone. */
private fun <C> afterEmptyDelete(files: SavedFiles<C>, uri: String): Removal<Nothing> = try {
    when (files.find(uri)) {
        Finding.NotVisible -> Removal.AlreadyGone
        is Finding.Present -> Removal.Failed
        Finding.Unreachable -> Removal.AccessUnavailable
    }
} catch (_: SecurityException) {
    Removal.Denied
} catch (_: RuntimeException) {
    Removal.Failed
}

/** The answer after the user approved Android's delete request: the item must no longer be visible. */
internal fun <C> afterConsent(files: SavedFiles<C>, uri: String): Removal<Nothing> = try {
    when (files.find(uri)) {
        Finding.NotVisible -> Removal.Removed
        is Finding.Present -> Removal.Failed
        Finding.Unreachable -> Removal.AccessUnavailable
    }
} catch (_: SecurityException) {
    Removal.Denied
} catch (_: RuntimeException) {
    Removal.Failed
}

/** [SavedFiles] over the real MediaStore. Android 11 and later ask through a delete request, Android 10 through the exception. */
internal class MediaStoreSavedFiles(private val resolver: ContentResolver) : SavedFiles<IntentSender> {
    private val downloads = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** Only single entries of the Downloads collection are accepted. */
    private fun item(uri: String): Uri {
        val parsed = uri.toUri()
        val id = ContentUris.parseId(parsed)
        require(id > 0)
        return ContentUris.withAppendedId(downloads, id).also { require(it == parsed) }
    }

    override fun find(uri: String): Finding {
        // Android 11 added the bin; a single item is returned even while it is in it, so the column has to be read.
        val trash = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val columns = listOfNotNull(DISPLAY_NAME, RELATIVE_PATH, MediaStore.MediaColumns.IS_TRASHED.takeIf { trash })
        val cursor = resolver.query(item(uri), columns.toTypedArray(), null, null, null) ?: return Finding.Unreachable
        return cursor.use {
            if (!it.moveToFirst()) Finding.NotVisible
            else Finding.Present(FoundFile(it.getString(0), it.getString(1), trash && it.getInt(2) == 1))
        }
    }

    override fun openedSize(uri: String): Long? = try {
        resolver.openFileDescriptor(item(uri), "r")?.use { it.statSize.takeIf { size -> size >= 0 } }
    } catch (_: FileNotFoundException) {
        null
    }

    override fun sha256(uri: String): String? = try {
        resolver.openFileDescriptor(item(uri), "r")?.use { held ->
            val before = stamp(held)
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            // Not closed here: the descriptor belongs to [held].
            val input = FileInputStream(held.fileDescriptor)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
            // Opened again: a file written to, or replaced by another, while it was read does not pass.
            val now = resolver.openFileDescriptor(item(uri), "r")?.use(::stamp)
            digest.digest().joinToString("") { "%02x".format(it) }.takeIf { stamp(held) == before && now == before }
        }
    } catch (_: IOException) {
        null
    } catch (_: ErrnoException) {
        null
    }

    /**
     * Which file this is and when its content last changed. The status-change time is left out: Android's media storage
     * moves it on its own shortly after a file is published or renamed, which would refuse an untouched file.
     */
    private fun stamp(file: ParcelFileDescriptor): List<Any> = Os.fstat(file.fileDescriptor).let {
        listOf(it.st_dev, it.st_ino, it.st_size, it.st_mtim)
    }

    override fun delete(uri: String): Int = resolver.delete(item(uri), null, null)

    override fun consentFor(uri: String, denied: SecurityException): IntentSender? = runCatching {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> MediaStore.createDeleteRequest(resolver, listOf(item(uri))).intentSender
            denied is RecoverableSecurityException -> denied.userAction.actionIntent.intentSender
            else -> null
        }
    }.getOrNull()
}
