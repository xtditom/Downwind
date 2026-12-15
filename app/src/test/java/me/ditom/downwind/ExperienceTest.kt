package me.ditom.downwind

import me.ditom.downwind.download.ActiveDownload
import me.ditom.downwind.download.DownloadRecord
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.QueueItem
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.engine.AudioCodec
import me.ditom.downwind.engine.VideoCodec
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.presentation.CheckOutcome
import me.ditom.downwind.presentation.DownloadsTab
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.NetworkState
import me.ditom.downwind.presentation.QualityTier
import me.ditom.downwind.presentation.StatusLevel
import me.ditom.downwind.presentation.Tip
import me.ditom.downwind.presentation.UpdateCheckRecord
import me.ditom.downwind.presentation.activeJobCount
import me.ditom.downwind.presentation.averageKbps
import me.ditom.downwind.presentation.container
import me.ditom.downwind.presentation.preferredChoice
import me.ditom.downwind.presentation.defaultTab
import me.ditom.downwind.presentation.details
import me.ditom.downwind.presentation.formatGroups
import me.ditom.downwind.presentation.motionLevel
import me.ditom.downwind.presentation.newerEngine
import me.ditom.downwind.presentation.qualityTier
import me.ditom.downwind.presentation.statusLevel
import me.ditom.downwind.presentation.tipsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExperienceTest {
    private fun video(height: Int, codec: VideoCodec = VideoCodec.H264, fps: Int = 30, recommended: Boolean = true,
        playable: Boolean = true, audio: AudioCodec = AudioCodec.AAC_LC) =
        YouTubeFormat(audio, codec, height, fps, 1000, recommended, playable)

    private val aac = YouTubeFormat(AudioCodec.AAC_LC, bytes = 100)
    private val heAac = YouTubeFormat(AudioCodec.HE_AAC, bytes = 50, recommended = false)
    private val opus = YouTubeFormat(AudioCodec.OPUS, bytes = 90)

    @Test
    fun aMissingOrUnknownPreferenceFallsBackAndNoProfileMeansAsk() {
        assertNull(ExperienceProfile.parse(null))
        assertNull(ExperienceProfile.parse("PRO"))
        assertEquals(ExperienceProfile.FULL, ExperienceProfile.parse("FULL"))
        assertEquals(MotionChoice.SYSTEM, MotionChoice.parse("FAST"))
    }

    @Test
    fun eachProfileShowsItsOwnDetail() {
        val simple = details(ExperienceProfile.SIMPLE)
        assertFalse(simple.codecs || simple.completeList || simple.otherFormats || simple.recommended || simple.technical)
        val advanced = details(ExperienceProfile.ADVANCED)
        assertTrue(advanced.codecs && advanced.otherFormats)
        assertFalse(advanced.completeList || advanced.recommended || advanced.technical)
        val full = details(ExperienceProfile.FULL)
        assertTrue(full.codecs && full.completeList && full.recommended && full.technical)
        assertFalse(full.otherFormats)
    }

    @Test
    fun motionCanOnlyBeReducedBelowWhatTheSystemAllows() {
        for (choice in MotionChoice.entries - MotionChoice.NORMAL) {
            assertEquals(MotionLevel.NONE, motionLevel(choice, systemAnimations = false))
        }
        assertEquals(MotionLevel.FULL, motionLevel(MotionChoice.NORMAL, false))
        assertEquals(MotionLevel.FULL, motionLevel(MotionChoice.NORMAL, true))
        assertEquals(MotionLevel.FULL, motionLevel(MotionChoice.SYSTEM, true))
        assertEquals(MotionLevel.REDUCED, motionLevel(MotionChoice.REDUCED, true))
        assertEquals(MotionLevel.NONE, motionLevel(MotionChoice.OFF, true))
    }

    @Test
    fun qualityNamesFollowTheRealHeight() {
        assertEquals(
            listOf(QualityTier.LOW, QualityTier.SD, QualityTier.HD, QualityTier.FHD, QualityTier.QHD, QualityTier.UHD),
            listOf(360, 480, 720, 1080, 1440, 2160).map(::qualityTier),
        )
        assertEquals(listOf("MP4", "WebM", "M4A", "OGG"),
            listOf(video(720), video(720, VideoCodec.VP9, audio = AudioCodec.OPUS), aac, opus).map(::container))
    }

    @Test
    fun groupsRunFromTheHighestQualityWithAudioLastAndRecommendedFirst() {
        val av1 = video(1080, VideoCodec.AV1, recommended = false)
        val h264 = video(1080)
        val groups = formatGroups(listOf(video(360), av1, h264, video(1080, fps = 60), heAac, aac, opus))
        assertEquals(listOf(1080, 1080, 360, null), groups.map { it.height })
        assertEquals(listOf(60, 0, 0, 0), groups.map { it.frameRate })
        assertEquals(listOf(h264, av1), groups[1].choices)
        assertEquals(listOf(aac, opus, heAac), groups.last().choices)
    }

    @Test
    fun aKeptAlternativeStaysInSightInACuratedList() {
        val av1 = video(1080, VideoCodec.AV1, recommended = false)
        val group = formatGroups(listOf(video(1080), av1)).single()
        assertEquals(listOf(video(1080)), group.listed(false, emptyList()))
        assertEquals(listOf(video(1080), av1), group.listed(false, listOf(av1)))
        // A quality with nothing recommended still lists one choice.
        assertEquals(listOf(av1), formatGroups(listOf(av1)).single().listed(false, emptyList()))
    }

    @Test
    fun theDefaultIsTheHighestPlayableVideo() {
        val hd = video(720)
        val fhd = video(1080)
        val fhd60 = video(1080, fps = 60)
        val uhd = video(2160)
        val default = DownloadPreferences()
        assertEquals(uhd, preferredChoice(listOf(video(144), hd, fhd, uhd, aac), default))
        assertEquals(fhd60, preferredChoice(listOf(fhd, fhd60), default))
        assertEquals(hd, preferredChoice(listOf(hd, video(1080, playable = false)), default))
        assertEquals(video(2880), preferredChoice(listOf(video(2160), video(2880)), default))
    }

    @Test
    fun theDefaultLeavesNothingSelectedWhenNoVideoIsPlayableAndAnAudioOnlyListingStillChooses() {
        val hd = video(720, playable = false)
        val default = DownloadPreferences()
        assertNull(preferredChoice(listOf(video(360, playable = false), hd, aac), default))
        assertEquals(hd, preferredChoice(listOf(video(360, playable = false), hd, aac), default.copy(avoidUnplayable = false)))
        assertEquals(aac, preferredChoice(listOf(heAac, aac, opus), default))
        assertNull(preferredChoice(emptyList(), default))
    }

    @Test
    fun averageBitrateNeedsAKnownDuration() {
        assertEquals(800L, averageKbps(1_000_000, 10))
        assertNull(averageKbps(1_000_000, null))
        assertNull(averageKbps(1_000_000, 0))
    }

    private fun item(id: String, phase: JobPhase) = QueueItem(
        DownloadRecord(id, 0, "jNQXAC9IVRw", "aac-lc.m4a", "t", "n.m4a", "audio/mp4", emptyList(), phase), 0,
    )

    @Test
    fun downloadsOpensTheQueueWhileItHoldsAnythingOtherwiseHistory() {
        assertEquals(DownloadsTab.HISTORY, defaultTab(QueueState(ready = true)))
        JobPhase.entries.forEach {
            assertEquals(DownloadsTab.QUEUE, defaultTab(QueueState(ready = true, items = listOf(item("a", it)))))
        }
    }

    @Test
    fun theDockCountsTheRunningAndWaitingJobs() {
        val items = listOf(item("a", JobPhase.QUEUED), item("b", JobPhase.QUEUED), item("c", JobPhase.FAILED))
        assertEquals(2, activeJobCount(QueueState(items = items)))
        assertEquals(2, activeJobCount(QueueState(items = items, activeJobs = listOf(ActiveDownload("a", "t")))))
        assertEquals(0, activeJobCount(QueueState(items = listOf(item("c", JobPhase.PAUSED)))))
    }

    private fun check(outcome: CheckOutcome, version: String? = null) = UpdateCheckRecord(1, outcome, version)

    private fun level(
        network: NetworkState = NetworkState.VALIDATED, checking: Boolean = false, changing: Boolean = false,
        installed: String? = "2026.11.23", last: UpdateCheckRecord? = null,
    ) = statusLevel(network, checking, changing, installed, last)

    @Test
    fun theStatusNeverClaimsMoreThanIsKnown() {
        assertEquals(StatusLevel.READY, level())
        assertEquals(StatusLevel.CHECKING, level(checking = true, network = NetworkState.NONE))
        assertEquals(StatusLevel.PROBLEM, level(network = NetworkState.NONE))
        assertEquals(StatusLevel.ATTENTION, level(network = NetworkState.UNVALIDATED))
        assertEquals(StatusLevel.ATTENTION, level(changing = true))
        assertEquals(StatusLevel.ATTENTION, level(last = check(CheckOutcome.FAILED)))
        assertEquals(StatusLevel.ATTENTION, level(last = check(CheckOutcome.NEWER_AVAILABLE, "2026.12.01")))
        assertEquals(StatusLevel.UNKNOWN, level(network = NetworkState.UNKNOWN))
        assertEquals(StatusLevel.READY, level(last = check(CheckOutcome.NEWER_AVAILABLE, "2026.11.23")))
    }

    @Test
    fun aFoundUpdateCountsOnlyWhileItIsNewerThanTheEngineInUse() {
        val found = check(CheckOutcome.NEWER_AVAILABLE, "2026.12.01")
        assertEquals("2026.12.01", newerEngine(found, null))
        assertNull(newerEngine(found, "2026.12.01"))
        assertNull(newerEngine(check(CheckOutcome.NEWER_AVAILABLE, "latest"), null))
        assertNull(newerEngine(check(CheckOutcome.NO_NEWER), null))
    }

    @Test
    fun eachProfileSeesOnlyTipsAboutWhatItShows() {
        assertTrue(Tip.entries.all { it.profiles.isNotEmpty() })
        assertTrue(Tip.ALL_FORMATS in tipsFor(ExperienceProfile.SIMPLE))
        assertFalse(Tip.STREAM_DETAILS in tipsFor(ExperienceProfile.ADVANCED))
        assertFalse(Tip.ALL_FORMATS in tipsFor(ExperienceProfile.FULL))
    }
}
