package me.ditom.downwind.storage

import android.content.ContentResolver
import android.content.ContentUris
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.app.RecoverableSecurityException
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns.DISPLAY_NAME
import android.provider.MediaStore.MediaColumns.RELATIVE_PATH
import androidx.core.net.toUri

/** The row MediaStore holds for a saved file. */
internal data class FoundFile(val displayName: String?, val folder: String?)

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
    /** The row under that identity is not the file that was saved: it was renamed, moved or replaced. Nothing was touched. */
    data object NotSavedFile : Removal<Nothing>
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

/**
 * Removes one saved file from the device, by the MediaStore identity History recorded. Before anything is deleted the
 * row must be visible and still carry the saved name in Downwind's folder, so a changed or reused identity is never
 * removed. Only that single item is addressed; no folder, query or broad permission is involved. A file that cannot be
 * seen is never reported as deleted or as gone.
 */
internal fun <C> removeSavedFile(files: SavedFiles<C>, uri: String, displayName: String, folder: String): Removal<C> {
    val found = try {
        when (val finding = files.find(uri)) {
            is Finding.Present -> finding.file
            Finding.NotVisible -> return Removal.NotVisible
            Finding.Unreachable -> return Removal.AccessUnavailable
        }
    } catch (_: SecurityException) {
        return Removal.Denied
    } catch (_: RuntimeException) {
        return Removal.Failed
    }
    if (found.displayName != displayName || found.folder != folder) return Removal.NotSavedFile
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
        val cursor = resolver.query(item(uri), arrayOf(DISPLAY_NAME, RELATIVE_PATH), null, null, null) ?: return Finding.Unreachable
        return cursor.use { if (it.moveToFirst()) Finding.Present(FoundFile(it.getString(0), it.getString(1))) else Finding.NotVisible }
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
