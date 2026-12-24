package me.ditom.downwind

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import me.ditom.downwind.download.MAX_CONCURRENT_JOBS
import me.ditom.downwind.ui.theme.ColorMath

/** How much detail the screens show. Every profile has the same features. */
internal enum class ExperienceProfile {
    SIMPLE, ADVANCED, FULL;

    companion object {
        /** Null means not chosen yet, so the app asks once. */
        fun parse(value: String?) = entries.firstOrNull { it.name == value }
    }
}

/** The stored limit on simultaneous downloads; anything unreadable or outside 1..[MAX_CONCURRENT_JOBS] is the default, 1. */
internal fun parseConcurrentDownloads(stored: Int?): Int = stored?.takeIf { it in 1..MAX_CONCURRENT_JOBS } ?: 1

/** How a quality is named once the preference and the profile are resolved: friendly badges or plain text. */
internal enum class Terminology { FRIENDLY, TECHNICAL }

/** What the user asked for under Quality presentation. */
internal enum class QualityPresentation {
    AUTOMATIC, FRIENDLY_BADGES, NORMAL_TEXT;

    companion object {
        /**
         * The stored choice, or, where there is none, what the earlier Quality names setting meant ([legacy]):
         * friendly names were badges, technical names normal text. Never chosen, or unreadable, is Automatic.
         */
        fun parse(value: String?, legacy: String?) = entries.firstOrNull { it.name == value } ?: when (legacy) {
            Terminology.FRIENDLY.name -> FRIENDLY_BADGES
            Terminology.TECHNICAL.name -> NORMAL_TEXT
            else -> AUTOMATIC
        }
    }
}

/** What the user asked for. The system's own animation setting applies on top of every choice but [NORMAL]. */
internal enum class MotionChoice {
    SYSTEM, NORMAL, REDUCED, OFF;

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

/**
 * The app's settings, observable from Compose. They live in `shared_prefs/preferences.xml`, the only file the
 * backup rules include, so nothing private may be stored here. Use from the main thread.
 */
internal class AppPreferences(private val stored: SharedPreferences) {
    private var appearanceState by mutableStateOf(Appearance.read(Reader(stored)))
    private var profileState by mutableStateOf(ExperienceProfile.parse(stored.getString(PROFILE, null)))
    private var alphaNoticeState by mutableIntStateOf(stored.getInt(ALPHA_NOTICE, 0))
    private var presentationState by mutableStateOf(
        Reader(stored).let { QualityPresentation.parse(it.string(PRESENTATION), it.string(LEGACY_TERMINOLOGY)) },
    )
    private var motionState by mutableStateOf(MotionChoice.parse(stored.getString(MOTION, null)))
    private var tipsState by mutableStateOf(stored.getBoolean(TIPS, true))
    private var hapticsState by mutableStateOf(readFlag(HAPTICS, true))
    private var thumbnailsState by mutableStateOf(readFlag(THUMBNAILS, true))
    private var downloadsState by mutableStateOf(DownloadPreferences.read(Reader(stored)))
    private var navigationState by mutableStateOf(NavigationPreferences.read(Reader(stored)))
    private var notifyState by mutableStateOf(readFlag(NOTIFY_COMPLETED, true))
    private var concurrentState by mutableStateOf(parseConcurrentDownloads(readNumber(CONCURRENT_DOWNLOADS)))
    private var keepOnDeleteState by mutableStateOf(readFlag(KEEP_ON_DELETE, false))
    private var updateCheckState by mutableStateOf(UpdateCheckChoice.parse(Reader(stored).string(UPDATE_CHECK)))
    private var appUpdateCheckState by mutableStateOf(readFlag(APP_UPDATE_CHECK, true))

    /** Theme, accent, typography and density. Change it with [changeAppearance]; [resetAppearance] restores defaults. */
    val appearance: Appearance get() = appearanceState

    fun changeAppearance(change: (Appearance) -> Appearance) {
        val old = appearanceState
        val new = change(old)
        if (new == old) return
        appearanceState = new
        stored.edit {
            if (new.theme != old.theme) putString(Appearance.THEME, new.theme.name)
            if (new.accent != old.accent) putString(Appearance.ACCENT, new.accent.name)
            if (new.customAccent != old.customAccent) {
                val custom = new.customAccent
                if (custom == null) remove(Appearance.ACCENT_CUSTOM) else putString(Appearance.ACCENT_CUSTOM, ColorMath.toHex(custom))
            }
            if (new.dynamicColor != old.dynamicColor) putBoolean(Appearance.DYNAMIC_COLOR, new.dynamicColor)
            if (new.gradients != old.gradients) putBoolean(Appearance.GRADIENTS, new.gradients)
            if (new.typography != old.typography) putString(Appearance.TYPOGRAPHY, new.typography.name)
            if (new.density != old.density) putString(Appearance.DENSITY, new.density.name)
            if (new.systemDark != old.systemDark) putString(Appearance.SYSTEM_DARK, new.systemDark.name)
            if (new.surface != old.surface) putString(Appearance.SURFACE, new.surface.name)
            if (new.contrast != old.contrast) putString(Appearance.CONTRAST, new.contrast.name)
            if (new.textSize != old.textSize) putString(Appearance.TEXT_SIZE, new.textSize.name)
        }
    }

