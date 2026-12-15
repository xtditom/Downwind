package me.ditom.downwind.presentation

import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.Terminology
import me.ditom.downwind.download.ActiveDownload
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeUrl
import me.ditom.downwind.transfer.TransferRole

/*
 * What a Queue or History card says, decided without Compose. A card reads only what the record already holds (the
 * format name it was saved under, its sizes, its source ID) and the running job's reports: nothing is fetched or invented.
 */

internal enum class MediaKind { VIDEO, AUDIO }

/** The format a card names, read from the suffix its job was saved under. */
internal data class StoredFormat(
    val kind: MediaKind,
    val tier: QualityTier?,
    /** Null for audio, which never states a resolution. */
    val height: Int?,
    val fps: Int,
    val container: String,
    val format: YouTubeFormat,
) {
    /** "1080p60" or "1080p"; null for audio. */
    val resolution get() = height?.let { "${it}p" + if (fps > 30) "$fps" else "" }
}

internal fun storedFormat(suffix: String): StoredFormat? {
    val format = YouTubeFormat.fromSuffix(suffix) ?: return null
    val height = format.height?.takeIf { format.videoCodec != null }
    return StoredFormat(
        if (height != null) MediaKind.VIDEO else MediaKind.AUDIO,
        height?.let(::qualityTier), height, if (height != null) format.fps else 0, container(format), format,
    )
}

/** The friendly tier badge goes with friendly names only: a technical-names choice states the resolution alone. */
internal fun showsQualityBadge(terminology: Terminology, stored: StoredFormat) =
    terminology == Terminology.FRIENDLY && stored.tier != null

/** How many streams a job fetches, and whether they are joined afterwards. */
internal enum class StreamNote { ONE, MERGED }

internal fun streamNote(streamCount: Int) = if (streamCount > 1) StreamNote.MERGED else StreamNote.ONE

/** The trustworthy source link of a video ID, or null for anything that is not one (never a media address). */
internal fun sourceLink(source: String): String? =
    source.takeIf { Regex("[A-Za-z0-9_-]{11}").matches(it) }?.let(YouTubeUrl::canonical)

/** One technical line a card can carry, inline (Advanced) or behind Details (Full). Simple has none. */
internal enum class CardLine { CODECS, FRAME_RATE, STREAMS, MEDIA_TYPE, EXACT_SIZE, FILE, VIDEO_ID, STREAM_IDS }

/** The exact frame rate, only where the saved name records it. Never invented for the lower rates it leaves out. */
internal fun knownFrameRate(stored: StoredFormat?): Int? = stored?.takeIf { it.kind == MediaKind.VIDEO }?.fps?.takeIf { it > 0 }

/** The technical lines of a History card for [wanted], in reading order. A fact that does not apply gives none. */
internal fun historyLines(wanted: Set<CardFact>, stored: StoredFormat?): List<CardLine> = buildList {
    if (CardFact.CODECS in wanted && stored != null) add(CardLine.CODECS)
    if (CardFact.FRAME_RATE in wanted && knownFrameRate(stored) != null) add(CardLine.FRAME_RATE)
    if (CardFact.MEDIA_TYPE in wanted) add(CardLine.MEDIA_TYPE)
    if (CardFact.EXACT_SIZE in wanted) add(CardLine.EXACT_SIZE)
    if (CardFact.FILE in wanted) add(CardLine.FILE)
    if (CardFact.IDS in wanted) add(CardLine.VIDEO_ID)
}

/** The same for a Queue card. [exactSizeKnown] is false while the job has no total to state. */
internal fun queueLines(wanted: Set<CardFact>, stored: StoredFormat?, exactSizeKnown: Boolean): List<CardLine> = buildList {
    if (CardFact.CODECS in wanted && stored != null) add(CardLine.CODECS)
    if (CardFact.FRAME_RATE in wanted && knownFrameRate(stored) != null) add(CardLine.FRAME_RATE)
    if (CardFact.PROCESSING in wanted) add(CardLine.STREAMS)
    if (CardFact.MEDIA_TYPE in wanted) add(CardLine.MEDIA_TYPE)
    if (CardFact.EXACT_SIZE in wanted && exactSizeKnown) add(CardLine.EXACT_SIZE)
    if (CardFact.FILE in wanted) add(CardLine.FILE)
    if (CardFact.IDS in wanted) {
        add(CardLine.VIDEO_ID)
        add(CardLine.STREAM_IDS)
    }
}

