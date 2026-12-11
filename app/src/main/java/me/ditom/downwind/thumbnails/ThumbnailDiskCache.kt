package me.ditom.downwind.thumbnails

import java.io.File
import java.io.IOException

/**
 * Compressed thumbnails in the app's cache directory, at most [maxBytes], least recently used removed first. It is a
 * cache, not data: the system may clear it and nothing depends on it. Keys are checked before they become file names.
 */
internal class ThumbnailDiskCache(private val dir: File, private val maxBytes: Long = DEFAULT_MAX_BYTES) {
    @Synchronized
    fun read(key: String): ByteArray? {
        val file = fileFor(key) ?: return null
        if (!file.isFile) return null
        return try {
            file.readBytes().also { file.setLastModified(System.currentTimeMillis()) }
        } catch (_: IOException) {
            null
        }
    }

    @Synchronized
    fun write(key: String, bytes: ByteArray) {
        val file = fileFor(key) ?: return
        if (bytes.size > ThumbnailPolicy.MAX_BYTES) return
        try {
            dir.mkdirs()
            // Written beside the target and renamed, so a half-written file is never read.
            val partial = File(dir, "$key.part")
            partial.writeBytes(bytes)
            if (!partial.renameTo(file)) partial.delete()
            trim()
        } catch (_: IOException) {
            // A full or unwritable cache just means no caching.
        }
    }

    @Synchronized
    fun delete(key: String) {
        fileFor(key)?.delete()
    }

    @Synchronized
    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    @Synchronized
    fun sizeBytes() = images().sumOf { it.length() }

    private fun trim() {
        val files = images().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= maxBytes) break
            total -= file.length()
            file.delete()
        }
    }

    private fun images() = dir.listFiles { f -> f.isFile && f.name.endsWith(EXTENSION) }?.toList().orEmpty()

    private fun fileFor(key: String) = if (ThumbnailPolicy.validKey(key)) File(dir, key + EXTENSION) else null

    companion object {
        const val DEFAULT_MAX_BYTES = 10L * 1024 * 1024
        private const val EXTENSION = ".img"
    }
}
