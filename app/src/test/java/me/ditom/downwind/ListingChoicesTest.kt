package me.ditom.downwind

import me.ditom.downwind.engine.AudioCodec
import me.ditom.downwind.engine.ListedChoice
import me.ditom.downwind.engine.ListedPicture
import me.ditom.downwind.engine.VideoCodec
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.listingChoices
import me.ditom.downwind.engine.named
import me.ditom.downwind.engine.namedFrameRate
import me.ditom.downwind.presentation.KeptVariants
import me.ditom.downwind.presentation.formatGroups
import me.ditom.downwind.presentation.isCurated
import me.ditom.downwind.presentation.redownloadChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * How a listing's sources become choices, and that a choice is found again by the name it is saved under. A source is
 * stood for by a text label here; the engine passes its stream instead.
 */
class ListingChoicesTest {
    private fun picture(height: Int, codec: VideoCodec, fps: Int, playable: Boolean = true) =
        ListedPicture(height, codec, fps, playable, "${codec.id}-$height-$fps")

    private val audio = mapOf(AudioCodec.OPUS to "opus", AudioCodec.AAC_LC to "aac", AudioCodec.HE_AAC to "he")

    private fun choices(pictures: List<ListedPicture<String>>, maxBytes: Long = 1000) =
        listingChoices(pictures, audio, maxBytes) { 1L }

    private fun formats(pictures: List<ListedPicture<String>>) = choices(pictures).map { it.format }

    private fun video(list: List<ListedChoice<String>>) = list.filter { it.picture != null }

    /** One height and codec at every rate the names tell apart, beside other codecs and heights. */
    private val mixed = listOf(30, 48, 50, 60).map { picture(1080, VideoCodec.H264, it) } +
        listOf(30, 48, 50, 60).map { picture(1080, VideoCodec.VP9, it) } +
        picture(1080, VideoCodec.AV1, 60) + picture(720, VideoCodec.H264, 25) + picture(720, VideoCodec.VP9, 30) +
        picture(2160, VideoCodec.AV1, 50, playable = false)

    @Test
    fun sources48And50And60OfOneHeightAndCodecStaySeparateChoices() {
        val h264 = video(choices(mixed)).filter {
            it.format.videoCodec == VideoCodec.H264 && it.format.height == 1080 && it.format.audio == AudioCodec.AAC_LC
        }
        assertEquals(listOf(30, 48, 50, 60), h264.map { it.format.fps })
        assertEquals(
            listOf("1080p-aac-lc.mp4", "1080p48-aac-lc.mp4", "1080p50-aac-lc.mp4", "1080p60-aac-lc.mp4"),
            h264.map { it.format.filenameSuffix },
        )
        // Each choice downloads the source of its own rate, not a neighbour's.
        assertEquals(listOf("h264-1080-30", "h264-1080-48", "h264-1080-50", "h264-1080-60"), h264.map { it.picture })
        assertEquals(listOf("aac", "aac", "aac", "aac"), h264.map { it.sound })
    }

    @Test
    fun eachQualityAndNamedRateHasItsOwnRecommendedChoice() {
        val recommended = formats(mixed).filter { it.videoCodec != null && it.recommended }
        assertEquals(
            listOf("720p", "1080p", "1080p48", "1080p50", "1080p60", "2160p50"),
            recommended.map { "${it.height}p" + (namedFrameRate(it.fps).takeIf { rate -> rate > 0 } ?: "") },
        )
        // A curated list therefore keeps every rate.
        val curated = formatGroups(formats(mixed)).filter { it.height == 1080 }.map { it.curated.single().fps }
        assertEquals(listOf(60, 50, 48, 30), curated)
    }

    @Test
    fun aRateThisDeviceCannotDecodeDoesNotTakeAnotherRatesRecommendation() {
        val list = formats(
            listOf(
                picture(1080, VideoCodec.H264, 30),
                picture(1080, VideoCodec.H264, 60, playable = false),
                picture(1080, VideoCodec.VP9, 60),
            ),
        ).filter { it.videoCodec != null && it.recommended }
        assertEquals(listOf(VideoCodec.H264 to 30, VideoCodec.VP9 to 60), list.map { it.videoCodec to it.fps })
    }

    @Test
    fun ratesNoNameStatesAreOneSourceForAHeightAndCodec() {
        // Two of them would share a saved name, so the listing is refused rather than one silently dropped.
        assertThrows(IllegalStateException::class.java) {
            choices(listOf(picture(720, VideoCodec.H264, 24), picture(720, VideoCodec.H264, 30)))
        }
        assertThrows(IllegalStateException::class.java) {
            choices(listOf(picture(720, VideoCodec.H264, 60), picture(720, VideoCodec.H264, 60)))
        }
    }

    @Test
    fun theChoicesDoNotDependOnTheOrderOfTheSources() {
        repeat(20) { assertEquals(choices(mixed), choices(mixed.shuffled(kotlin.random.Random(it)))) }
    }

    @Test
    fun aPairingTooLargeToDownloadIsNotOffered() {
        val sizes = mapOf("h264-1080-60" to 9L, "he" to 2L)
        val list = listingChoices(
            listOf(picture(1080, VideoCodec.H264, 60), picture(1080, VideoCodec.VP9, 60)), audio, maxBytes = 10,
        ) { sizes[it] ?: 1L }
        // H.264 with AAC-LC is exactly the limit; with HE-AAC it is over.
        assertEquals(
            listOf("h264-1080-60" to "aac", "vp9-1080-60" to "opus"),
            video(list).map { it.picture to it.sound },
        )
    }

    @Test
    fun everyOfferedChoiceIsFoundAgainByItsSavedNameAlone() {
        val offered = formats(mixed)
        assertEquals(offered.size, offered.map { it.filenameSuffix }.toSet().size)
        // A later lookup of the same video: new sizes, another device verdict, the sources in another order.
        val later = listingChoices(mixed.map { it.copy(playable = !it.playable) }.reversed(), audio, 1000) { 7L }
            .map { it.format }
        for (format in offered) {
            val suffix = format.filenameSuffix
            assertEquals(format, offered.named(suffix))
            for (found in listOf(checkNotNull(later.named(suffix)), checkNotNull(redownloadChoice(later, suffix)))) {
                assertEquals(
                    listOf(format.videoCodec, format.audio, format.height, namedFrameRate(format.fps)),
                    listOf(found.videoCodec, found.audio, found.height, namedFrameRate(found.fps)),
                )
            }
            assertEquals(suffix, YouTubeFormat.fromSuffix(suffix)?.filenameSuffix)
        }
    }

    @Test
    fun aRedownloadOfAFullOnlyVariantPreselectsAndListsExactlyIt() {
        val offered = formats(mixed)
        val fullOnly = offered.filterNot { isCurated(offered, it) }
        assertNotEquals(emptyList<YouTubeFormat>(), fullOnly)
        for (format in fullOnly) {
            val preselected = checkNotNull(redownloadChoice(offered, format.filenameSuffix))
            assertEquals(format, preselected)
            val kept = KeptVariants().afterSelecting(offered, preselected)
            assertEquals(true, preselected in formatGroups(offered).flatMap { it.listed(false, kept.all) })
        }
    }

    @Test
    fun aVariantThatIsNoLongerOfferedIsNotReplacedByANeighbour() {
        val without = formats(mixed.filterNot { it.codec == VideoCodec.H264 && it.fps == 50 })
        assertNull(without.named("1080p50-aac-lc.mp4"))
        assertNull(redownloadChoice(without, "1080p50-aac-lc.mp4"))
    }
}
