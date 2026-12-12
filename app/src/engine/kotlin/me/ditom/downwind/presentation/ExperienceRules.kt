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
