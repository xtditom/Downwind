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

/** Replaces [file] so that a reader sees either the previous content or all of [properties]. */
internal fun writeAtomically(file: File, properties: Properties) {
    val directory = checkNotNull(file.parentFile)
    if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Could not create the record directory")
    val temporary = File(directory, "${file.name}.tmp")
    FileOutputStream(temporary).use { output ->
        properties.store(output, null)
        output.fd.sync()
    }
    Files.move(temporary.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    try {
        FileChannel.open(directory.toPath(), READ).use { it.force(true) }
    } catch (_: IOException) {
        // Some hosts cannot open a directory. Android can, and the record file itself is synced.
    }
}

/** The file's properties, or null when it is missing, oversized or unreadable. */
internal fun readProperties(file: File, limit: Int): Properties? = try {
    if (!file.isFile || file.length() > limit) null
    else Properties().apply { file.inputStream().use(::load) }
} catch (_: Exception) {
    null
}