    /** Removes only the appearance keys. The profile, quality presentation, motion, tips, queue and history are untouched. */
    fun resetAppearance() {
        appearanceState = Appearance()
        stored.edit { Appearance.KEYS.forEach { remove(it) } }
    }

    /**
     * Restores the experience defaults: Simple (the recommended profile, so onboarding stays complete), Automatic presentation,
     * system motion, haptics, tips and thumbnails on, and the navigation defaults. Only these keys change; appearance,
     * download preferences, queue, history and the engine are untouched.
     */
    fun resetExperience() {
        profileState = ExperienceProfile.SIMPLE
        presentationState = QualityPresentation.AUTOMATIC
        motionState = MotionChoice.SYSTEM
        tipsState = true
        hapticsState = true
        thumbnailsState = true
        navigationState = NavigationPreferences()
        stored.edit {
            putString(PROFILE, ExperienceProfile.SIMPLE.name)
            EXPERIENCE_KEYS.forEach { remove(it) }
        }
    }

    /** What a new listing starts with selected. */
    val downloads: DownloadPreferences get() = downloadsState

    fun changeDownloads(change: (DownloadPreferences) -> DownloadPreferences) {
        val new = change(downloadsState)
        if (new == downloadsState) return
        downloadsState = new
        stored.edit {
            putString(DownloadPreferences.KIND, new.kind.name)
            putString(DownloadPreferences.QUALITY, new.quality.name)
            putString(DownloadPreferences.FRAME_RATE, new.frameRate.name)
            putString(DownloadPreferences.VIDEO_FILE, new.videoFile.name)
            putString(DownloadPreferences.AUDIO_FILE, new.audioFile.name)
            putBoolean(DownloadPreferences.AVOID_UNPLAYABLE, new.avoidUnplayable)
        }
    }

    /** Whether a saved file is announced by a notification. Progress and failures are always shown. */
    var notifyCompleted: Boolean
        get() = notifyState
        set(value) {
            notifyState = value
            stored.edit { putBoolean(NOTIFY_COMPLETED, value) }
        }

    /**
     * How many downloads may run at once: 1 (the default) or up to [MAX_CONCURRENT_JOBS]. The queue applies it on
     * the next change; a lower value never stops a download that is running.
     */
    var concurrentDownloads: Int
        get() = concurrentState
        set(value) {
            val checked = parseConcurrentDownloads(value)
            concurrentState = checked
            stored.edit { putInt(CONCURRENT_DOWNLOADS, checked) }
        }

    /** Removes only the download and notification preferences. */
    fun resetPreferences() {
        downloadsState = DownloadPreferences()
        concurrentState = 1
        notifyState = true
        stored.edit { PREFERENCE_KEYS.forEach { remove(it) } }
    }

    /** Where the app opens and moves to. */
    val navigation: NavigationPreferences get() = navigationState

    fun changeNavigation(change: (NavigationPreferences) -> NavigationPreferences) {
        val new = change(navigationState)
        if (new == navigationState) return
        navigationState = new
        stored.edit {
            putString(NavigationPreferences.START, new.start.name)
            putString(NavigationPreferences.DOWNLOADS_TAB, new.downloadsTab.name)
            putString(NavigationPreferences.AFTER_ADD, new.afterAdd.name)
            putBoolean(NavigationPreferences.STRIP, new.strip)
            putString(NavigationPreferences.LABELS, new.labels.name)
        }
    }

    /** The primary destination last shown, for "Last used". Not a setting of its own. */
    var lastScreen: String?
        get() = Reader(stored).string(NavigationPreferences.LAST_SCREEN)
        set(value) = stored.edit { putString(NavigationPreferences.LAST_SCREEN, value) }

    /** The initial state of "Keep in history for redownload" when deleting a saved file. */
    var keepOnDelete: Boolean
        get() = keepOnDeleteState
        set(value) {
            keepOnDeleteState = value
            stored.edit { putBoolean(KEEP_ON_DELETE, value) }
        }

