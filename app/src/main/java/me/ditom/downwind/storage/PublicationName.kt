package me.ditom.downwind.storage

import java.text.Normalizer
import java.util.Locale

internal class PublicationName private constructor(val displayName: String, val mimeType: String) {
    companion object {
        private val safeName = Regex("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} ._()-]*")

        fun parse(input: String): PublicationName? {
            if (input.length > 120) return null
            val name = Normalizer.normalize(input, Normalizer.Form.NFC)
            val stem = name.substringBeforeLast('.', "")
            if (name.toByteArray(Charsets.UTF_8).size > 120 || !safeName.matches(name) ||
                stem.isEmpty() || stem.endsWith('.') || stem.endsWith(' ')
            ) return null
            val mimeType = when (name.substringAfterLast('.').lowercase(Locale.ROOT)) {
                "mp4" -> "video/mp4"
                "m4a" -> "audio/mp4"
                "webm" -> "video/webm"
                "opus" -> "audio/ogg"
                else -> return null
            }
            return PublicationName(name, mimeType)
        }
    }
}
