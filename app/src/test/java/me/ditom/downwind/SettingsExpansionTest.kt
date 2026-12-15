package me.ditom.downwind

import java.io.File
import me.ditom.downwind.download.DownloadHistory
import me.ditom.downwind.download.HistoryEntry
import me.ditom.downwind.download.HistoryEvent
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.presentation.DownloadsTab
import me.ditom.downwind.presentation.NetworkKind
import me.ditom.downwind.presentation.NetworkSnapshot
import me.ditom.downwind.presentation.NetworkState
import me.ditom.downwind.presentation.automaticCheckDue
import me.ditom.downwind.presentation.defaultTab
import me.ditom.downwind.presentation.startsOnDownloads
import me.ditom.downwind.presentation.stripVisible
import me.ditom.downwind.presentation.Notices
import me.ditom.downwind.presentation.announcesResult
import me.ditom.downwind.presentation.collapsesFormatOptions
import me.ditom.downwind.presentation.showsTransferDetail
import me.ditom.downwind.presentation.collapsesComponents
import me.ditom.downwind.presentation.engineComponents
import me.ditom.downwind.presentation.showsComponentDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Preferences and their store, notification rules, clearing History and the engine's component list. */
class SettingsExpansionTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun id(n: Int) = "00000000-0000-0000-0000-%012d".format(n)

    private fun entry(n: Int) = HistoryEntry(
        id(n), "jNQXAC9IVRw", "h264-240p", "Sample $n", "video/mp4", "sample-$n.mp4", 10, 1_000L + n,
        "content://media/external/downloads/$n", true,
    )

    @Test
    fun anInstallationWithoutTheNewKeysBehavesAsBefore() {
        val preferences = AppPreferences(FakeStore())
        assertEquals(DownloadPreferences(), preferences.downloads)
        assertEquals(NavigationPreferences(), preferences.navigation)
        assertTrue(preferences.notifyCompleted)
        assertFalse(preferences.keepOnDelete)
        assertEquals(UpdateCheckChoice.MANUAL, preferences.updateCheck)
    }

    @Test
    fun unknownAndWronglyTypedValuesAreTheDefaults() {
        val values = (DownloadPreferences.KEYS + NavigationPreferences.KEYS).associateWith<String, Any> { "LATER_CHOICE" }
        val preferences = AppPreferences(FakeStore(values + ("notifyCompleted" to "no") + ("keepOnDelete" to 1)))
        assertEquals(DownloadPreferences(), preferences.downloads)
        assertEquals(NavigationPreferences(), preferences.navigation)
        assertTrue(preferences.notifyCompleted)
        assertFalse(preferences.keepOnDelete)
    }

    @Test
    fun choicesAreStoredAndEachResetRemovesOnlyItsOwn() {
        val store = FakeStore()
        val chosen = DownloadPreferences(
            MediaKindChoice.AUDIO, QualityChoice.P720, FrameRateChoice.STANDARD, VideoFileChoice.WEBM, AudioFileChoice.OGG,
            avoidUnplayable = false,
        )
        val navigation = NavigationPreferences(
            StartScreen.LAST_USED, DownloadsTabChoice.HISTORY, AfterAddChoice.OPEN_QUEUE, false, NavLabelChoice.ICONS_ONLY,
        )
        AppPreferences(store).apply {
            changeDownloads { chosen }
            changeNavigation { navigation }
            notifyCompleted = false
            keepOnDelete = true
            updateCheck = UpdateCheckChoice.ON_OPEN
            changeAppearance { it.copy(textSize = TextSizeChoice.LARGER) }
        }
        val reread = AppPreferences(store)
        assertEquals(chosen, reread.downloads)
        assertEquals(navigation, reread.navigation)

        reread.resetPreferences()
        assertEquals(DownloadPreferences(), reread.downloads)
        assertTrue(reread.notifyCompleted)
        assertEquals(navigation, reread.navigation)

        reread.changeDownloads { chosen }
        reread.resetExperience()
        assertEquals(NavigationPreferences(), reread.navigation)
        assertEquals(chosen, reread.downloads)
        reread.resetAppearance()
        assertEquals(chosen, reread.downloads)
        assertTrue(reread.keepOnDelete)
        assertEquals(UpdateCheckChoice.ON_OPEN, reread.updateCheck)
    }

    @Test
    fun switchingProfileChangesNoDownloadPreference() {
        val preferences = AppPreferences(FakeStore())
        preferences.changeDownloads { it.copy(quality = QualityChoice.P480) }
        for (profile in ExperienceProfile.entries) preferences.profile = profile
        assertEquals(QualityChoice.P480, preferences.downloads.quality)
    }

    @Test
    fun onlySavedFileNotificationsCanBeTurnedOff() {
        assertFalse(announcesResult(saved = true, notifyCompleted = false))
        assertTrue(announcesResult(saved = false, notifyCompleted = false))
        assertTrue(announcesResult(saved = true, notifyCompleted = true))
        assertEquals(listOf(false, true, true), ExperienceProfile.entries.map(::showsTransferDetail))
        assertEquals(listOf(true, false, false), ExperienceProfile.entries.map(::collapsesFormatOptions))
    }

    @Test
    fun theStartScreenAndTabFollowTheChoice() {
        assertEquals(listOf(false, true, false), StartScreen.entries.map { startsOnDownloads(it, null) })
        assertTrue(startsOnDownloads(StartScreen.LAST_USED, "DOWNLOADS"))
        assertFalse(startsOnDownloads(StartScreen.LAST_USED, "HOME"))
        assertFalse(startsOnDownloads(StartScreen.HOME, "DOWNLOADS"))
        val empty = QueueState(ready = true)
        assertEquals(DownloadsTab.HISTORY, defaultTab(empty))
        assertEquals(DownloadsTab.QUEUE, defaultTab(empty, DownloadsTabChoice.QUEUE))
        assertEquals(DownloadsTab.HISTORY, defaultTab(empty, DownloadsTabChoice.HISTORY))
        assertFalse(stripVisible(true, destinationsShown = true, queueOnScreen = false, turnedOff = true))
    }

    @Test
    fun anAutomaticCheckIsOptInDailyAndOnlyWhenPossible() {
        val online = NetworkSnapshot(NetworkState.VALIDATED, NetworkKind.WIFI)
        val day = 24 * 60 * 60 * 1000L
        fun due(
            choice: UpdateCheckChoice = UpdateCheckChoice.ON_OPEN, network: NetworkSnapshot = online,
            busy: Boolean = false, last: Long? = null,
        ) = automaticCheckDue(choice, network, busy, last, 10 * day)
        assertTrue(due())
        assertFalse(due(choice = UpdateCheckChoice.MANUAL))
        assertFalse(due(network = NetworkSnapshot(NetworkState.UNVALIDATED, NetworkKind.WIFI)))
        assertFalse(due(network = NetworkSnapshot.NONE))
        assertFalse(due(busy = true))
        assertFalse(due(last = 10 * day - 1))
        assertTrue(due(last = 9 * day))
        // A clock set back must not stop checks until it catches up.
        assertTrue(due(last = 11 * day))
    }

    @Test
    fun clearingHistoryRemovesTheRecordsAndExplainsEachOne() {
        val root = folder.newFolder()
        val saved = folder.newFile("sample-1.mp4")
        val history = DownloadHistory(root)
        history.add(entry(1))
        history.add(entry(2))
        assertEquals(0, history.clear())
        assertTrue(history.list().isEmpty())
        assertTrue(saved.exists())
        assertEquals(2, history.recentEvents(10).count { " ${HistoryEvent.CLEARED.name} " in it })
        // A cleared entry is accounted for, not reported as vanished.
        assertEquals(0, history.audit().unexplained)
    }

    @Test
    fun anUnreadableEntryIsLeftAndLaterEntriesAreRecorded() {
        val root = folder.newFolder()
        val damaged = File(root, id(9) + ".properties").apply { writeText("version=7") }
        val history = DownloadHistory(root)
        history.add(entry(1))
        assertEquals(0, history.clear())
        assertTrue(damaged.exists())
        history.add(entry(3))
        assertEquals(listOf(id(3)), history.list().map { it.id })
    }

    @Test
    fun componentsFollowTheBundledRecord() {
        val bundled = engineComponents("2026.11.23", updated = false)
        assertEquals(Notices.bundled.count { it.version != null }, bundled.size)
        assertTrue(bundled.all { it.version != null })
        assertEquals("8.1.4", bundled.single { it.name == "FFmpeg and FFprobe" }.version)
    }

    @Test
    fun anInstalledUpdateChangesOnlyTheEngineAndItsScripts() {
        val updated = engineComponents("2027.01.01", updated = true).associate { it.name to it.version }
        val bundled = engineComponents("2026.11.23", updated = false).associate { it.name to it.version }
        assertEquals("2027.01.01", updated["yt-dlp"])
        assertNull(updated["yt-dlp-ejs"])
        for (name in bundled.keys - setOf("yt-dlp", "yt-dlp-ejs")) assertEquals(bundled[name], updated[name])
    }

    @Test
    fun componentDepthFollowsTheProfile() {
        assertEquals(listOf(true, false, false), ExperienceProfile.entries.map(::collapsesComponents))
        assertEquals(listOf(false, false, true), ExperienceProfile.entries.map(::showsComponentDetail))
    }
}
