package me.ditom.downwind

import me.ditom.downwind.download.DownloadRecord
import me.ditom.downwind.download.StreamRecord
import me.ditom.downwind.storage.orphanRows
import me.ditom.downwind.transfer.TransferRole
import org.junit.Assert.assertEquals
import org.junit.Test

class OrphanRowsTest {
    private fun job(name: String, uri: String? = null) = DownloadRecord(
        id = name, createdAtMillis = 1, source = "s", format = "f", title = "t", displayName = name,
        mimeType = "video/mp4", streams = listOf(StreamRecord(TransferRole.AUDIO_ONLY, "140", 1_000, "1")),
        pendingUri = uri,
    )

    private fun uri(id: Long) = "content://media/external_primary/downloads/$id"

    @Test
    fun ownNameAndItsNumberedVariantsAreOrphans() {
        val rows = listOf(1L to "Song.mp4", 2L to "Song (1).mp4", 3L to "Song (12).mp4", 4L to "Other.mp4", 5L to "Song (a).mp4")
        assertEquals(listOf(1L, 2L, 3L), orphanRows("Song.mp4", rows, ::uri, emptyList()))
    }

    @Test
    fun anotherJobsEntryIsNotOursEvenWhenItsNameLooksLikeANumberedVariant() {
        // "Song (1).mp4" is a different video's own file name, published at the same moment.
        val rows = listOf(1L to "Song.mp4", 2L to "Song (1).mp4")
        assertEquals(listOf(1L), orphanRows("Song.mp4", rows, ::uri, listOf(job("Song (1).mp4"))))
    }

    @Test
    fun anEntryAnotherJobHasRecordedIsNeverRemoved() {
        val rows = listOf(1L to "Song (1).mp4", 2L to "Song (2).mp4")
        assertEquals(listOf(2L), orphanRows("Song.mp4", rows, ::uri, listOf(job("Elsewhere.mp4", uri(1)))))
    }

    @Test
    fun anAmbiguousNameIsLeftForAndroidToExpire() {
        // This job's own row was numbered by MediaStore to the name the other job asked for: not told apart.
        val rows = listOf(7L to "Song (1).mp4")
        assertEquals(emptyList<Long>(), orphanRows("Song.mp4", rows, ::uri, listOf(job("Song (1).mp4"))))
    }

    @Test
    fun anUnusableNameRemovesNothing() {
        assertEquals(emptyList<Long>(), orphanRows("../x.mp4", listOf(1L to "x.mp4"), ::uri, emptyList()))
    }
}
