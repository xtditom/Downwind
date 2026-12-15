package me.ditom.downwind

import me.ditom.downwind.engine.AudioCodec
import me.ditom.downwind.engine.VideoCodec
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.namedFrameRate
import me.ditom.downwind.presentation.Disclosure
import me.ditom.downwind.presentation.KeptVariants
import me.ditom.downwind.presentation.OptionCount
import me.ditom.downwind.presentation.QualityTier
import me.ditom.downwind.presentation.ReviewLayout
import me.ditom.downwind.presentation.RowFact
import me.ditom.downwind.presentation.audioNamesCodec
import me.ditom.downwind.presentation.choiceForKind
import me.ditom.downwind.presentation.preferredChoice
import me.ditom.downwind.presentation.details
import me.ditom.downwind.presentation.formatGroups
import me.ditom.downwind.presentation.fpsBadge
import me.ditom.downwind.presentation.homeBadge
import me.ditom.downwind.presentation.isCurated
import me.ditom.downwind.presentation.listedCount
import me.ditom.downwind.presentation.listingDetails
import me.ditom.downwind.presentation.marksRecommended
import me.ditom.downwind.presentation.offersAllDownloads
import me.ditom.downwind.presentation.optionCount
import me.ditom.downwind.presentation.qualityStyle
import me.ditom.downwind.presentation.redownloadChoice
import me.ditom.downwind.presentation.reviewLayout
import me.ditom.downwind.presentation.rowFacts
import me.ditom.downwind.presentation.showsAllowedNote
import me.ditom.downwind.presentation.sizeBelowName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which choices each profile lists, what a row says about them, and how the presentation preference is read. */
class FormatSelectionTest {
    private fun video(
        height: Int, codec: VideoCodec = VideoCodec.H264, fps: Int = 30, recommended: Boolean = true,
        playable: Boolean = true, audio: AudioCodec = AudioCodec.AAC_LC,
    ) = YouTubeFormat(audio, codec, height, fps, 1000, recommended, playable)

    private val aac = YouTubeFormat(AudioCodec.AAC_LC, bytes = 100)
    private val heAac = YouTubeFormat(AudioCodec.HE_AAC, bytes = 50, recommended = false)
    private val opus = YouTubeFormat(AudioCodec.OPUS, bytes = 90)

    private val h264 = video(1080)
    private val h264He = video(1080, recommended = false, audio = AudioCodec.HE_AAC)
    private val vp9 = video(1080, VideoCodec.VP9, recommended = false, audio = AudioCodec.OPUS)
    private val av1 = video(1080, VideoCodec.AV1, recommended = false)
    private val all = listOf(av1, h264He, heAac, vp9, aac, h264, opus)

    private val simple = details(ExperienceProfile.SIMPLE)
    private val advanced = details(ExperienceProfile.ADVANCED)
    private val full = details(ExperienceProfile.FULL)

    private fun listed(formats: List<YouTubeFormat>, complete: Boolean, kept: List<YouTubeFormat> = emptyList()) =
        formatGroups(formats).flatMap { it.listed(complete, kept) }

    @Test
    fun badgesStartAtSdAndTheHigherFrameRatesOnly() {
        assertNull(homeBadge(360))
        assertEquals(
            listOf(QualityTier.SD, QualityTier.HD, QualityTier.FHD, QualityTier.QHD, QualityTier.UHD),
            listOf(480, 720, 1080, 1440, 2160).map(::homeBadge),
        )
        assertEquals(listOf(48, 50, 60), listOf(48, 50, 60).map(::fpsBadge))
        for (fps in listOf(0, 24, 25, 30, 59, 120)) assertNull(fpsBadge(fps))
    }

    @Test
    fun theNotationKeepsTheHigherFrameRate() {
        assertEquals("720p60-aac-lc.mp4", video(720, fps = 60).filenameSuffix)
        assertEquals("720p-aac-lc.mp4", video(720, fps = 25).filenameSuffix)
    }

    @Test
    fun everyNamedFrameRateStaysItsOwnChoice() {
        assertEquals(listOf(0, 0, 0, 48, 50, 60), listOf(15, 25, 30, 48, 50, 60).map(::namedFrameRate))
        val rates = listOf(30, 48, 50, 60).map { video(1080, fps = it) }
        val groups = formatGroups(rates)
        assertEquals(listOf(60, 50, 48, 0), groups.map { it.frameRate })
        assertEquals(4, listed(rates, complete = false).size)
    }

    @Test
    fun rateDifferencesNoNameStatesDoNotSplitAQuality() {
        val group = formatGroups(listOf(video(144, fps = 15), video(144, VideoCodec.AV1, recommended = false))).single()
        assertEquals(1, group.curated.size)
    }

    @Test
    fun aCuratedListHasOneChoicePerQualityAndBothAudioFileTypes() {
        assertEquals(listOf(h264, aac, opus), listed(all, complete = false))
        assertEquals(listOf(h264, h264He, vp9, av1, aac, opus, heAac), listed(all, complete = true))
        // HE-AAC is offered for M4A only without AAC-LC, and is then the recommended one.
        val only = YouTubeFormat(AudioCodec.HE_AAC, bytes = 50)
        assertEquals(listOf(only, opus), listed(listOf(opus, only), complete = false))
    }

