package me.ditom.downwind

import me.ditom.downwind.engine.AudioCodec
import me.ditom.downwind.engine.VideoCodec
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.presentation.HigherQuality
import me.ditom.downwind.presentation.choiceForKind
import me.ditom.downwind.presentation.higherThanPreferred
import me.ditom.downwind.presentation.preferredAudioChoice
import me.ditom.downwind.presentation.preferredChoice
import me.ditom.downwind.presentation.preferredVideoChoice
import me.ditom.downwind.presentation.redownloadChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Preferences choose what is selected first, and never remove a choice. Height first, then frame rate, then format. */
class FormatPreferenceTest {
    private fun video(
        height: Int, codec: VideoCodec = VideoCodec.H264, fps: Int = 30, recommended: Boolean = true,
        playable: Boolean = true, audio: AudioCodec = AudioCodec.AAC_LC,
    ) = YouTubeFormat(audio, codec, height, fps, 1000, recommended, playable)

    private val aac = YouTubeFormat(AudioCodec.AAC_LC, bytes = 100)
    private val heAac = YouTubeFormat(AudioCodec.HE_AAC, bytes = 50, recommended = false)
    private val opus = YouTubeFormat(AudioCodec.OPUS, bytes = 90)

    private val uhd = video(2160, VideoCodec.VP9, audio = AudioCodec.OPUS)
    private val fhd60 = video(1080, fps = 60)
    private val fhd = video(1080)
    private val fhdWebm = video(1080, VideoCodec.VP9, recommended = false, audio = AudioCodec.OPUS)
    private val hd = video(720)
    private val sd = video(360)
    private val listing = listOf(uhd, fhd60, fhd, fhdWebm, hd, sd, aac, heAac, opus)

    private fun prefs(
        quality: QualityChoice = QualityChoice.AUTOMATIC, rate: FrameRateChoice = FrameRateChoice.AUTOMATIC,
        file: VideoFileChoice = VideoFileChoice.AUTOMATIC,
    ) = DownloadPreferences(quality = quality, frameRate = rate, videoFile = file)

    /** Also turned around, since the engine's order must not decide. */
    private fun choose(preferences: DownloadPreferences, formats: List<YouTubeFormat> = listing): YouTubeFormat? {
        val choice = preferredVideoChoice(formats, preferences)
        assertEquals(choice, preferredVideoChoice(formats.reversed(), preferences))
        return choice
    }

    private val everything = DownloadPreferences()
    private val ignoring = DownloadPreferences(avoidUnplayable = false)

    @Test
    fun automaticQualityIsTheHighestPlayableWithNoCeilingAndNoRecommendedGate() {
        assertEquals(uhd, preferredChoice(listing, everything))
        // No 1080p ceiling, whatever the Recommended flag says, and the highest of any size.
        assertEquals(video(2880), choose(everything, listOf(video(2160), video(2880), hd)))
        val unrecommendedTop = video(1080, recommended = false)
        assertEquals(unrecommendedTop, choose(everything, listOf(unrecommendedTop, hd)))
        // A playable alternative at the top height stands in for a blocked one; a blocked height is passed over.
        val blocked = video(2160, playable = false)
        val alternative = video(2160, VideoCodec.AV1, recommended = false)
        assertEquals(alternative, choose(everything, listOf(blocked, alternative, fhd)))
        assertEquals(fhd60, choose(everything, listOf(blocked, fhd60, fhd, hd)))
        // Audio-only listings and an empty one.
        assertEquals(aac, preferredChoice(listOf(heAac, aac, opus), everything))
        assertNull(preferredChoice(emptyList(), everything))
    }

    @Test
    fun automaticQualityWithAvoidanceOffIsTheHighestWhateverItsCompatibility() {
        val blocked = video(2160, playable = false)
        assertEquals(blocked, choose(ignoring, listOf(blocked, fhd, hd)))
        // Within that height the playable variant is still the one taken, as are frame rate and format preferences.
        val alternative = video(2160, VideoCodec.AV1, recommended = false)
        assertEquals(alternative, choose(ignoring, listOf(blocked, alternative, fhd)))
        assertEquals(video(2160, fps = 60, playable = false),
            choose(ignoring, listOf(blocked, video(2160, fps = 60, playable = false), fhd)))
    }

    @Test
    fun aSetQualityLooksForAPlayableAlternativeThenTheHighestPlayableBelow() {
        val blocked = video(1440, VideoCodec.VP9, playable = false)
        val alternative = video(1440, VideoCodec.AV1, recommended = false)
        val wanted = prefs(QualityChoice.P1440)
        assertEquals(alternative, choose(wanted, listOf(uhd, blocked, alternative, fhd)))
        assertEquals(fhd, choose(wanted, listOf(uhd, blocked, fhd, hd)))
        // The preferred height missing altogether: the highest below it, never the one above.
        assertEquals(fhd, choose(wanted, listOf(uhd, fhd, hd)))
        // Nothing at or below that is playable: the lowest above, which the screen says out loud.
        assertEquals(uhd, choose(wanted, listOf(uhd, video(1080, playable = false))))
    }

