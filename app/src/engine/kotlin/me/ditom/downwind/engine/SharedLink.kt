package me.ditom.downwind.engine

import android.content.Intent

/**
 * The single-video link in text another app shared or the user pasted. Every candidate goes through
 * [YouTubeUrl], so shared text is held to the same rules as a typed link. The text itself is never logged.
 */
internal sealed interface SharedLink {
    /** [url] is rebuilt from the video ID alone, which drops tracking and playlist parameters. */
    data class Accepted(val videoId: String) : SharedLink {
        val url get() = YouTubeUrl.canonical(videoId)
    }

    /** There was no text. */
    data object Empty : SharedLink

    /** No supported link, including text too long to be one. */
    data object Unsupported : SharedLink

    /** Links to different videos: Downwind does not pick one. */
    data object Several : SharedLink

    companion object {
        const val MAX_LENGTH = 8 * 1024
        private val separators = Regex("[\\s<>\"']+")
        private const val OPENING = "([{"
        private const val CLOSING = ".,;:!?)]}"

        fun parse(text: CharSequence?): SharedLink {
            if (text == null || text.isBlank()) return Empty
            // A cut-off text could end inside a link, so it is refused whole.
            if (text.length > MAX_LENGTH) return Unsupported
            val ids = text.toString().split(separators)
                .mapNotNull { token -> YouTubeUrl.videoId(token.trimStart { it in OPENING }.trimEnd { it in CLOSING }) }
                .distinct()
            return when (ids.size) {
                0 -> Unsupported
                1 -> Accepted(ids.single())
                else -> Several
            }
        }

        /** Null when [intent] is not a plain-text share. */
        fun fromIntent(intent: Intent): SharedLink? {
            if (intent.action != Intent.ACTION_SEND || intent.type != "text/plain") return null
            return try {
                parse(intent.getCharSequenceExtra(Intent.EXTRA_TEXT))
            } catch (_: RuntimeException) {
                // Extras are unparcelled here and can hold anything the sender put in them.
                Unsupported
            }
        }
    }
}

/** What to do with a shared link, given what is already in the link field. */
internal enum class ShareArrival { FILL, KEEP, ASK }

/** Unfinished input is only replaced after asking. */
internal fun shareArrival(current: String, videoId: String) = when {
    current.isBlank() -> ShareArrival.FILL
    YouTubeUrl.videoId(current) == videoId -> ShareArrival.KEEP
    else -> ShareArrival.ASK
}