    @Test
    fun theOrderDoesNotDependOnHowTheListingWasBuilt() {
        val expected = listed(all, complete = true)
        repeat(20) { assertEquals(expected, listed(all.shuffled(kotlin.random.Random(it)), complete = true)) }
    }

    @Test
    fun aQualityIsNeverDroppedForLackOfARecommendedOrPlayableChoice() {
        val blocked = video(2160, recommended = false, playable = false)
        val playable = video(2160, VideoCodec.AV1, recommended = false)
        assertEquals(listOf(playable), listed(listOf(blocked, playable), complete = false))
        val other = video(2160, VideoCodec.VP9, recommended = false, playable = false, audio = AudioCodec.OPUS)
        assertEquals(listOf(blocked), listed(listOf(other, blocked), complete = false))
    }

    @Test
    fun theDefaultAmongEqualsIsTheCuratedChoice() {
        val vp9Only = video(720, VideoCodec.VP9, recommended = false, audio = AudioCodec.OPUS)
        val first = video(720, recommended = false)
        assertEquals(first, preferredChoice(listOf(vp9Only, first), DownloadPreferences()))
        assertTrue(isCurated(all, checkNotNull(preferredChoice(all, DownloadPreferences()))))
    }

    @Test
    fun recommendedNeedsTheFlagPlaybackFullAndAnAlternative() {
        val group = listOf(h264, av1)
        assertTrue(marksRecommended(full, h264, group))
        // A playable alternative is never labelled.
        assertFalse(marksRecommended(full, av1, group))
        assertFalse(marksRecommended(simple, h264, group))
        assertFalse(marksRecommended(advanced, h264, group))
        // Asking a curated profile for all downloads lists more; it does not add the label.
        for (profile in listOf(ExperienceProfile.SIMPLE, ExperienceProfile.ADVANCED)) {
            assertFalse(marksRecommended(listingDetails(profile, showAll = true), h264, group))
        }
        assertFalse(marksRecommended(full, h264, listOf(h264)))
        val unplayable = video(2160, playable = false)
        assertFalse(marksRecommended(full, unplayable, listOf(unplayable, video(2160, VideoCodec.AV1, recommended = false))))
        // Nor where the only alternative cannot be played.
        assertFalse(marksRecommended(full, h264, listOf(h264, video(1080, VideoCodec.AV1, recommended = false, playable = false))))
        // Two recommended audio types with nothing else beside them tell nothing apart.
        assertFalse(marksRecommended(full, aac, listOf(aac, opus)))
        assertTrue(marksRecommended(full, aac, listOf(aac, opus, heAac)))
    }

    @Test
    fun aVariantPickedInACompleteListStaysListedAndSelected() {
        var kept = KeptVariants().afterSelecting(all, av1)
        assertEquals(listOf(h264, av1, aac, opus), listed(all, false, kept.all))
        // Picking a curated choice afterwards leaves it there, and each kind keeps its own.
        kept = kept.afterSelecting(all, h264).afterSelecting(all, heAac)
        assertEquals(listOf(h264, av1, aac, opus, heAac), listed(all, false, kept.all))
        assertEquals(5, listedCount(all, false, kept.all))
        assertEquals(7, listedCount(all, true, kept.all))
        // The choice for a kind comes back as the one last made there.
        assertEquals(av1, choiceForKind(all, audio = false, remembered = av1))
    }

    @Test
    fun aRedownloadedVariantIsKeptAndListed() {
        val wanted = checkNotNull(redownloadChoice(all, vp9.filenameSuffix))
        val kept = KeptVariants().afterSelecting(all, wanted)
        assertTrue(wanted in listed(all, false, kept.all))
    }

    @Test
    fun aRowNamesCodecsWhereTheProfileDoesOrTheChoiceIsAKeptVariant() {
        assertEquals(emptyList<RowFact>(), rowFacts(simple, h264, curated = true))
        assertEquals(listOf(RowFact.CODECS), rowFacts(simple, av1, curated = false))
        assertEquals(listOf(RowFact.CODECS), rowFacts(advanced, h264, curated = true))
        assertEquals(listOf(RowFact.CODECS, RowFact.BITRATE), rowFacts(full, h264, curated = true))
        assertEquals(emptyList<RowFact>(), rowFacts(simple, heAac, curated = false))
        assertEquals(listOf(RowFact.BITRATE), rowFacts(advanced, aac, curated = true))
        assertEquals(listOf(RowFact.BITRATE), rowFacts(full, aac, curated = true))
        // In Simple's complete list every row says what tells it apart, the curated ones too.
        val everything = listingDetails(ExperienceProfile.SIMPLE, showAll = true)
        assertEquals(listOf(RowFact.CODECS), rowFacts(everything, h264, curated = true))
        assertEquals(listOf(RowFact.BITRATE), rowFacts(everything, heAac, curated = false))
        assertTrue(audioNamesCodec(everything))
        assertFalse(audioNamesCodec(simple))
        assertTrue(audioNamesCodec(advanced) && audioNamesCodec(full))
    }