    @Test
    fun withAvoidanceOffCompatibilityIsIgnoredAtThePreferredAndLowerHeights() {
        val blocked = video(1440, VideoCodec.VP9, playable = false)
        val off = prefs(QualityChoice.P1440).copy(avoidUnplayable = false)
        assertEquals(blocked, choose(off, listOf(uhd, blocked, fhd)))
        // The highest height below the preferred one, playable or not.
        val lower = video(1080, playable = false)
        assertEquals(lower, choose(off, listOf(uhd, lower, hd)))
        // The frame rate is chosen among all of that height, then the playable variant of it.
        val alternative = video(1440, VideoCodec.AV1, recommended = false)
        val faster = video(1440, VideoCodec.VP9, fps = 60, playable = false)
        assertEquals(faster, choose(off, listOf(faster, blocked, alternative, fhd)))
        assertEquals(alternative, choose(off.copy(frameRate = FrameRateChoice.STANDARD), listOf(faster, blocked, alternative, fhd)))
    }

    @Test
    fun withAvoidanceOnNothingPlayableLeavesTheChoiceToTheUserAndNeverSwitchesKind() {
        val nothing = listOf(video(1080, playable = false), video(720, playable = false))
        for (quality in QualityChoice.entries) {
            assertNull(choose(prefs(quality), nothing))
            // With the switch off it is chosen as for any listing.
            val limit = quality.height
            val expected = if (limit == null) 1080 else listOf(1080, 720).filter { it <= limit }.maxOrNull() ?: 720
            assertEquals(expected, choose(prefs(quality).copy(avoidUnplayable = false), nothing)?.height)
        }
        // A preferred Video kind that has only blocked pictures is not swapped for the audio that is there.
        assertNull(preferredChoice(nothing + aac, everything))
        assertNull(choiceForKind(nothing + aac, audio = false, remembered = null))
        assertEquals(aac, choiceForKind(nothing + aac, audio = true, remembered = null))
        // The kind is swapped only where the listing has none of the preferred one.
        assertEquals(aac, preferredChoice(listOf(aac), everything))
        assertEquals(fhd, preferredChoice(listOf(fhd), DownloadPreferences(kind = MediaKindChoice.AUDIO)))
    }

