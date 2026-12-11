package me.ditom.downwind.engine

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** A null [file] is the engine bundled in the APK. */
internal data class InstalledEngine(val version: String, val file: File?) {
    val bundled get() = file == null
}

internal enum class EngineRejection { SIGNATURE, DIGEST, CONTENTS, VERSION, NOT_NEWER }

internal object EngineVersion {
    private val pattern = Regex("[0-9]{4}\\.[0-9]{2}\\.[0-9]{2}(\\.[0-9]{1,9})?")

    fun isValid(version: String) = pattern.matches(version)

    fun isNewer(candidate: String, current: String): Boolean {
        val left = candidate.split('.').map(String::toLong)
        val right = current.split('.').map(String::toLong)
        for (index in 0 until maxOf(left.size, right.size)) {
            val difference = left.getOrElse(index) { 0 }.compareTo(right.getOrElse(index) { 0 })
            if (difference != 0) return difference > 0
        }
        return false
    }
}

/**
 * Downloaded yt-dlp releases, kept in private storage next to the signed checksum list that vouches
 * for each one. The signature and digest are checked again on every use, so a damaged or altered
 * file falls back to the previous release and then to the bundled engine.
 */
internal class EngineStore(
    private val root: File,
    private val bundledVersion: String,
    private val signature: ReleaseSignature,
) {
    private val pointer = File(root, "current")

    fun active(): InstalledEngine =
        installed().firstNotNullOfOrNull(::load) ?: InstalledEngine(bundledVersion, null)

    /** A new private directory for one download. Earlier abandoned directories are removed. */
    fun newStaging(): File {
        root.mkdirs()
        root.listFiles().orEmpty().filter { it.name.startsWith(STAGING) }.forEach { it.deleteRecursively() }
        return Files.createTempDirectory(root.toPath(), STAGING).toFile()
    }

    /** Authenticity first. Contents are read only from a file that the signed list names. */
    fun inspect(directory: File, version: String): EngineRejection? {
        val sums = read(File(directory, SUMS), MAX_SUMS) ?: return EngineRejection.SIGNATURE
        val signed = read(File(directory, SIGNATURE), MAX_SIGNATURE) ?: return EngineRejection.SIGNATURE
        if (!signature.verify(sums, signed)) return EngineRejection.SIGNATURE
        val engine = read(File(directory, ENGINE), MAX_ENGINE) ?: return EngineRejection.DIGEST
        if (listedDigest(sums) != MessageDigest.getInstance("SHA-256").digest(engine).toHexString()) {
            return EngineRejection.DIGEST
        }
        val found = releaseVersion(engine) ?: return EngineRejection.CONTENTS
        // The signature does not cover the release tag, so the signed contents have to match it.
        if (found != version) return EngineRejection.VERSION
        if (!EngineVersion.isNewer(version, bundledVersion)) return EngineRejection.NOT_NEWER
        return null
    }

    /** Call only after the compatibility check. Returns null if the release no longer verifies. */
    fun activate(staging: File, version: String): InstalledEngine? {
        val previous = active()
        if (!EngineVersion.isValid(version) || !EngineVersion.isNewer(version, previous.version) ||
            inspect(staging, version) != null
        ) return null
        root.mkdirs()
        val target = File(root, version)
        target.deleteRecursively()
        Files.move(staging.toPath(), target.toPath(), ATOMIC_MOVE)
        write(listOfNotNull(version, previous.version.takeUnless { previous.bundled }))
        return InstalledEngine(version, File(target, ENGINE))
    }

    /** Drops the active download in favour of the one before it, or the bundled engine. */
    fun rollback(): InstalledEngine {
        val current = active()
        if (!current.bundled) write(installed().filter { it != current.version })
        return active()
    }

    /** The engine that [rollback] would activate. */
    fun previous(): InstalledEngine {
        val current = active()
        return installed().filter { it != current.version }.firstNotNullOfOrNull(::load)
            ?: InstalledEngine(bundledVersion, null)
    }

    /** The runtime on which a downloaded engine last passed its compatibility check, or null. */
    fun checkedRuntime(engine: InstalledEngine): String? =
        engine.file?.let { read(File(it.parentFile, CHECKED), MAX_POINTER)?.decodeToString() }

    /** Not fatal when it cannot be written: the engine is only checked again. */
    fun markChecked(engine: InstalledEngine, runtime: String) {
        val file = engine.file ?: return
        try {
            File(file.parentFile, CHECKED).writeText(runtime)
        } catch (_: IOException) {
            // The next listing repeats the check.
        }
    }

    private fun installed(): List<String> = read(pointer, MAX_POINTER)?.decodeToString()?.lines()
        ?.filter(EngineVersion::isValid)?.take(2).orEmpty()

    private fun load(version: String): InstalledEngine? {
        val directory = File(root, version)
        return if (inspect(directory, version) == null) InstalledEngine(version, File(directory, ENGINE)) else null
    }

    private fun write(versions: List<String>) {
        root.mkdirs()
        val next = File(root, "current.tmp")
        next.outputStream().use {
            it.write(versions.joinToString("\n").encodeToByteArray())
            it.fd.sync()
        }
        Files.move(next.toPath(), pointer.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        root.listFiles().orEmpty().filter { it.isDirectory && it.name !in versions && EngineVersion.isValid(it.name) }
            .forEach { it.deleteRecursively() }
    }

    companion object {
        const val SUMS = "SHA2-256SUMS"
        const val SIGNATURE = "SHA2-256SUMS.sig"
        const val ENGINE = "yt-dlp"
        const val MAX_SUMS = 64 * 1024
        const val MAX_SIGNATURE = 4 * 1024
        const val MAX_ENGINE = 16 * 1024 * 1024
        private const val MAX_POINTER = 128
        private const val STAGING = "staging-"
        private const val CHECKED = "checked"
        private val sumLine = Regex("([0-9a-f]{64})  (\\S+)")
        private val versionLine = Regex("(?m)^__version__ = '([0-9.]+)'$")
        private val solvers = setOf("yt_dlp_ejs/yt/solver/core.min.js", "yt_dlp_ejs/yt/solver/lib.min.js")

        private fun listedDigest(sums: ByteArray): String? = sums.decodeToString().lines()
            .mapNotNull { sumLine.matchEntire(it)?.destructured }
            .filter { (_, name) -> name == ENGINE }
            .singleOrNull()?.component1()

        private fun read(file: File, limit: Int): ByteArray? = try {
            if (!file.isFile || file.length() > limit) null else file.readBytes()
        } catch (_: IOException) {
            null
        }

        /** The release zip starts with an interpreter line, so find the first archive member. */
        private fun releaseVersion(engine: ByteArray): String? {
            val start = (0..minOf(engine.size - 4, 256)).firstOrNull {
                engine[it] == 'P'.code.toByte() && engine[it + 1] == 'K'.code.toByte() &&
                    engine[it + 2] == 3.toByte() && engine[it + 3] == 4.toByte()
            } ?: return null
            return zipVersion(ByteArrayInputStream(engine, start, engine.size - start), solvers)
        }

        /** Also reads the version of the bundled package archive. */
        fun zipVersion(input: InputStream, required: Set<String> = emptySet()): String? = try {
            ZipInputStream(input).use { archive ->
                var version: String? = null
                val missing = required.toMutableSet()
                while (version == null || missing.isNotEmpty()) {
                    val entry = archive.nextEntry ?: break
                    missing -= entry.name
                    if (entry.name == "yt_dlp/version.py") {
                        val text = ByteArray(4096)
                        var length = 0
                        while (length < text.size) {
                            val count = archive.read(text, length, text.size - length)
                            if (count < 0) break
                            length += count
                        }
                        version = versionLine.find(text.decodeToString(0, length))?.groupValues?.get(1)
                    }
                }
                version?.takeIf { missing.isEmpty() && EngineVersion.isValid(it) }
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
