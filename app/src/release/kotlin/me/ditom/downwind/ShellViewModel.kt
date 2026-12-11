package me.ditom.downwind

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import me.ditom.downwind.presentation.DownloadsTab

/** The two primary destinations. Extras is a panel over them, not a destination. */
internal enum class Primary { HOME, DOWNLOADS }

/** A full screen opened over the primary destination. */
internal enum class Overlay { NONE, SETTINGS, ABOUT }

internal enum class SettingsCategory { APPEARANCE, EXPERIENCE, ENGINE }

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

    /** The part of Settings or About to show first. */
    var category by mutableStateOf(restore(CATEGORY, SettingsCategory.entries))
        private set
    var section by mutableStateOf(restore(SECTION, AboutSection.entries))
        private set
    var extrasOpen by mutableStateOf(saved.get<Boolean>(EXTRAS) == true)
        private set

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

    fun openSettings(at: SettingsCategory? = null) = open(Overlay.SETTINGS, at, null)

    fun openAbout(at: AboutSection? = null) = open(Overlay.ABOUT, null, at)

    /** The requested category was scrolled to. */
    fun categoryShown() {
        category = null
        saved[CATEGORY] = null
    }

    fun sectionShown() {
        section = null
        saved[SECTION] = null
    }

    fun openExtras() = extras(true)

    fun closeExtras() = extras(false)

    fun closeOverlay() = open(Overlay.NONE, null, null)

    private fun open(next: Overlay, at: SettingsCategory?, about: AboutSection?) {
        extras(false)
        category = at
        section = about
        overlay = next
        saved[OVERLAY] = next.name
        saved[CATEGORY] = at?.name
        saved[SECTION] = about?.name
    }

    private fun close() = closeOverlay()

    private fun extras(open: Boolean) {
        extrasOpen = open
        saved[EXTRAS] = open
    }

    private fun <T : Enum<T>> restore(key: String, values: List<T>) =
        values.firstOrNull { it.name == saved.get<String>(key) }

    private companion object {
        const val PRIMARY = "primary"
        const val TAB = "downloadsTab"
        const val OVERLAY = "overlay"
        const val CATEGORY = "category"
        const val SECTION = "section"
        const val EXTRAS = "extras"
    }
}
