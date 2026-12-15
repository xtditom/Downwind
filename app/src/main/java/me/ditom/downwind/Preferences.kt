package me.ditom.downwind

/*
 * The download and navigation preferences. Like [Appearance], reading never fails: anything missing or unknown is the
 * default, and every default is what the app did before the setting existed. Nothing here holds a link, a name or an
 * identifier, so all of it may be backed up.
 */

internal enum class MediaKindChoice { VIDEO, AUDIO }

/** The quality to start from. It is a preference, not a limit: see `preferredChoice`. */
internal enum class QualityChoice(val height: Int?) {
    AUTOMATIC(null), P2160(2160), P1440(1440), P1080(1080), P720(720), P480(480), P360(360),
}

/** [AUTOMATIC] takes the smoothest rate offered; [STANDARD] takes 30 or lower where there is one. */
internal enum class FrameRateChoice { AUTOMATIC, STANDARD }

internal enum class VideoFileChoice { AUTOMATIC, MP4, WEBM }

internal enum class AudioFileChoice { AUTOMATIC, M4A, OGG }

private inline fun <reified T : Enum<T>> PreferenceReader.choice(key: String, default: T): T =
    string(key)?.let { value -> enumValues<T>().firstOrNull { it.name == value } } ?: default

internal data class DownloadPreferences(
    val kind: MediaKindChoice = MediaKindChoice.VIDEO,
    val quality: QualityChoice = QualityChoice.AUTOMATIC,
    val frameRate: FrameRateChoice = FrameRateChoice.AUTOMATIC,
    val videoFile: VideoFileChoice = VideoFileChoice.AUTOMATIC,
    val audioFile: AudioFileChoice = AudioFileChoice.AUTOMATIC,
    /** Whether a choice this device may not play is passed over, even one of the preferred quality. */
    val avoidUnplayable: Boolean = true,
) {
    companion object {
        const val KIND = "defaultMediaKind"
        const val QUALITY = "preferredQuality"
        const val FRAME_RATE = "preferredFrameRate"
        const val VIDEO_FILE = "preferredVideoFile"
        const val AUDIO_FILE = "preferredAudioFile"
        const val AVOID_UNPLAYABLE = "avoidUnplayablePresets"

        val KEYS = listOf(KIND, QUALITY, FRAME_RATE, VIDEO_FILE, AUDIO_FILE, AVOID_UNPLAYABLE)

        fun read(reader: PreferenceReader) = DownloadPreferences(
            kind = reader.choice(KIND, MediaKindChoice.VIDEO),
            quality = reader.choice(QUALITY, QualityChoice.AUTOMATIC),
            frameRate = reader.choice(FRAME_RATE, FrameRateChoice.AUTOMATIC),
            videoFile = reader.choice(VIDEO_FILE, VideoFileChoice.AUTOMATIC),
            audioFile = reader.choice(AUDIO_FILE, AudioFileChoice.AUTOMATIC),
            avoidUnplayable = reader.flag(AVOID_UNPLAYABLE, true),
        )
    }
}

internal enum class StartScreen { HOME, DOWNLOADS, LAST_USED }

internal enum class DownloadsTabChoice { AUTOMATIC, QUEUE, HISTORY }

internal enum class AfterAddChoice { STAY, OPEN_QUEUE }

internal enum class NavLabelChoice { ICONS_AND_LABELS, ICONS_ONLY }

internal data class NavigationPreferences(
    val start: StartScreen = StartScreen.HOME,
    val downloadsTab: DownloadsTabChoice = DownloadsTabChoice.AUTOMATIC,
    val afterAdd: AfterAddChoice = AfterAddChoice.STAY,
    /** The running-download strip on Home. */
    val strip: Boolean = true,
    val labels: NavLabelChoice = NavLabelChoice.ICONS_AND_LABELS,
) {
    companion object {
        const val START = "startScreen"
        const val DOWNLOADS_TAB = "downloadsOpensOn"
        const val AFTER_ADD = "afterAdd"
        const val STRIP = "homeStrip"
        const val LABELS = "navLabels"
        const val LAST_SCREEN = "lastScreen"

        val KEYS = listOf(START, DOWNLOADS_TAB, AFTER_ADD, STRIP, LABELS, LAST_SCREEN)

        fun read(reader: PreferenceReader) = NavigationPreferences(
            start = reader.choice(START, StartScreen.HOME),
            downloadsTab = reader.choice(DOWNLOADS_TAB, DownloadsTabChoice.AUTOMATIC),
            afterAdd = reader.choice(AFTER_ADD, AfterAddChoice.STAY),
            strip = reader.flag(STRIP, true),
            labels = reader.choice(LABELS, NavLabelChoice.ICONS_AND_LABELS),
        )
    }
}

/** When the app looks for a newer download engine. It never installs one by itself. */
internal enum class UpdateCheckChoice {
    MANUAL, ON_OPEN;

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: MANUAL
    }
}
