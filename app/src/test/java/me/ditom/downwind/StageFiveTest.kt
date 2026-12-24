package me.ditom.downwind

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Test
import org.junit.Assert.assertEquals

/**
 * The progress and reason texts moved from Kotlin literals into `main/res/values/strings.xml` in Stage 5A. The
 * download notification shows the same progress text, so this pins every moved string to the exact words it had.
 */
class StageFiveTest {
    private fun resource(path: String): Map<String, String> {
        val file = listOf(File(path), File("app/$path")).first { it.exists() }
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).associate { i ->
            val node = nodes.item(i)
            node.attributes.getNamedItem("name").nodeValue to node.textContent.replace("\\'", "'")
        }
    }

    @Test
    fun progressAndReasonTextIsUnchanged() {
        val expected = mapOf(
            "progress_preparing" to "Preparing download…",
            "progress_video" to "Downloading video…",
            "progress_audio" to "Downloading audio…",
            "progress_downloading" to "Downloading…",
            "progress_checking" to "Checking media…",
            "progress_processing" to "Preparing the playback file…",
            "progress_saving" to "Saving to Downloads…",
            "reason_process_stopped" to "Downwind closed while downloading.",
            "reason_stopped" to "Android stopped the background download.",
            "reason_expired" to "The kept data was removed after 7 days.",
            "reason_storage" to "Not enough storage, or a file could not be written.",
            "reason_unexpected_response" to "YouTube refused or changed the media request.",
            "reason_deadline" to "The transfer timed out.",
            "reason_connection" to "The media connection failed.",
            "reason_invalid_media" to "The received media failed validation.",
            "reason_limits" to "This source is outside the download limits.",
            "reason_processing" to "The playback file could not be prepared.",
            "reason_publication" to "The file could not be saved to Downloads.",
            "reason_transfer_other" to "The download could not finish.",
        )
        val actual = resource("src/main/res/values/strings.xml")
        val moved = actual.filterKeys { it.startsWith("progress_") || it.startsWith("reason_") }
        assertEquals(expected, moved)
    }

    @Test
    fun homeAndEngineMessagesAreUnchanged() {
        val expected = mapOf(
            "home_problem_empty" to "%1\$s did not contain any text.",
            "home_problem_several" to "%1\$s has links to several videos. Use one link.",
            "home_problem_unsupported" to "%1\$s did not contain a supported YouTube video link.",
            "home_engine_fallback" to "The updated engine stopped working. Using yt-dlp %1\$s.",
            "home_duplicate" to "This video and format is already in the queue.",
            "home_queue_full" to "The queue is full. Remove some entries first.",
            "fail_timeout" to "Fetching video information timed out.",
            "fail_refused" to "YouTube refused this request. It may be limiting requests from your connection, or this video may need sign-in. Wait a few minutes before trying again.",
            "fail_access" to "YouTube says this video is not available. It may be private, age-restricted, live or removed.",
            "fail_unreviewed_player" to "YouTube's player did not fit what this engine can run safely. Check for an engine update in Settings.",
            "engine_updated" to "Updated to yt-dlp %1\$s.",
            "engine_wait_download" to "Wait for running downloads to finish, or pause them, before changing the engine.",
        )
        val actual = resource("src/release/res/values/strings.xml")
        expected.forEach { (key, text) -> assertEquals(key, text, actual[key]) }
    }
}