    @Test
    fun allDownloadsIsWhatFullListsAndLeavesTheProfileAsItIs() {
        assertEquals(listOf(true, true, false), ExperienceProfile.entries.map(::offersAllDownloads))
        for (profile in ExperienceProfile.entries) {
            val asked = listingDetails(profile, showAll = true)
            assertEquals(listed(all, complete = true), listed(all, asked.completeList))
            assertFalse(asked.otherFormats)
            // Returning, and the profile itself, are unchanged.
            assertEquals(details(profile), listingDetails(profile, showAll = false))
        }
        assertEquals(full, listingDetails(ExperienceProfile.FULL, showAll = true))
        assertFalse(listingDetails(ExperienceProfile.SIMPLE, showAll = true).technical)
    }

    @Test
    fun onlyAdvancedDisclosesAQualitysOtherFormats() {
        assertEquals(listOf(false, true, false), ExperienceProfile.entries.map { details(it).otherFormats })
        // Each resolution and frame rate has its own.
        assertEquals(3, formatGroups(listOf(h264, video(1080, fps = 60), video(720))).size)

        val (quality, audio) = formatGroups(all)
        assertEquals(Disclosure(listOf(h264), listOf(h264He, vp9, av1), 3), quality.disclosure(false, emptyList()))
        assertEquals(Disclosure(listOf(aac, opus), listOf(heAac), 1), audio.disclosure(false, emptyList()))
        // A kept variant stays beside the curated choice while closed, and takes its own place again when opened.
        assertEquals(Disclosure(listOf(h264, av1), listOf(h264He, vp9), 2), quality.disclosure(false, listOf(av1)))
        assertEquals(Disclosure(listOf(h264), listOf(h264He, vp9, av1), 2), quality.disclosure(true, listOf(av1)))
    }

    @Test
    fun theCountAndReviewFollowTheProfile() {
        assertEquals(
            listOf(OptionCount.NONE, OptionCount.LISTED, OptionCount.ALL_WITH_SOURCES),
            ExperienceProfile.entries.map(::optionCount),
        )
        assertEquals(
            listOf(ReviewLayout.COMPACT_SUMMARY, ReviewLayout.STRUCTURED, ReviewLayout.STRUCTURED),
            ExperienceProfile.entries.map(::reviewLayout),
        )
        assertEquals(listOf(false, true, true), ExperienceProfile.entries.map(::showsAllowedNote))
    }

    @Test
    fun automaticMeansBadgesExceptInFullAndTheOtherChoicesHoldEverywhere() {
        for (profile in ExperienceProfile.entries) {
            assertEquals(
                if (profile == ExperienceProfile.FULL) Terminology.TECHNICAL else Terminology.FRIENDLY,
                qualityStyle(profile, QualityPresentation.AUTOMATIC),
            )
            assertEquals(Terminology.FRIENDLY, qualityStyle(profile, QualityPresentation.FRIENDLY_BADGES))
            assertEquals(Terminology.TECHNICAL, qualityStyle(profile, QualityPresentation.NORMAL_TEXT))
        }
    }

    @Test
    fun theEarlierSettingMigratesByMeaningWithoutBeingWrittenUntilAChoiceIsMade() {
        fun read(vararg stored: Pair<String, Any>) = AppPreferences(FakeStore(mapOf(*stored))).qualityPresentation
        assertEquals(QualityPresentation.AUTOMATIC, read())
        assertEquals(QualityPresentation.FRIENDLY_BADGES, read("terminology" to "FRIENDLY"))
        assertEquals(QualityPresentation.NORMAL_TEXT, read("terminology" to "TECHNICAL"))
        assertEquals(QualityPresentation.AUTOMATIC, read("terminology" to "OTHER"))
        assertEquals(QualityPresentation.AUTOMATIC, read("terminology" to 3))
        // The new key wins over a leftover one.
        assertEquals(QualityPresentation.AUTOMATIC, read("quality_presentation" to "AUTOMATIC", "terminology" to "TECHNICAL"))

        val store = FakeStore(mapOf("terminology" to "TECHNICAL", "motion" to "OFF"))
        val preferences = AppPreferences(store)
        assertEquals("TECHNICAL", store.values["terminology"])
        preferences.qualityPresentation = QualityPresentation.FRIENDLY_BADGES
        assertEquals("FRIENDLY_BADGES", store.values["quality_presentation"])
        assertFalse("terminology" in store.values)
        assertEquals("OFF", store.values["motion"])
    }

    @Test
    fun theSizeGoesUnderTheNameOnlyWhereItWouldSqueezeIt() {
        assertFalse(sizeBelowName(rowWidth = 328f, fontScale = 1f))
        assertFalse(sizeBelowName(rowWidth = 328f, fontScale = 1.5f))
        assertTrue(sizeBelowName(rowWidth = 328f, fontScale = 2f))
        assertFalse(sizeBelowName(rowWidth = 600f, fontScale = 2f))
    }
}
