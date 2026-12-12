package me.ditom.downwind.presentation

import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.MotionChoice
import me.ditom.downwind.Terminology

/*
 * The one place that decides what each experience profile shows. Screens ask here; they do not branch on the
 * profile themselves. Download controls, sizes, warnings and errors are never gated.
 */

/** Extra information beyond what every profile shows. */
internal data class Details(
    /** Codec, container and frame rate of a choice. */
    val codecs: Boolean,
    /** Other formats of one quality can be expanded group by group. */
    val alternatives: Boolean,
    /** Stream identifiers, average bitrate and media type. */
    val technical: Boolean,
)

/** [temporaryAdvanced] is Simple's "More options for this download": it never changes the saved profile. */
internal fun details(profile: ExperienceProfile, temporaryAdvanced: Boolean = false): Details = when (profile) {
    ExperienceProfile.SIMPLE -> Details(codecs = temporaryAdvanced, alternatives = temporaryAdvanced, technical = false)
    ExperienceProfile.ADVANCED -> Details(codecs = true, alternatives = true, technical = false)
    ExperienceProfile.FULL -> Details(codecs = true, alternatives = true, technical = true)
}

/** One fact a Queue or History card can state beyond what every profile shows (quality, resolution, container, size, state). */
internal enum class CardFact {
    /** The codec pair. The frame rate is never part of it: where it is above 30 the resolution notation (1080p60) already says it. */
    CODECS,
    /** The exact frame rate, only where the saved name records it (above 30). */
    FRAME_RATE,
    /** Bytes received so far, against the total. */
    TRANSFERRED,
    /** Transfer speed. */
    SPEED,
    /** Which stream is being fetched and whether the streams are merged. */
    PROCESSING,
    /** The name the file was or will be saved under. */
    FILE,
    /** The source video ID and the stream identifiers. */
    IDS,
    MEDIA_TYPE,
    /** The size in bytes, not rounded. */
    EXACT_SIZE,
}

/**
 * What a card states inline in [shown] and what it keeps behind its "Details" disclosure in [disclosed]. The essentials
 * (title, kind, quality, resolution, container, size, time, state, progress, actions) are on every card and are not
 * listed here. A fact is in one set at most, so nothing repeats between the card and its details. Simple has neither: no
 * disclosure at all. Advanced puts compact technical facts inline and has no disclosure. Full keeps the card as clean as
 * Simple's and puts every technical fact behind Details. Nothing here gates a control, a warning or an error.
 */
internal data class CardFacts(val shown: Set<CardFact>, val disclosed: Set<CardFact>) {
    operator fun contains(fact: CardFact) = fact in shown
}

internal fun cardFacts(profile: ExperienceProfile): CardFacts = when (profile) {
    ExperienceProfile.SIMPLE -> CardFacts(emptySet(), emptySet())
    ExperienceProfile.ADVANCED -> CardFacts(
        setOf(CardFact.CODECS, CardFact.TRANSFERRED, CardFact.SPEED, CardFact.PROCESSING), emptySet(),
    )
    ExperienceProfile.FULL -> CardFacts(
        emptySet(),
        setOf(
            CardFact.CODECS, CardFact.FRAME_RATE, CardFact.TRANSFERRED, CardFact.SPEED, CardFact.PROCESSING,
            CardFact.MEDIA_TYPE, CardFact.EXACT_SIZE, CardFact.FILE, CardFact.IDS,
        ),
    )
}

/**
 * The wording of a Settings description for [profile]: [simple] is short and plain, [advanced] says more about how the
 * option behaves, and [full] adds technical detail only where it is genuinely useful (it defaults to [advanced]). Where
 * the profiles gain nothing from different words, pass one value. Essential warnings, privacy statements and limits
 * belong in every version.
 */
internal fun <T> forProfile(profile: ExperienceProfile, simple: T, advanced: T = simple, full: T = advanced): T = when (profile) {
    ExperienceProfile.SIMPLE -> simple
    ExperienceProfile.ADVANCED -> advanced
    ExperienceProfile.FULL -> full
}

internal fun terminology(profile: ExperienceProfile, chosen: Terminology) =
    if (profile == ExperienceProfile.SIMPLE) Terminology.FRIENDLY else chosen

internal enum class MotionLevel { FULL, REDUCED, NONE }

/** The app can only reduce motion: with system animations off there is none, whatever was chosen here. */
internal fun motionLevel(chosen: MotionChoice, systemAnimations: Boolean) = when {
    !systemAnimations -> MotionLevel.NONE
    chosen == MotionChoice.OFF -> MotionLevel.NONE
    chosen == MotionChoice.REDUCED -> MotionLevel.REDUCED
    else -> MotionLevel.FULL
}
