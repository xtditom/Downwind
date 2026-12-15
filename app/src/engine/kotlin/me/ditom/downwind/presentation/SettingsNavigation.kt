package me.ditom.downwind.presentation

/**
 * The pages of Settings, in directory order. The directory lists every entry, so a new page appears there without further
 * work; Extras lists only those with [inExtras].
 */
internal enum class SettingsCategory(val inExtras: Boolean) {
    APPEARANCE(true), PREFERENCES(true), EXPERIENCE(true), FILES(true), ENGINE(false), SUPPORT(false),
}

/**
 * Where Settings is. [page] is null for the directory. [viaDirectory] says the page was opened from the directory, so Back
 * returns there; a page opened straight from Extras or the Status Center has Back leave Settings for the screen below.
 */
internal data class SettingsNav(val page: SettingsCategory? = null, val viaDirectory: Boolean = false) {
    /** Settings opened from outside: the directory, or straight to [page]. */
    fun opened(page: SettingsCategory?) = SettingsNav(page, viaDirectory = false)

    /** A page chosen in the directory. */
    fun enter(page: SettingsCategory) = SettingsNav(page, viaDirectory = true)

    /** What Back shows next, or null when Back leaves Settings. */
    fun back(): SettingsNav? = if (page != null && viaDirectory) SettingsNav() else null
}
