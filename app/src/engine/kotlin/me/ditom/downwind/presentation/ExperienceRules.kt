package me.ditom.downwind.presentation

import java.util.Locale
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.MotionChoice
import me.ditom.downwind.QualityPresentation
import me.ditom.downwind.Terminology
import me.ditom.downwind.engine.YouTubeFormat

/*
 * The one place that decides what each experience profile shows. Screens ask here; they do not branch on the
 * profile themselves. Download controls, sizes, warnings and errors are never gated.
 */

/** Extra information and depth beyond what every profile shows. */
internal data class Details(
    /** Codecs of a choice, and audio named by its codec. */
    val codecs: Boolean,
    /** Every choice is listed: each codec and container of every quality, not one per quality. */
    val completeList: Boolean,
    /** A curated list keeps each quality's other choices behind its own "Other formats". */
    val otherFormats: Boolean,
    /** The engine's recommended choice is labelled where it tells choices apart. */
    val recommended: Boolean,
    /** Stream identifiers, average bitrate and media type. */
    val technical: Boolean,
)

internal fun details(profile: ExperienceProfile): Details = when (profile) {
    ExperienceProfile.SIMPLE ->
        Details(codecs = false, completeList = false, otherFormats = false, recommended = false, technical = false)
    ExperienceProfile.ADVANCED ->
        Details(codecs = true, completeList = false, otherFormats = true, recommended = false, technical = false)
    ExperienceProfile.FULL ->
        Details(codecs = true, completeList = true, otherFormats = false, recommended = true, technical = true)
}

/** A profile with a curated list offers "Show all available downloads" below it. */
internal fun offersAllDownloads(profile: ExperienceProfile) = !details(profile).completeList

/**
 * What the format list shows: the profile's own view or, while the user of a curated profile asked for all downloads,
 * every choice with the codecs that tell them apart, no per-quality disclosure and no "Recommended". It changes this
 * listing only, never the profile.
 */
internal fun listingDetails(profile: ExperienceProfile, showAll: Boolean): Details {
    val own = details(profile)
    return if (showAll && offersAllDownloads(profile)) {
        own.copy(codecs = true, completeList = true, otherFormats = false)
    } else own
}