    @Test
    fun theSelectionIsDeterministicAndHonoursEligibilityAndHeightAcrossManyListings() {
        val random = kotlin.random.Random(42)
        val heights = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160)
        repeat(300) {
            val formats = List(random.nextInt(1, 12)) {
                video(
                    heights.random(random), VideoCodec.entries.random(random), listOf(24, 30, 50, 60).random(random),
                    recommended = random.nextBoolean(), playable = random.nextInt(3) != 0,
                    audio = AudioCodec.entries.random(random),
                )
            }.distinct()
            for (quality in QualityChoice.entries) for (rate in FrameRateChoice.entries) {
                for (file in VideoFileChoice.entries) for (avoid in listOf(true, false)) {
                    val preferences = DownloadPreferences(quality = quality, frameRate = rate, videoFile = file, avoidUnplayable = avoid)
                    val chosen = choose(preferences, formats)
                    assertEquals(chosen, preferredVideoChoice(formats.shuffled(random), preferences))
                    val eligible = if (avoid) formats.filter { it.playable } else formats
                    if (eligible.isEmpty()) { assertNull(chosen); continue }
                    chosen!!
                    assert(chosen in eligible)
                    val heights = eligible.map { it.height!! }
                    val wanted = quality.height
                    val expected = if (wanted == null) heights.max() else heights.filter { it <= wanted }.maxOrNull() ?: heights.min()
                    assertEquals(expected, chosen.height)
                }
            }
        }
    }

    @Test
    fun qualityIsTheClosestAtOrBelowElseTheLowestAbove() {
        assertEquals(uhd, choose(prefs(QualityChoice.P2160)))
        assertEquals(fhd60, choose(prefs(QualityChoice.P1440)))
        assertEquals(hd, choose(prefs(QualityChoice.P720)))
        assertEquals(sd, choose(prefs(QualityChoice.P480)))
        assertEquals(hd, choose(prefs(QualityChoice.P360), listOf(uhd, fhd, hd)))
        assertEquals(fhd, choose(prefs(QualityChoice.P2160), listOf(fhd, hd)))
    }

    @Test
    fun everyGroupCompetesWhetherOrNotAVariantOfItIsRecommended() {
        val alternative = video(720, VideoCodec.VP9, recommended = false)
        assertEquals(alternative, choose(prefs(QualityChoice.P720), listOf(fhd, alternative, sd)))
        // The recommended variant cannot be played; a playable one of the same quality stands in.
        val blocked = video(720, playable = false)
        assertEquals(alternative, choose(prefs(QualityChoice.P720), listOf(fhd, blocked, alternative, sd)))
        // Nothing playable at that quality: the next playable one below.
        assertEquals(sd, choose(prefs(QualityChoice.P720), listOf(fhd, blocked, sd)))
        // Nothing playable at all: nothing is selected, and the choices stay listed with their warnings.
        assertNull(choose(prefs(QualityChoice.P720), listOf(video(1080, playable = false), blocked)))
    }

    @Test
    fun standardFrameRateStaysAtThirtyOrLowerWhereThereIsOneWithinTheHeightChosen() {
        val standard = prefs(rate = FrameRateChoice.STANDARD)
        // The height is chosen first: the top height, whatever its frame rate.
        assertEquals(uhd, choose(standard))
        val uhd60 = video(2160, fps = 60)
        assertEquals(uhd60, choose(standard, listOf(uhd60, fhd, hd)))
        assertEquals(fhd, choose(prefs(QualityChoice.P1080, FrameRateChoice.STANDARD)))
        assertEquals(video(1080, fps = 50), choose(standard, listOf(fhd60, video(1080, fps = 50))))
        assertEquals(hd, choose(prefs(QualityChoice.P720, FrameRateChoice.STANDARD)))
        assertEquals(fhd60, choose(prefs(QualityChoice.P1080)))
    }

    @Test
    fun fileFormatNeverChangesQualityOrFrameRate() {
        val webm = VideoFileChoice.WEBM
        assertEquals(uhd, choose(prefs(file = webm)))
        // 1080p60 has no WebM, so the format is given up rather than the rate or the height.
        assertEquals(fhd60, choose(prefs(QualityChoice.P1080, file = webm)))
        assertEquals(fhdWebm, choose(prefs(QualityChoice.P1080, FrameRateChoice.STANDARD, webm)))
        assertEquals(hd, choose(prefs(QualityChoice.P720, file = webm)))
        assertEquals(uhd, choose(prefs(QualityChoice.P2160, file = VideoFileChoice.MP4)))
        assertEquals(fhd, choose(prefs(QualityChoice.P1080, FrameRateChoice.STANDARD, VideoFileChoice.MP4)))
    }

    @Test
    fun audioFormatPrefersItsCodecAndOtherwiseKeepsTheDefault() {
        val audio = listOf(opus, heAac, aac)
        assertEquals(aac, preferredAudioChoice(audio, AudioFileChoice.AUTOMATIC))
        assertEquals(aac, preferredAudioChoice(audio, AudioFileChoice.M4A))
        assertEquals(heAac, preferredAudioChoice(listOf(opus, heAac), AudioFileChoice.M4A))
        assertEquals(opus, preferredAudioChoice(audio, AudioFileChoice.OGG))
        assertEquals(aac, preferredAudioChoice(listOf(aac, heAac), AudioFileChoice.OGG))
        // The audio preference never changes what a video is paired with.
        assertEquals(uhd, preferredVideoChoice(listing, DownloadPreferences(audioFile = AudioFileChoice.OGG)))
    }

    @Test
    fun mediaTypeAndTheOtherKindWhenOneIsMissing() {
        val audioFirst = DownloadPreferences(kind = MediaKindChoice.AUDIO, audioFile = AudioFileChoice.OGG)
        assertEquals(opus, preferredChoice(listing, audioFirst))
        assertEquals(fhd60, preferredChoice(listOf(fhd60, hd), audioFirst))
        assertEquals(aac, preferredChoice(listOf(aac, opus), DownloadPreferences()))
        assertNull(preferredChoice(emptyList(), audioFirst))
    }

    @Test
    fun aManualChoiceWinsOverThePreference() {
        val preferences = prefs(QualityChoice.P720)
        assertEquals(hd, choiceForKind(listing, false, null, preferences))
        assertEquals(sd, choiceForKind(listing, false, sd, preferences))
        assertEquals(opus, choiceForKind(listing, true, opus, preferences))
        // Redownload asks for the saved format before any preference.
        assertEquals(sd, redownloadChoice(listing, sd.filenameSuffix))
    }

    @Test
    fun onlyAHigherThanPreferredSelectionIsWorthSaying() {
        val preferences = prefs(QualityChoice.P720)
        val higher = preferredVideoChoice(listOf(uhd, fhd), preferences)
        assertEquals(HigherQuality(720, 1080), higherThanPreferred(higher, higher, preferences))
        // A manual pick, Audio only and a Redownload say nothing.
        assertNull(higherThanPreferred(higher, uhd, preferences))
        assertNull(higherThanPreferred(higher, aac, preferences))
        assertNull(higherThanPreferred(null, higher, preferences))
        // A lower choice is routine, and Automatic asks for nothing.
        val lower = preferredVideoChoice(listOf(hd), prefs(QualityChoice.P2160))
        assertNull(higherThanPreferred(lower, lower, prefs(QualityChoice.P2160)))
        assertNull(higherThanPreferred(uhd, uhd, DownloadPreferences()))
    }
}
