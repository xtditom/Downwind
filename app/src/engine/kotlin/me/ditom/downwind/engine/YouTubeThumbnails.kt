package me.ditom.downwind.engine

import me.ditom.downwind.thumbnails.ThumbnailSource

/**
 * Where YouTube keeps a video's still image. This is the only place that knows the address: screens and the thumbnail
 * store see a [ThumbnailSource]. `mqdefault` is 320 x 180, a true 16:9, so nothing is cropped or letterboxed.
 */
internal object YouTubeThumbnails {
    const val HOST = "i.ytimg.com"
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

    /** Null unless [videoId] is exactly an 11-character YouTube video ID, so nothing else becomes part of an address. */
    fun forVideo(videoId: String?): ThumbnailSource? =
        videoId?.takeIf { VIDEO_ID.matches(it) }?.let { ThumbnailSource(it, "https://$HOST/vi/$it/mqdefault.jpg", HOST) }
}
