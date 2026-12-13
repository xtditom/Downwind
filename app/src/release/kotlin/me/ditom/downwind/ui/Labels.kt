package me.ditom.downwind.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.ditom.downwind.R
import me.ditom.downwind.Terminology
import me.ditom.downwind.engine.AudioCodec
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.presentation.QualityTier
import me.ditom.downwind.presentation.audioNamesCodec
import me.ditom.downwind.presentation.container
import me.ditom.downwind.presentation.qualityTier

/** "FHD 1080p60" or "1080p60". The real height is always part of the name. */
@Composable
internal fun qualityName(height: Int, highFrameRate: Boolean, fps: Int, terminology: Terminology): String {
    val resolution = "${height}p" + if (highFrameRate) "$fps" else ""
    if (terminology == Terminology.TECHNICAL) return resolution
    val tier = stringResource(
        when (qualityTier(height)) {
            QualityTier.LOW -> R.string.format_quality_low
            QualityTier.SD -> R.string.format_quality_sd
            QualityTier.HD -> R.string.format_quality_hd
            QualityTier.FHD -> R.string.format_quality_fhd
            QualityTier.QHD -> R.string.format_quality_qhd
            QualityTier.UHD -> R.string.format_quality_uhd
        },
    )
    return "$tier $resolution"
}

/**
 * The one-line name of a choice. Audio is named by its file or codec, never by a resolution. [namesCodec] is the
 * profile's own unless a list is showing more than that.
 */
@Composable
internal fun formatTitle(
    format: YouTubeFormat, terminology: Terminology,
    namesCodec: Boolean = audioNamesCodec(LocalExperience.current.details),
): String {
    val height = format.height
    if (format.videoCodec != null && height != null) {
        return qualityName(height, format.fps > 30, format.fps, terminology) + " · " + container(format)
    }
    if (namesCodec) return "${format.audio.label} · ${container(format)}"
    val friendly = stringResource(R.string.format_audio_friendly, container(format))
    // Two audio choices share the M4A file type, so the less common codec is named.
    return if (format.audio == AudioCodec.HE_AAC) "$friendly (${format.audio.label})" else friendly
}

/** "H.264 video + AAC-LC audio · 60 fps". The frame rate is left out when it is not known. */
@Composable
internal fun codecLine(format: YouTubeFormat): String {
    val video = format.videoCodec ?: return stringResource(R.string.format_audio_codec, format.audio.label)
    val codecs = stringResource(R.string.format_codecs, video.label, format.audio.label)
    return if (format.fps > 0) codecs + " · " + stringResource(R.string.format_fps, format.fps) else codecs
}

/**
 * The codec pair for a card. [detail] gives the labelled, spelled-out form Details uses; otherwise the compact one that
 * fits beside a timestamp. The frame rate is never in it: the resolution notation (1080p60) states it, and Details has
 * its own frame-rate line.
 */
@Composable
internal fun cardCodecs(format: YouTubeFormat, detail: Boolean): String {
    val video = format.videoCodec
    val text = when {
        video == null -> stringResource(R.string.format_audio_codec, format.audio.label)
        detail -> stringResource(R.string.format_codecs, video.label, format.audio.label)
        else -> stringResource(R.string.card_codecs_compact, video.label, format.audio.label)
    }
    return if (detail) stringResource(R.string.card_codecs_detail, text) else text
}

/** A queue or history entry's format, from the name it was saved under. */
@Composable
internal fun storedTitle(suffix: String, terminology: Terminology): String =
    YouTubeFormat.fromSuffix(suffix)?.let { formatTitle(it, terminology) } ?: suffix

/** "FHD 1080p" or "AAC-LC audio": the choice named without its file type. */
@Composable
internal fun formatQuality(format: YouTubeFormat, terminology: Terminology): String {
    val height = format.height
    if (format.videoCodec != null && height != null) return qualityName(height, format.fps > 30, format.fps, terminology)
    if (audioNamesCodec(LocalExperience.current.details)) return format.audio.label
    return stringResource(R.string.format_audio_friendly, container(format))
}

@Composable
internal fun formatContainer(format: YouTubeFormat): String = container(format)

/** "3:07" or "1:02:03"; null when the length is not known. */
internal fun durationText(seconds: Long?): String? = seconds?.let {
    if (it >= 3600) java.lang.String.format(java.util.Locale.ROOT, "%d:%02d:%02d", it / 3600, (it / 60) % 60, it % 60)
    else java.lang.String.format(java.util.Locale.ROOT, "%d:%02d", it / 60, it % 60)
}
