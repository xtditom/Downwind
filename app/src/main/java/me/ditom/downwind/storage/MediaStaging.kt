package me.ditom.downwind.storage

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import me.ditom.downwind.transfer.MediaInspection

/**
 * Owns one job directory. Closing a staged artifact removes only that directory. A borrowed directory
 * belongs to someone else, such as a retained download, and closing it leaves it in place.
 */
internal class MediaStaging private constructor(private val directory: File, private val owned: Boolean) : Closeable {
    fun file(name: String) = File(directory, name)

    fun discard(): Boolean = !owned || try {
        directory.deleteRecursively()
    } catch (_: SecurityException) {
        false
    }

    override fun close() {
        if (!discard()) throw IOException("Could not remove private media staging")
    }

    companion object {
        fun create(privateCache: File, prefix: String) =
            MediaStaging(Files.createTempDirectory(privateCache.toPath(), prefix).toFile(), owned = true)

        fun borrow(directory: File) = MediaStaging(directory, owned = false)
    }
}

/** Keep the file open and unchanged while another operation reads or publishes it. */
internal open class StagedMedia(
    val file: File,
    val media: MediaInspection,
    private val staging: MediaStaging,
) : Closeable {
    override fun close() = staging.close()
}