// ---- progress of the running job ----

internal data class ProgressFacts(
    val stage: DownloadStage?,
    /** Only when the engine reported a total or a duration; otherwise the bar is indeterminate. */
    val fraction: Float?,
    val transferred: Long?,
    val total: Long?,
    val bytesPerSecond: Long?,
    val remainingSeconds: Long?,
    val stream: TransferRole?,
)

internal fun progressFacts(active: ActiveDownload): ProgressFacts {
    val update = active.update ?: return ProgressFacts(null, null, null, null, null, null, null)
    val bytes = update.progress
    val transferring = update.stage == DownloadStage.TRANSFERRING
    val fraction = when (update.stage) {
        DownloadStage.TRANSFERRING, DownloadStage.PUBLISHING ->
            bytes?.totalBytes?.takeIf { it > 0 }?.let { bytes.downloadedBytes.toFloat() / it }
        DownloadStage.PROCESSING -> update.processing?.let { processing ->
            processing.expectedMs?.takeIf { it > 0 }?.let { processing.processedMs.toFloat() / it }
        }
        else -> null
    }?.coerceIn(0f, 1f)
    return ProgressFacts(
        update.stage, fraction,
        bytes?.downloadedBytes?.takeIf { transferring },
        bytes?.totalBytes?.takeIf { transferring && it > 0 },
        active.rate?.bytesPerSecond?.takeIf { transferring },
        active.rate?.remainingSeconds?.takeIf { transferring },
        update.stream.takeIf { transferring },
    )
}

/**
 * What the progress line of a running job can say, in this order. [ESTIMATING] stands for the time left while the
 * speed has not been measured yet, and [UNKNOWN_REMAINING] for it when the total is not known: both say so instead of
 * leaving a gap that reads as a value. [STAGE] names the work that is not a transfer.
 */
internal enum class ProgressPart { PERCENT, REMAINING, ESTIMATING, UNKNOWN_REMAINING, TRANSFERRED, SPEED, STREAM, STAGE }

/**
 * The parts of the progress line, in order, for what [facts] really contains; a value the engine has not reported is
 * left out or said to be unknown, never filled in. Every profile has the same essentials: the share done, the time left
 * (an estimate), the bytes received against the total and the speed. Advanced and Full add, equally and live on the
 * card, which stream is being fetched and what a stage that is not a transfer is doing. Full's Details disclosure holds
 * only static facts.
 */
internal fun progressParts(facts: ProgressFacts, profile: ExperienceProfile): List<ProgressPart> = buildList {
    val transferring = facts.stage == DownloadStage.TRANSFERRING
    if (facts.fraction != null) add(ProgressPart.PERCENT)
    when {
        facts.remainingSeconds != null -> add(ProgressPart.REMAINING)
        transferring && facts.transferred != null && facts.bytesPerSecond == null -> add(ProgressPart.ESTIMATING)
        transferring && facts.bytesPerSecond != null && facts.total == null -> add(ProgressPart.UNKNOWN_REMAINING)
    }
    if (facts.transferred != null) add(ProgressPart.TRANSFERRED)
    if (facts.bytesPerSecond != null) add(ProgressPart.SPEED)
    if (profile != ExperienceProfile.SIMPLE) {
        if (facts.stream == TransferRole.VIDEO_ONLY || facts.stream == TransferRole.AUDIO_ONLY) add(ProgressPart.STREAM)
        if (facts.stage != null && !transferring) add(ProgressPart.STAGE)
    }
}
