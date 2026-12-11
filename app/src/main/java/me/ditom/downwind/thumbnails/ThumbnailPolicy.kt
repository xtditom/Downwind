package me.ditom.downwind.thumbnails

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/** An image to show for something: [key] names it in the caches and [url] is where it comes from, on [host] only. */
internal data class ThumbnailSource(val key: String, val url: String, val host: String)

/**
 * The limits every thumbnail request obeys. They are pure checks so each can be tested without a network or a decoder.
 * The compressed size and the decoded size are both bounded: a small file can still expand into a very large bitmap.
 */
internal object ThumbnailPolicy {
    const val MAX_BYTES = 256 * 1024
    const val MAX_SOURCE_SIDE = 2048
    const val MAX_SOURCE_PIXELS = 4_000_000
    const val MAX_TARGET_WIDTH = 480
    const val MAX_TARGET_HEIGHT = 270
    const val CONNECT_TIMEOUT_MS = 5_000
    const val READ_TIMEOUT_MS = 10_000
    private const val MAX_KEY_LENGTH = 64

    /** A cache key becomes a file name, so it may hold only these characters. */
    fun validKey(key: String) =
        key.length in 1..MAX_KEY_LENGTH && key.all { it.isLetterOrDigit() && it.code < 128 || it == '_' || it == '-' }

    /** HTTPS on the source's own host and the default port, without credentials. */
    fun allows(source: ThumbnailSource): Boolean {
        if (!validKey(source.key)) return false
        val uri = try {
            URI(source.url)
        } catch (_: URISyntaxException) {
            return false
        }
        return uri.scheme == "https" &&
            uri.host.equals(source.host, ignoreCase = true) &&
            (uri.port == -1 || uri.port == 443) &&
            uri.rawUserInfo == null &&
            uri.rawFragment == null
    }

    /** JPEG and WebP only, whatever parameters follow. */
    fun acceptsContentType(type: String?): Boolean {
        val base = type?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        return base == "image/jpeg" || base == "image/webp"
    }

    /** A declared length must fit. -1 means unknown, so the reader still counts what arrives. */
    fun acceptsLength(declared: Long) = declared == -1L || declared in 1..MAX_BYTES

    /** Checked from the image header, before any pixel is allocated. */
    fun sourceSizeAllowed(width: Int, height: Int) =
        width > 0 && height > 0 && width <= MAX_SOURCE_SIDE && height <= MAX_SOURCE_SIDE &&
            width.toLong() * height <= MAX_SOURCE_PIXELS

    /** The decoded size: the source scaled down to fit the limits, keeping its shape, and never scaled up. */
    fun targetSize(width: Int, height: Int): Pair<Int, Int> {
        val scale = min(1.0, min(MAX_TARGET_WIDTH.toDouble() / width, MAX_TARGET_HEIGHT.toDouble() / height))
        return Pair((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
    }
}
