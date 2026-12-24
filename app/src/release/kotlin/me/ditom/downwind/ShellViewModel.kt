package me.ditom.downwind

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import me.ditom.downwind.presentation.DownloadsTab
import me.ditom.downwind.presentation.SettingsCategory
import me.ditom.downwind.presentation.SettingsNav

/** The two primary destinations. Extras is a panel over them, not a destination. */
internal enum class Primary { HOME, DOWNLOADS }

/** A full screen opened over the primary destination. */
internal enum class Overlay { NONE, SETTINGS, ABOUT, PRIVACY, LICENSES, APP_UPDATE }

internal enum class AboutSection { PRIVACY, LICENSE, SOURCE }

/** Where the user is. All of it survives recreation and process death. */
internal class ShellViewModel(private val saved: SavedStateHandle) : ViewModel() {
    var primary by mutableStateOf(restore(PRIMARY, Primary.entries) ?: Primary.HOME)
        private set

    /** Null until Downloads has chosen its tab for this visit. */
    var tab by mutableStateOf(restore(TAB, DownloadsTab.entries))
        private set
    var overlay by mutableStateOf(restore(OVERLAY, Overlay.entries) ?: Overlay.NONE)
        private set

    /** The Settings page shown: null is the directory. */
    var settings by mutableStateOf(
        SettingsNav(restore(CATEGORY, SettingsCategory.entries), saved.get<Boolean>(FROM_DIRECTORY) == true),
    )
        private set

    /** The part of About to show first. */
    var section by mutableStateOf(restore(SECTION, AboutSection.entries))
        private set
    var extrasOpen by mutableStateOf(saved.get<Boolean>(EXTRAS) == true)
        private set
    private var legalFromAbout = saved.get<Boolean>(FROM_ABOUT) == true

    /**
     * Applies "Start on" to a fresh start only: once a destination is saved, the screen the user was on is what comes
     * back. A share or a notification tap is handled afterwards and so wins.
     */
    fun start(downloads: Boolean) {
        if (saved.get<String>(PRIMARY) != null) return
        primary = if (downloads) Primary.DOWNLOADS else Primary.HOME
        saved[PRIMARY] = primary.name
    }

    fun openHome() {
        close()
        primary = Primary.HOME.also { saved[PRIMARY] = it.name }
    }

    /**
     * [requested] opens that tab. Without it, entering Downloads picks one from the queue, and a visit already
     * under way keeps the tab the user is on.
     */
    fun openDownloads(requested: DownloadsTab? = null) {
        val entering = primary != Primary.DOWNLOADS
        close()
        primary = Primary.DOWNLOADS.also { saved[PRIMARY] = it.name }
        if (requested != null) selectTab(requested)
        else if (entering) {
            tab = null
            saved[TAB] = null
        }
    }

    fun selectTab(next: DownloadsTab) {
        tab = next
        saved[TAB] = next.name
    }

    /** Settings: the directory, or straight to one page (from Extras or the Status Center), which Back leaves for the screen below. */
    fun openSettings(at: SettingsCategory? = null) = open(Overlay.SETTINGS, at, null)

    /** A page opened from the Settings directory. Back returns to the directory. */
    fun openSettingsPage(page: SettingsCategory) = moveSettings(settings.enter(page))

    /**
     * The About page, or straight to a part of it: Privacy Policy and Licenses are pages of their own, and Source code
     * is the part of About that holds the link. A page opened from About returns to About; from Extras it returns to
     * the screen underneath.
     */
    fun openAbout(at: AboutSection? = null) = when (at) {
        AboutSection.PRIVACY -> open(Overlay.PRIVACY, null, null, fromAbout = false)
        AboutSection.LICENSE -> open(Overlay.LICENSES, null, null, fromAbout = false)
        else -> open(Overlay.ABOUT, null, at)
    }

    /** Privacy Policy, Licenses or App updates, opened from the About page. */
    fun openLegal(page: Overlay) = open(page, null, null, fromAbout = true)

    fun sectionShown() {
        section = null
        saved[SECTION] = null
    }

    fun openExtras() = extras(true)

    fun closeExtras() = extras(false)

    /**
     * Back from a page opened from About returns to About, and from a Settings page opened from the directory
     * returns to the directory; anything else returns to the screen underneath.
     */
    fun closeOverlay() {
        val back = if (overlay == Overlay.SETTINGS) settings.back() else null
        if (back != null) moveSettings(back)
        else if (legalFromAbout && overlay in pagesOfAbout) open(Overlay.ABOUT, null, null)
        else open(Overlay.NONE, null, null)
    }

    private fun moveSettings(next: SettingsNav) {
        settings = next
        saved[CATEGORY] = next.page?.name
        saved[FROM_DIRECTORY] = next.viaDirectory
    }

    private fun open(next: Overlay, at: SettingsCategory?, about: AboutSection?, fromAbout: Boolean = false) {
        legalFromAbout = fromAbout
        saved[FROM_ABOUT] = fromAbout
        extras(false)
        moveSettings(settings.opened(at))
        section = about
        overlay = next
        saved[OVERLAY] = next.name
        saved[SECTION] = about?.name
    }

    /** Leaves any overlay for the primary screen, whatever opened it. */
    private fun close() = open(Overlay.NONE, null, null)

    private fun extras(open: Boolean) {
        extrasOpen = open
        saved[EXTRAS] = open
    }

    private fun <T : Enum<T>> restore(key: String, values: List<T>) =
        values.firstOrNull { it.name == saved.get<String>(key) }

    private companion object {
        val pagesOfAbout = setOf(Overlay.PRIVACY, Overlay.LICENSES, Overlay.APP_UPDATE)
        const val PRIMARY = "primary"
        const val TAB = "downloadsTab"
        const val OVERLAY = "overlay"
        const val CATEGORY = "category"
        const val SECTION = "section"
        const val EXTRAS = "extras"
        const val FROM_ABOUT = "legalFromAbout"
        const val FROM_DIRECTORY = "settingsFromDirectory"
    }
}
