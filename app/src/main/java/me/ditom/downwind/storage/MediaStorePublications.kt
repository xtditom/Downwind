package me.ditom.downwind.storage

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import androidx.core.net.toUri
import android.os.Build
import android.os.Bundle
import android.provider.BaseColumns._ID
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns.DATE_ADDED
import android.provider.MediaStore.MediaColumns.DISPLAY_NAME
import android.provider.MediaStore.MediaColumns.IS_PENDING
import android.provider.MediaStore.MediaColumns.MIME_TYPE
import android.provider.MediaStore.MediaColumns.OWNER_PACKAGE_NAME
import android.provider.MediaStore.MediaColumns.RELATIVE_PATH
import android.provider.MediaStore.MediaColumns.SIZE
import java.security.MessageDigest
import me.ditom.downwind.download.PublicationCheck

/**
 * Recovery access to Downwind's own publications. It reads or removes only the entry a job recorded, or
 * a pending entry that this app created in [MediaPublisher.DESTINATION] under that job's exact name after the
 * job's recorded start. Committed entries are never removed: every delete requires IS_PENDING = 1.
 */
internal class MediaStorePublications(
    private val resolver: ContentResolver,
    private val ownPackage: String,
) : PublicationCheck {
    private val downloads = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    override fun state(uri: String, bytes: Long?, sha256: String?): PublicationCheck.State {
        val item = ownItem(uri) ?: return PublicationCheck.State.Missing
        val cursor = resolver.query(item, arrayOf(IS_PENDING, SIZE, DISPLAY_NAME, MIME_TYPE, RELATIVE_PATH), null, null, null)
            ?: return PublicationCheck.State.Unknown
        val row = cursor.use {
            if (it.moveToFirst()) Row(it.getInt(0) == 1, it.getLong(1), it.getString(2), it.getString(3), it.getString(4)) else null
        } ?: return PublicationCheck.State.Missing
        if (row.path != MediaPublisher.DESTINATION) return PublicationCheck.State.Missing
        if (row.pending) return PublicationCheck.State.Pending
        val verified = bytes != null && sha256 != null && row.size == bytes && runCatching {
            resolver.openInputStream(item)?.use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > bytes) return@use null
                    digest.update(buffer, 0, count)
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            } == sha256
        }.getOrDefault(false)
        return PublicationCheck.State.Committed(row.name, row.mime, verified)
    }

    override fun removePending(uri: String): Boolean {
        val item = ownItem(uri) ?: return true
        runCatching { resolver.delete(item, "$IS_PENDING = ?", arrayOf("1")) }
        return runCatching {
            resolver.query(item, arrayOf(IS_PENDING), null, null, null)?.use { !it.moveToFirst() || it.getInt(0) == 0 }
        }.getOrNull() == true
    }

    override fun removeOrphans(displayName: String, sinceSeconds: Long): Boolean {
        val name = PublicationName.parse(displayName)?.displayName ?: return false
        val stem = Regex.escape(name.substringBeforeLast('.'))
        val extension = Regex.escape(name.substringAfterLast('.'))
        // MediaStore may number a colliding name, for example "name (1).mp4".
        val ownName = Regex("$stem( \\([0-9]{1,4}\\))?\\.$extension")
        val selection = "$IS_PENDING = 1 AND $RELATIVE_PATH = ? AND $OWNER_PACKAGE_NAME = ? AND $DATE_ADDED >= ?"
        val arguments = arrayOf(MediaPublisher.DESTINATION, ownPackage, (sinceSeconds - CLOCK_SLACK_SECONDS).toString())
        val rows = runCatching { queryPending(selection, arguments) }.getOrNull() ?: return false
        var complete = true
        for ((id, rowName) in rows) {
            if (!ownName.matches(rowName)) continue
            if (!removePending(ContentUris.withAppendedId(downloads, id).toString())) complete = false
        }
        return complete
    }

    private fun queryPending(selection: String, arguments: Array<String>): List<Pair<Long, String>>? {
        val projection = arrayOf(_ID, DISPLAY_NAME)
        val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            resolver.query(downloads, projection, Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arguments)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            }, null)
        } else {
            @Suppress("DEPRECATION")
            resolver.query(MediaStore.setIncludePending(downloads), projection, selection, arguments, null)
        }
        return cursor?.use {
            buildList { while (it.moveToNext()) if (!it.isNull(1)) add(it.getLong(0) to it.getString(1)) }
        }
    }

    /** Only single entries of the Downloads collection are accepted. */
    private fun ownItem(uri: String): Uri? {
        val parsed = runCatching { uri.toUri() }.getOrNull() ?: return null
        val id = runCatching { ContentUris.parseId(parsed) }.getOrNull() ?: return null
        return ContentUris.withAppendedId(downloads, id).takeIf { it == parsed && id > 0 }
    }

    private data class Row(val pending: Boolean, val size: Long, val name: String?, val mime: String?, val path: String?)

    private companion object {
        const val CLOCK_SLACK_SECONDS = 5L
    }
}
