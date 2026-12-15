package me.ditom.downwind

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import me.ditom.downwind.engine.AudioCodec
import me.ditom.downwind.engine.VideoCodec
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.presentation.choiceForKind
import me.ditom.downwind.presentation.defaultAudioChoice
import me.ditom.downwind.presentation.preferredChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import me.ditom.downwind.download.DownloadHistory
import me.ditom.downwind.download.HistoryEntry
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Stage 5B: the picker's Video and Audio only switch keeps one selection, and the row texts tell rows apart. */
class StageFiveBTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun entry(n: Int) = HistoryEntry(
        "00000000-0000-4000-8000-00000000000$n", "jNQXAC9IVRw", "q$n", "Title $n", "video/mp4", "file$n.mp4",
        1000L + n, 1_000L + n, "content://media/external/downloads/$n", true,
    )

    private fun video(height: Int, recommended: Boolean = true) =
        YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.H264, height, 30, 1000, recommended, true)

    private val aac = YouTubeFormat(AudioCodec.AAC_LC, bytes = 100)
    private val heAac = YouTubeFormat(AudioCodec.HE_AAC, bytes = 50, recommended = false)
    private val opus = YouTubeFormat(AudioCodec.OPUS, bytes = 90)
    private val formats = listOf(video(360), video(720), video(1080), aac, heAac, opus)

    @Test
    fun switchingToAudioSelectsAnAudioChoiceNotTheVideoOne() {
        val video = preferredChoice(formats, DownloadPreferences())!!
        assertTrue(video.videoCodec != null)
        val audio = choiceForKind(formats, audio = true, remembered = null)!!
        assertNull(audio.videoCodec)
        assertEquals(aac, audio)
        assertEquals(defaultAudioChoice(listOf(aac, heAac, opus)), audio)
    }

    @Test
    fun switchingBackRestoresTheEarlierChoiceOfThatKind() {
        val picked = video(720)
        assertEquals(picked, choiceForKind(formats, audio = false, remembered = picked))
        assertEquals(opus, choiceForKind(formats, audio = true, remembered = opus))
    }

    @Test
    fun aRememberedChoiceOfTheOtherKindIsNotReused() {
        assertEquals(aac, choiceForKind(formats, audio = true, remembered = video(720)))
        assertEquals(video(1080), choiceForKind(formats, audio = false, remembered = aac))
    }

    @Test
    fun aKindWithNothingInItSelectsNothing() {
        assertNull(choiceForKind(listOf(video(360)), audio = true, remembered = null))
        assertNull(choiceForKind(listOf(aac), audio = false, remembered = null))
    }

    @Test
    fun theRowTextsCarryContextBeyondTheTitle() {
        val file = listOf(File("src/release/res/values/strings.xml"), File("app/src/release/res/values/strings.xml")).first { it.exists() }
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
        val strings = (0 until nodes.length).associate { i ->
            nodes.item(i).attributes.getNamedItem("name").nodeValue to nodes.item(i).textContent
        }
        assertEquals("%1\$s, %2\$s, completed %3\$s", strings["row_subject_history"])
        assertEquals("%1\$s, %2\$s", strings["row_subject_queue"])
        assertEquals("%1\$s: %2\$s", strings["action_for"])
    }

    /** Stage 5B: nothing but the user's Remove (and the size limit) takes an entry out of History. */
    @Test
    fun historyEntriesSurviveAnotherInstanceAndOnlyAnExplicitRemoveDropsOne() {
        val root = folder.newFolder("history")
        val first = DownloadHistory(root)
        (1..3).forEach { first.add(entry(it)) }
        // A new process reads the same three; listing and loading change nothing.
        val second = DownloadHistory(root)
        assertEquals(3, second.list().size)
        second.list().forEach { second.load(it.id) }
        assertEquals(3, DownloadHistory(root).list().size)
        // Adding a fourth, or a damaged file next to them, drops none; only remove(id) removes exactly that one.
        second.add(entry(4))
        File(root, "00000000-0000-4000-8000-000000000009.properties").writeText("garbage")
        assertEquals(4, second.list().size)
        assertTrue(second.remove(entry(2).id))
        assertEquals(listOf(4, 3, 1).map { entry(it).id }.toSet(), second.list().map { it.id }.toSet())
    }
}
