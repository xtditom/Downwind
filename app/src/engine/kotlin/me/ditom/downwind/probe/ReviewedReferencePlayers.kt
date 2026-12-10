package me.ditom.downwind.probe

import android.content.res.AssetManager
import java.io.IOException
import java.security.MessageDigest

/** The catalog is read from the installer-managed APK independently in each process. */
internal class ReviewedReferencePlayers private constructor(private val profiles: Map<String, String>) {
    fun profile(digest: String?) = digest?.let(profiles::get)

    companion object {
        private const val ASSET = "reviewed-reference-players.txt"
        private const val HEADER = "downwind-reference-players-v1"
        private const val MAX_BYTES = 1024
        private const val INPUT_PREFIX = "\"requests\": [{\"type\": \"n\", \"challenges\": ["
        private const val INPUT_SUFFIX = "]}], \"output_preprocessed\": false})));\n        "
        private val record = Regex("([0-9a-f]{8}-tv) ([0-9a-f]{64})")
        private val nInput = Regex("\"[A-Za-z0-9_.~-]{1,128}\"")

        fun load(assets: AssetManager): ReviewedReferencePlayers? = try {
            assets.open(ASSET).buffered().use { input ->
                val buffer = ByteArray(MAX_BYTES + 1)
                var count = 0
                while (count < buffer.size) {
                    val read = input.read(buffer, count, buffer.size - count)
                    if (read < 0) break
                    count += read
                }
                parse(String(buffer, 0, count, Charsets.ISO_8859_1))
            }
        } catch (_: IOException) {
            null
        }

        fun parse(text: String): ReviewedReferencePlayers? {
            if (text.length > MAX_BYTES) return null
            val lines = text.removeSuffix("\n").lines()
            if (lines.firstOrNull() != HEADER || lines.size !in 2..9) return null
            val profiles = mutableMapOf<String, String>()
            for (line in lines.drop(1)) {
                val match = record.matchEntire(line) ?: return null
                val (name, digest) = match.destructured
                if (name in profiles.values || profiles.put(digest, name) != null) return null
            }
            return ReviewedReferencePlayers(profiles)
        }

        /** Only the bounded canonical JSON string array may vary. Hash every other byte. */
        fun executableDigest(source: ByteArray): String? {
            if (source.size !in 1..EvaluatorProtocol.SOURCE_LIMIT) return null
            val tailStart = (source.size - 1200).coerceAtLeast(0)
            val tail = String(source, tailStart, source.size - tailStart, Charsets.ISO_8859_1)
            val marker = tail.lastIndexOf(INPUT_PREFIX)
            if (marker < 0 || !tail.endsWith(INPUT_SUFFIX)) return null
            val start = marker + INPUT_PREFIX.length
            val end = tail.length - INPUT_SUFFIX.length
            if (start >= end) return null
            val values = tail.substring(start, end).split(", ")
            if (values.size !in 1..8 || values.toSet().size != values.size || values.any { !nInput.matches(it) }) return null
            val hash = MessageDigest.getInstance("SHA-256")
            hash.update(source, 0, tailStart + start)
            hash.update(source, tailStart + end, source.size - tailStart - end)
            return hash.digest().toHexString()
        }
    }
}
