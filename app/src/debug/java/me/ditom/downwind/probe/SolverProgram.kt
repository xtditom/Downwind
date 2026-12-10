package me.ditom.downwind.probe

import java.security.MessageDigest

/**
 * Admission for player revisions that have no reviewed record.
 *
 * The active engine's solver program is registered by hash before the job makes a network request.
 * Afterwards the only thing that may vary is one strictly formatted JSON data argument, which
 * carries the player text and its challenges. The host and the isolated worker both check this.
 * It limits what reaches the runtime; the isolated process is what contains the player code.
 */
internal class SolverProgram private constructor(
    val prefixLength: Int,
    val prefixSha256: String,
    val preambleLength: Int,
    val preambleSha256: String,
) {
    fun admits(source: ByteArray): Boolean =
        source.size <= EvaluatorProtocol.SOURCE_LIMIT && (admitsCheck(source) || admitsPlayer(source))

    /** Loads the scripts with a constant call in place of the solver. Used before activating an engine. */
    private fun admitsCheck(source: ByteArray): Boolean =
        source.size == preambleLength + CHECK_CALL.size &&
            source.copyOfRange(preambleLength, source.size).contentEquals(CHECK_CALL) &&
            sha256(source, preambleLength) == preambleSha256

    private fun admitsPlayer(source: ByteArray): Boolean =
        source.size > prefixLength && sha256(source, prefixLength) == prefixSha256 &&
            Data(source, prefixLength).admits()

    /** Strict reader for `json.dumps` output. Strings stay unmaterialized, so a large player costs nothing. */
    private class Data(private val source: ByteArray, private var at: Int) {
        fun admits(): Boolean {
            val keys = mutableSetOf<String>()
            val complete = fields {
                val key = text(32) ?: return@fields false
                if (!keys.add(key) || !literal(": ")) return@fields false
                when (key) {
                    "type" -> text(16) == "player"
                    "player" -> string(source.size) >= 0
                    "requests" -> list(MAX_REQUESTS, ::request)
                    "output_preprocessed" -> literal("false")
                    else -> false
                }
            }
            if (!complete || keys.size != 4 || !literal(")));")) return false
            while (at < source.size) if (source[at++].toInt().toChar() !in " \n") return false
            return true
        }

        private fun request(): Boolean {
            val keys = mutableSetOf<String>()
            return fields {
                val key = text(32) ?: return@fields false
                if (!keys.add(key) || !literal(": ")) return@fields false
                when (key) {
                    "type" -> text(8).let { it == "n" || it == "sig" }
                    "challenges" -> list(MAX_CHALLENGES) { string(MAX_CHALLENGE_BYTES) >= 0 }
                    else -> false
                }
            } && keys.size == 2
        }

        private fun fields(field: () -> Boolean): Boolean = sequence("{", "}", MAX_FIELDS, field)

        private fun list(limit: Int, item: () -> Boolean): Boolean = sequence("[", "]", limit, item)

        private fun sequence(open: String, close: String, limit: Int, item: () -> Boolean): Boolean {
            if (!literal(open)) return false
            repeat(limit) {
                if (!item()) return false
                if (literal(close)) return true
                if (!literal(", ")) return false
            }
            return false
        }

        private fun literal(expected: String): Boolean {
            if (source.size - at < expected.length) return false
            for (index in expected.indices) if (source[at + index] != expected[index].code.toByte()) return false
            at += expected.length
            return true
        }

        private fun text(limit: Int): String? {
            val start = at + 1
            val length = string(limit)
            return if (length < 0) null else String(source, start, length, Charsets.US_ASCII)
        }

        /** Consumes one ASCII JSON string and returns its encoded length, or -1. */
        private fun string(limit: Int): Int {
            if (!literal("\"")) return -1
            val start = at
            while (at < source.size && at - start <= limit) {
                val char = source[at++].toInt()
                if (char == '"'.code) return at - 1 - start
                if (char < 0x20 || char > 0x7e) return -1
                if (char != '\\'.code) continue
                if (at >= source.size) return -1
                val escape = source[at++].toInt().toChar()
                if (escape == 'u') {
                    if (source.size - at < 4) return -1
                    repeat(4) { if (source[at++].toInt().toChar() !in HEX) return -1 }
                } else if (escape !in "\"\\/bfnrt") {
                    return -1
                }
            }
            return -1
        }
    }

    companion object {
        private const val CALL = "console.log(JSON.stringify("
        private const val MAX_FIELDS = 4
        private const val MAX_REQUESTS = 8
        private const val MAX_CHALLENGES = 32
        private const val MAX_CHALLENGE_BYTES = 4096
        private const val MAX_PROGRAM_BYTES = 2 * 1024 * 1024
        private const val HEX = "0123456789abcdefABCDEF"
        private val DIGEST = Regex("[0-9a-f]{64}")
        private val CHECK_CALL = "console.log(JSON.stringify({ready:true}));".encodeToByteArray()

        /** [prefix] is the engine's source up to, and excluding, the data argument. */
        fun of(prefix: ByteArray): SolverProgram? {
            if (prefix.size !in 1..MAX_PROGRAM_BYTES || prefix.last() != '('.code.toByte()) return null
            val tailStart = (prefix.size - 200).coerceAtLeast(0)
            val call = String(prefix, tailStart, prefix.size - tailStart, Charsets.ISO_8859_1).lastIndexOf(CALL)
            if (call < 0 || tailStart + call == 0) return null
            val preamble = tailStart + call
            return SolverProgram(prefix.size, sha256(prefix, prefix.size), preamble, sha256(prefix, preamble))
        }

        fun restore(prefixLength: Int, prefixSha256: String, preambleLength: Int, preambleSha256: String) =
            if (preambleLength in 1 until prefixLength && prefixLength <= MAX_PROGRAM_BYTES &&
                DIGEST.matches(prefixSha256) && DIGEST.matches(preambleSha256)
            ) SolverProgram(prefixLength, prefixSha256, preambleLength, preambleSha256) else null

        private fun sha256(bytes: ByteArray, length: Int): String {
            val hash = MessageDigest.getInstance("SHA-256")
            hash.update(bytes, 0, length)
            return hash.digest().toHexString()
        }
    }
}
