package me.ditom.downwind.presentation

import me.ditom.downwind.engine.AudioCodec
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.namedFrameRate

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

/** The quality badge a choice shows on Home: none below 480p. Cards keep their own rule. */
internal fun homeBadge(height: Int): QualityTier? = qualityTier(height).takeIf { it != QualityTier.LOW }

/** The frame-rate badge on Home: 48, 50 or 60 only. A missing rate is read as 30, so none is ever made up. */
internal fun fpsBadge(fps: Int): Int? = fps.takeIf { it == 48 || it == 50 || it == 60 }

/**
 * Choices of one quality and named frame rate, or all audio-only choices when [height] is null. Recommended ones come
 * first, then playable ones, then by codec, so the order never depends on how the listing was built.
 */
internal data class FormatGroup(val height: Int?, val frameRate: Int, val choices: List<YouTubeFormat>) {
    /**
     * The one choice a curated profile lists for a picture quality: the recommended one, else the first playable one,
     * else the first, which keeps its warning, so a quality is never hidden. For audio, the recommended file types.
     */
    val curated: List<YouTubeFormat>
        get() = if (height != null) choices.take(1) else choices.filter { it.recommended }.ifEmpty { choices.take(1) }

    /** What is listed: everything when [complete], otherwise the curated choices and any [kept] variant of this group. */
    fun listed(complete: Boolean, kept: Collection<YouTubeFormat>): List<YouTubeFormat> {
        if (complete) return choices
        val main = curated
        return choices.filter { it in main || it in kept }
    }

    /**
     * The rows around this quality's "Other formats". Closed, a kept variant stays beside the curated choice. Open, the
     * others keep their own order, so picking one never moves it.
     */
    fun disclosure(open: Boolean, kept: Collection<YouTubeFormat>): Disclosure {
        val closed = listed(complete = false, kept = kept)
        val above = if (open) curated else closed
        return Disclosure(above, choices - above.toSet(), choices.size - closed.size)
    }
}

/** [above] is always listed, [inside] only while the disclosure is open; [hidden] is what it holds when closed. */
internal data class Disclosure(
    val above: List<YouTubeFormat>, val inside: List<YouTubeFormat>, val hidden: Int,
)

private val choiceOrder = compareByDescending<YouTubeFormat> { it.recommended }.thenByDescending { it.playable }
    .thenBy { it.videoCodec }.thenBy { it.audio }

/** Video groups from the highest quality down, then the audio group. */
internal fun formatGroups(formats: List<YouTubeFormat>): List<FormatGroup> {
    val video = formats.filter { it.videoCodec != null }
        .groupBy { checkNotNull(it.height) to namedFrameRate(it.fps) }
        .entries.sortedWith(compareByDescending<Map.Entry<Pair<Int, Int>, List<YouTubeFormat>>> { it.key.first }
            .thenByDescending { it.key.second })
        .map { (key, choices) -> FormatGroup(key.first, key.second, choices.sortedWith(choiceOrder)) }
    val audio = formats.filter { it.videoCodec == null }.sortedWith(choiceOrder)
    return if (audio.isEmpty()) video else video + FormatGroup(null, 0, audio)
}

/** How many choices of both kinds are listed, for the line above them. */
internal fun listedCount(formats: List<YouTubeFormat>, complete: Boolean, kept: Collection<YouTubeFormat>) =
    formatGroups(formats).sumOf { it.listed(complete, kept).size }

/** Whether a curated profile lists [format] on its own account. */
internal fun isCurated(formats: List<YouTubeFormat>, format: YouTubeFormat) =
    formatGroups(formats).any { format in it.curated }

/**
 * The other variants last selected in this listing, one per kind. They stay listed where a profile would otherwise
 * leave them out, so a selection never goes out of sight and can be returned to.
 */
internal data class KeptVariants(val video: YouTubeFormat? = null, val audio: YouTubeFormat? = null) {
    val all: List<YouTubeFormat> get() = listOfNotNull(video, audio)

    fun afterSelecting(formats: List<YouTubeFormat>, selected: YouTubeFormat): KeptVariants = when {
        isCurated(formats, selected) -> this
        selected.videoCodec == null -> copy(audio = selected)
        else -> copy(video = selected)
    }
}

/** What a choice's second line states. */
internal enum class RowFact { CODECS, BITRATE }

/**
 * A kept variant names its codecs in every profile, to be told apart from the curated row of the same quality. Audio
 * names its codec in its title where codecs are shown, so its line holds only the bitrate.
 */
internal fun rowFacts(shown: Details, format: YouTubeFormat, curated: Boolean): List<RowFact> = buildList {
    if (format.videoCodec != null) {
        if (shown.codecs || !curated) add(RowFact.CODECS)
        if (shown.technical) add(RowFact.BITRATE)
    } else if (shown.codecs) {
        add(RowFact.BITRATE)
    }
}

/** What a choice row spends on padding and its mark, the size column, and the least room the name keeps (dp). */
private const val ROW_CHROME = 72f
private const val SIZE_COLUMN = 80f
private const val MIN_NAME = 120f

/** Whether the size goes under the name, because beside it the name would be squeezed (narrow screen, large text). */
internal fun sizeBelowName(rowWidth: Float, fontScale: Float) = rowWidth - ROW_CHROME - SIZE_COLUMN * fontScale < MIN_NAME

/**
 * The choice selected when a listing arrives (provisional): the best recommended video this device lists a
 * decoder for, up to [DEFAULT_HEIGHT]; above that only when there is nothing lower. When no video is playable
 * the same rule picks among the rest, and the screens keep showing the warning.
 */
internal fun defaultChoice(formats: List<YouTubeFormat>): YouTubeFormat? {
    val video = formats.filter { it.videoCodec != null }
    if (video.isEmpty()) return defaultAudioChoice(formats)
    val playable = video.filter { it.playable }.ifEmpty { video }
    // In list order, so that among equals the curated choice is the one found.
    val candidates = playable.filter { it.recommended }.ifEmpty { playable }.sortedWith(choiceOrder)
    val quality = compareBy<YouTubeFormat>({ it.height }, { namedFrameRate(it.fps) })
    return candidates.filter { checkNotNull(it.height) <= DEFAULT_HEIGHT }.maxWithOrNull(quality)
        ?: candidates.minWithOrNull(quality)
}

/** The audio-only choice to start from: the recommended AAC one, else the first. */
internal fun defaultAudioChoice(formats: List<YouTubeFormat>): YouTubeFormat? =
    formats.firstOrNull { it.recommended && it.audio == AudioCodec.AAC_LC } ?: formats.firstOrNull()

/**
 * What to select when the picker is switched to Video or Audio only: the choice last made in that kind, otherwise the
 * default of that kind. Null when the listing has nothing of that kind. Keeps the selection, the summary, the review
 * and the queued download on the same choice.
 */
internal fun choiceForKind(formats: List<YouTubeFormat>, audio: Boolean, remembered: YouTubeFormat?): YouTubeFormat? {
    val ofKind = formats.filter { (it.videoCodec == null) == audio }
    if (ofKind.isEmpty()) return null
    if (remembered != null && remembered in ofKind) return remembered
    return if (audio) defaultAudioChoice(ofKind) else defaultChoice(ofKind)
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
