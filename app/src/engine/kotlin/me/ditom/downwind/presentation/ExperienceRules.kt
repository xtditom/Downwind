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

/** The choice between friendly and technical names is offered only where [terminology] honours it. */
internal fun offersTerminologyChoice(profile: ExperienceProfile) = profile != ExperienceProfile.SIMPLE

/** Simple's "More options for this download"; the others already list every choice. */
internal fun offersMoreOptions(profile: ExperienceProfile) = profile == ExperienceProfile.SIMPLE

/** Simple keeps dynamic colours and gradients under a collapsed "More options". */
internal fun collapsesColourOptions(profile: ExperienceProfile) = profile == ExperienceProfile.SIMPLE

/** The "Accent: name, #value" line. Simple's checked, labelled tile already says which accent is chosen. */
internal fun showsColourValue(profile: ExperienceProfile) = profile != ExperienceProfile.SIMPLE

/** How many choices a listing has, shown where they can all be listed or opened. */
internal fun showsOptionCount(shown: Details) = shown.alternatives

/** The engine's own count of source formats is a technical fact. */
internal fun showsSourceFormatCount(shown: Details) = shown.technical

/**
 * "Recommended" means something only where it tells choices apart: the profile can open the others
 * ([Details.alternatives]), or one that is not recommended is already on screen (a kept selection). [choices] is all
 * of a group, [otherListed] whether what is listed while it is closed holds such a one.
 */
internal fun marksRecommended(shown: Details, choices: Int, otherListed: Boolean) =
    choices > 1 && (shown.alternatives || otherListed)

/** A line under a Settings directory title. */
internal enum class DirectoryLine { DESCRIPTION, SUMMARY, UPDATE_NOTICE }

/**
 * Simple reads one line per category: the current choices where they are recognisable (theme and colour), otherwise what
 * the category is for. An engine update the user's own check found takes that line. Advanced and Full read both.
 */
internal fun directoryLines(profile: ExperienceProfile, category: SettingsCategory, updateAvailable: Boolean): List<DirectoryLine> =
    if (profile != ExperienceProfile.SIMPLE) listOf(DirectoryLine.DESCRIPTION, DirectoryLine.SUMMARY)
    else listOf(
        when {
            category == SettingsCategory.APPEARANCE -> DirectoryLine.SUMMARY
            category == SettingsCategory.ENGINE && updateAvailable -> DirectoryLine.UPDATE_NOTICE
            else -> DirectoryLine.DESCRIPTION
        },
    )

/**
 * Simple leaves Recovery out only when there is nothing to go back from. An unread engine is still shown: whether
 * recovery is possible is then not known, and saying so is not clutter.
 */
internal fun showsRecoveryPanel(profile: ExperienceProfile, state: RecoveryState) =
    profile != ExperienceProfile.SIMPLE || state != RecoveryState.NOT_NEEDED

/**
 * The short word under a Status Center row. Advanced and Full always have it. Simple has it only for a network or engine
 * row that needs a look (attention, problem or not known); healthy and passing states, and the app row, which is never
 * checked and never an issue, keep the icon alone. A screen reader hears the state either way.
 */
internal fun showsStatusWord(profile: ExperienceProfile, row: StatusRow) =
    profile != ExperienceProfile.SIMPLE || row.component != StatusComponent.APP &&
        (row.level == StatusLevel.ATTENTION || row.level == StatusLevel.PROBLEM || row.level == StatusLevel.UNKNOWN)

internal enum class MotionLevel { FULL, REDUCED, NONE }

/** The app can only reduce motion: with system animations off there is none, whatever was chosen here. */
internal fun motionLevel(chosen: MotionChoice, systemAnimations: Boolean) = when {
    !systemAnimations -> MotionLevel.NONE
    chosen == MotionChoice.OFF -> MotionLevel.NONE
    chosen == MotionChoice.REDUCED -> MotionLevel.REDUCED
    else -> MotionLevel.FULL
}