/** One fact a Queue or History card can state beyond what every profile shows (quality, resolution, container, size, state). */
internal enum class CardFact {
    /** The codec pair. The frame rate is never part of it: where it is above 30 the resolution notation (1080p60) already says it. */
    CODECS,
    /** The exact frame rate, only where the saved name records it (above 30). */
    FRAME_RATE,
    /** Whether the streams are merged on this device. (The live figures of a running job are not card facts: every profile has them.) */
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
        setOf(CardFact.CODECS, CardFact.PROCESSING), emptySet(),
    )
    ExperienceProfile.FULL -> CardFacts(
        emptySet(),
        setOf(
            CardFact.CODECS, CardFact.FRAME_RATE, CardFact.PROCESSING,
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

/**
 * [text] with [args] put into it, formatted in [locale] as Android does. Text with nothing to put in is returned as
 * written: formatting it anyway reads a percent sign in a sentence as the start of a placeholder and throws.
 */
internal fun filledText(text: String, locale: Locale, args: Array<out Any>): String =
    if (args.isEmpty()) text else String.format(locale, text, *args)

/**
 * How choices are named, from the user's preference: Automatic means friendly badges in Simple and Advanced and plain
 * text in Full. The preference is offered in every profile.
 */
internal fun qualityStyle(profile: ExperienceProfile, preference: QualityPresentation) = when (preference) {
    QualityPresentation.AUTOMATIC ->
        if (profile == ExperienceProfile.FULL) Terminology.TECHNICAL else Terminology.FRIENDLY
    QualityPresentation.FRIENDLY_BADGES -> Terminology.FRIENDLY
    QualityPresentation.NORMAL_TEXT -> Terminology.TECHNICAL
}

/** Simple keeps dynamic colours and gradients under a collapsed "More options". */
internal fun collapsesColourOptions(profile: ExperienceProfile) = profile == ExperienceProfile.SIMPLE

/** The progress notification: Simple reads the stage, percentage and time left; the others add bytes and speed. */
internal fun showsTransferDetail(profile: ExperienceProfile) = profile != ExperienceProfile.SIMPLE

/** Turning completion notifications off silences saved files only; anything that went wrong is still announced. */
internal fun announcesResult(saved: Boolean, notifyCompleted: Boolean) = !saved || notifyCompleted

/** Simple keeps the preferred frame rate and file formats under "More options". */
internal fun collapsesFormatOptions(profile: ExperienceProfile) = profile == ExperienceProfile.SIMPLE

/** The "Accent: name, #value" line. Simple's checked, labelled tile already says which accent is chosen. */
internal fun showsColourValue(profile: ExperienceProfile) = profile != ExperienceProfile.SIMPLE

/**
 * Whether audio is named by its codec ("AAC-LC · M4A") rather than by its file type ("M4A audio"). It follows the
 * profile's depth, not the quality presentation.
 */
internal fun audioNamesCodec(shown: Details) = shown.codecs

/** How much the line above the choices says: nothing, how many are listed, or all of them and the source formats. */
internal enum class OptionCount { NONE, LISTED, ALL_WITH_SOURCES }

internal fun optionCount(profile: ExperienceProfile) = when (profile) {
    ExperienceProfile.SIMPLE -> OptionCount.NONE
    ExperienceProfile.ADVANCED -> OptionCount.LISTED
    ExperienceProfile.FULL -> OptionCount.ALL_WITH_SOURCES
}

/**
 * "Recommended" goes only on the engine's recommended choice, only in a profile that labels it (Full), only where this
 * device can play it, and only where [group] holds another playable choice that is not recommended, so that it tells
 * something apart. Nothing is ever labelled as not recommended.
 */
internal fun marksRecommended(shown: Details, format: YouTubeFormat, group: List<YouTubeFormat>) =
    shown.recommended && format.recommended && format.playable && group.any { it.playable && !it.recommended }

/** The review before a download: Simple reads one compact summary, the others the labelled rows. */
internal enum class ReviewLayout { COMPACT_SUMMARY, STRUCTURED }

internal fun reviewLayout(profile: ExperienceProfile) =
    if (profile == ExperienceProfile.SIMPLE) ReviewLayout.COMPACT_SUMMARY else ReviewLayout.STRUCTURED

/** "Download only videos you are allowed to." in the review. Simple leaves it to About. */
internal fun showsAllowedNote(profile: ExperienceProfile) = profile != ExperienceProfile.SIMPLE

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
 * The short word under a Status Center row. Advanced and Full always have it. Simple has it only for a row that needs a
 * look (attention or problem, and for network and engine not known either); healthy and passing states, and an app row
 * that only says nothing is known, keep the icon alone. A screen reader hears the state either way.
 */
internal fun showsStatusWord(profile: ExperienceProfile, row: StatusRow) =
    profile != ExperienceProfile.SIMPLE || row.level == StatusLevel.ATTENTION || row.level == StatusLevel.PROBLEM ||
        row.level == StatusLevel.UNKNOWN && row.component != StatusComponent.APP

/** The app update page offers every action and warning in every profile; these add reading depth only. */
internal fun showsReleaseBuild(profile: ExperienceProfile) = forProfile(profile, false, true, true)

internal fun showsReleaseDigests(profile: ExperienceProfile) = forProfile(profile, false, false, true)

internal enum class MotionLevel { FULL, REDUCED, NONE }

/**
 * How much Downwind moves. Normal asks for its full motion whatever Android is set to. Every other choice can only
 * reduce: with system animations off there is none.
 */
internal fun motionLevel(chosen: MotionChoice, systemAnimations: Boolean) = when {
    chosen == MotionChoice.OFF -> MotionLevel.NONE
    chosen == MotionChoice.NORMAL -> MotionLevel.FULL
    !systemAnimations -> MotionLevel.NONE
    chosen == MotionChoice.REDUCED -> MotionLevel.REDUCED
    else -> MotionLevel.FULL
}

/** The duration scale Downwind's animations run at: Android's [system] one, except under Normal. */
internal fun motionScale(chosen: MotionChoice, system: Float) = if (chosen == MotionChoice.NORMAL) 1f else system
