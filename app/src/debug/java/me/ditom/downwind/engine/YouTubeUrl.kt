package me.ditom.downwind.engine

import java.net.URI
import java.net.URISyntaxException

/**
 * Reads the video ID from the common forms of a single-video link. Only the ID is used afterwards,
 * so tracking and playlist parameters never reach the engine.
 */
internal object YouTubeUrl {
    private val id = Regex("[A-Za-z0-9_-]{11}")
    private val hosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com")

    fun videoId(text: String): String? {
        val trimmed = text.trim()
        val uri = try {
            URI(if ("://" in trimmed) trimmed else "https://$trimmed")
        } catch (_: URISyntaxException) {
            return null
        }
        if (uri.scheme.lowercase() !in setOf("https", "http") || uri.rawUserInfo != null || uri.port != -1) return null
        val path = uri.rawPath.orEmpty()
        val value = when (uri.host?.lowercase()) {
            "youtu.be" -> path.removePrefix("/")
            in hosts -> when {
                path == "/watch" -> uri.rawQuery.orEmpty().split('&').filter { it.startsWith("v=") }
                    .singleOrNull()?.removePrefix("v=")
                path.startsWith("/shorts/") -> path.removePrefix("/shorts/")
                else -> null
            }
            else -> null
        }
        return value?.takeIf(id::matches)
    }

    fun canonical(videoId: String) = "https://www.youtube.com/watch?v=$videoId"
}