    var updateCheck: UpdateCheckChoice
        get() = updateCheckState
        set(value) {
            updateCheckState = value
            stored.edit { putString(UPDATE_CHECK, value.name) }
        }

    /**
     * Whether opening the app may look for a newer Downwind, once a day. On by default; downloading and installing are
     * always asked. No reset turns it back on after it was turned off.
     */
    var appUpdateCheck: Boolean
        get() = appUpdateCheckState
        set(value) {
            appUpdateCheckState = value
            stored.edit { putBoolean(APP_UPDATE_CHECK, value) }
        }

    var theme: ThemeChoice
        get() = appearanceState.theme
        set(value) = changeAppearance { it.copy(theme = value) }

    /**
     * The number of the Alpha notice wording the person accepted, 0 before any. No reset clears it: it is a record of
     * what was acknowledged, not a setting ([me.ditom.downwind.presentation.AlphaNotice]).
     */
    var alphaNoticeAccepted: Int
        get() = alphaNoticeState
        set(value) {
            alphaNoticeState = value
            stored.edit { putInt(ALPHA_NOTICE, value) }
        }

    /** Null until the user picks one on the welcome screen. */
    var profile: ExperienceProfile?
        get() = profileState
        set(value) {
            profileState = value
            stored.edit { if (value == null) remove(PROFILE) else putString(PROFILE, value.name) }
        }

    /** Reading migrates the earlier setting without writing; the first choice made here replaces it. */
    var qualityPresentation: QualityPresentation
        get() = presentationState
        set(value) {
            presentationState = value
            stored.edit {
                putString(PRESENTATION, value.name)
                remove(LEGACY_TERMINOLOGY)
            }
        }

    var motion: MotionChoice
        get() = motionState
        set(value) {
            motionState = value
            stored.edit { putString(MOTION, value.name) }
        }

    var tips: Boolean
        get() = tipsState
        set(value) {
            tipsState = value
            stored.edit { putBoolean(TIPS, value) }
        }

    /** Haptic feedback. Android's own touch-feedback setting still decides whether the phone vibrates. */
    var haptics: Boolean
        get() = hapticsState
        set(value) {
            hapticsState = value
            stored.edit { putBoolean(HAPTICS, value) }
        }

    /**
     * Show each video's picture, fetched from YouTube's image server. On by default, in every profile. It is an
     * experience setting, so Reset appearance leaves it alone.
     */
    var thumbnails: Boolean
        get() = thumbnailsState
        set(value) {
            thumbnailsState = value
            stored.edit { putBoolean(THUMBNAILS, value) }
        }

    private fun readFlag(key: String, default: Boolean) = Reader(stored).flag(key, default)

    private fun readNumber(key: String): Int? = try {
        if (stored.contains(key)) stored.getInt(key, 0) else null
    } catch (_: ClassCastException) {
        null
    }

    private class Reader(private val stored: SharedPreferences) : PreferenceReader {
        override fun string(key: String) = try {
            stored.getString(key, null)
        } catch (_: ClassCastException) {
            null
        }

        override fun flag(key: String, default: Boolean) = try {
            stored.getBoolean(key, default)
        } catch (_: ClassCastException) {
            default
        }
    }

    companion object {
        const val FILE = "preferences"
        private const val PROFILE = "profile"
        private const val ALPHA_NOTICE = "alphaNoticeAccepted"
        private const val PRESENTATION = "quality_presentation"
        /** The earlier Quality names setting, only read to migrate it. */
        private const val LEGACY_TERMINOLOGY = "terminology"
        private const val MOTION = "motion"
        private const val TIPS = "tips"
        private const val HAPTICS = "haptics"
        private const val THUMBNAILS = "thumbnails"
        private const val NOTIFY_COMPLETED = "notifyCompleted"
        private const val CONCURRENT_DOWNLOADS = "concurrentDownloads"
        private const val KEEP_ON_DELETE = "keepOnDelete"
        private const val UPDATE_CHECK = "updateCheck"
        private const val APP_UPDATE_CHECK = "appUpdateCheck"
        /** What **Reset experience** removes (each returns to its default); the profile is rewritten as Simple instead. */
        val EXPERIENCE_KEYS =
            listOf(PRESENTATION, LEGACY_TERMINOLOGY, MOTION, TIPS, HAPTICS, THUMBNAILS) + NavigationPreferences.KEYS
        /** What **Reset preferences** removes. */
        val PREFERENCE_KEYS = DownloadPreferences.KEYS + NOTIFY_COMPLETED + CONCURRENT_DOWNLOADS
        private var instance: AppPreferences? = null

        fun get(context: Context) = instance ?: AppPreferences(
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE),
        ).also { instance = it }
    }
}
