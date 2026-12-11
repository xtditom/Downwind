package me.ditom.downwind.presentation

import me.ditom.downwind.engine.AudioCodec
import me.ditom.downwind.engine.YouTubeFormat

/** Everyday names for picture heights. Each is shown with its real height. */
internal enum class QualityTier { LOW, SD, HD, FHD, QHD, UHD }

internal fun qualityTier(height: Int) = when {
    height >= 2160 -> QualityTier.UHD
    height >= 1440 -> QualityTier.QHD
    height >= 1080 -> QualityTier.FHD
    height >= 720 -> QualityTier.HD
    height >= 480 -> QualityTier.SD
    else -> QualityTier.LOW
}

/** The file a choice produces. */
internal fun container(format: YouTubeFormat) = when (format.mimeType) {
    "video/webm" -> "WebM"
    "video/mp4" -> "MP4"
    "audio/ogg" -> "OGG"
    else -> "M4A"
}

/**
 * Choices of one quality, or all audio-only choices when [height] is null. The recommended ones come first.
 */
internal data class FormatGroup(val height: Int?, val highFrameRate: Boolean, val choices: List<YouTubeFormat>) {
    /**
     * What is listed while the group is closed: the recommended choices, and always [selected], so a choice
     * stays in sight when the profile changes.
     */
    fun collapsed(selected: YouTubeFormat?): List<YouTubeFormat> {
        val main = choices.filter { it.recommended }.ifEmpty { choices.take(1) }
        return choices.filter { it in main || it == selected }
    }
}

/** Video groups from the highest quality down, then the audio group. */
internal fun formatGroups(formats: List<YouTubeFormat>): List<FormatGroup> {
    val video = formats.filter { it.videoCodec != null }
        .groupBy { checkNotNull(it.height) to (it.fps > 30) }
        .entries.sortedWith(compareByDescending<Map.Entry<Pair<Int, Boolean>, List<YouTubeFormat>>> { it.key.first }
            .thenByDescending { it.key.second })
        .map { (key, choices) -> FormatGroup(key.first, key.second, choices.sortedByDescending { it.recommended }) }
    val audio = formats.filter { it.videoCodec == null }.sortedByDescending { it.recommended }
    return if (audio.isEmpty()) video else video + FormatGroup(null, false, audio)
}

/**
 * The choice selected when a listing arrives (provisional): the best recommended video this device lists a
 * decoder for, up to [DEFAULT_HEIGHT]; above that only when there is nothing lower. When no video is playable
 * the same rule picks among the rest, and the screens keep showing the warning.
 */
internal fun defaultChoice(formats: List<YouTubeFormat>): YouTubeFormat? {
    val video = formats.filter { it.videoCodec != null }
    if (video.isEmpty()) {
        return formats.firstOrNull { it.recommended && it.audio == AudioCodec.AAC_LC } ?: formats.firstOrNull()
    }
    val playable = video.filter { it.playable }.ifEmpty { video }
    val candidates = playable.filter { it.recommended }.ifEmpty { playable }
    val quality = compareBy<YouTubeFormat>({ it.height }, { it.fps })
    return candidates.filter { checkNotNull(it.height) <= DEFAULT_HEIGHT }.maxWithOrNull(quality)
        ?: candidates.minWithOrNull(quality)
}

internal const val DEFAULT_HEIGHT = 1080

/** Average over the whole file, or null when the duration is unknown. */
internal fun averageKbps(bytes: Long, durationSeconds: Long?): Long? =
    if (durationSeconds == null || durationSeconds <= 0 || bytes <= 0) null
    else (bytes * 8 / 1000.0 / durationSeconds).toLong()

/**
 * How far a shown size can be trusted. The listed sizes are exact sums of source streams, but the saved file is built
 * from them: pictures and sound are merged and audio is rewrapped, so the real file differs a little. A size is
 * [EXACT] only for a stream saved as it arrived, which this app does not offer today.
 */
internal enum class SizeKind { EXACT, ABOUT, UNKNOWN }

internal fun sizeKind(format: YouTubeFormat) = when {
    format.bytes <= 0 -> SizeKind.UNKNOWN
    else -> SizeKind.ABOUT
}
