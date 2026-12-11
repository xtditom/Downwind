package me.ditom.downwind

import java.io.File
import java.io.IOException
import java.util.UUID
import me.ditom.downwind.download.CompletedStream
import me.ditom.downwind.download.DownloadJournal
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadRecord
import me.ditom.downwind.download.JobHandle
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.PublicationCheck
import me.ditom.downwind.download.Recovered
import me.ditom.downwind.download.StreamRecord
import me.ditom.downwind.download.discardDownload
import me.ditom.downwind.download.recoverDownloads
import me.ditom.downwind.download.retainable
import me.ditom.downwind.media.MediaPostprocessFailure
import me.ditom.downwind.media.MediaPostprocessResult
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.storage.PublicationResult
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadJournalTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val journal by lazy { DownloadJournal(File(folder.root, "jobs")) }
    private val now = 1_800_000_000_000L
    private val sha = "a".repeat(64)

    private fun record(
        id: String = UUID.randomUUID().toString(),
        phase: JobPhase = JobPhase.RUNNING,
        created: Long = now - 1_000,
    ) = DownloadRecord(
        id = id, createdAtMillis = created, source = "aqz-KE-bpKQ", format = "720p-aac-lc.mp4",
        title = "Ünïcode title = with: separators # and ! marks", displayName = "Downwind-aqz-KE-bpKQ-720p-aac-lc.mp4",
        mimeType = "video/mp4",
        streams = listOf(
            StreamRecord(TransferRole.VIDEO_ONLY, "136", 90_000_000, "1700000000000000",
                CompletedStream(sha, 120_000, setOf("h264"), false)),
            StreamRecord(TransferRole.AUDIO_ONLY, "140", 15_000_000, ""),
        ),
        phase = phase,
    )

    @Test
    fun largeWebmAndOpusRecordsRoundTrip() {
        val large = record().copy(
            format = "2160p60-vp9-opus.webm", displayName = "Downwind-aqz-KE-bpKQ-2160p60-vp9-opus.webm",
            mimeType = "video/webm",
            streams = listOf(
                StreamRecord(TransferRole.VIDEO_ONLY, "315", 3_000_000_000, "1700000000000000",
                    CompletedStream(sha, 635_000, setOf("vp9"), false)),
                StreamRecord(TransferRole.AUDIO_ONLY, "251", 10_000_000, "1700000000000001",
                    CompletedStream(sha, 635_000, setOf("opus"), false)),
            ),
        )
        journal.save(large)
        assertEquals(large, journal.load(large.id))
        assertFalse(DownloadJournal.valid(large.withStream(large.streams[0].copy(bytes = (4L shl 30) + 1))))
    }

    @Test
    fun recordsRoundTripAndRejectAnythingUnexpected() {
        val saved = record().copy(phase = JobPhase.PUBLISHING, publishStartedAtSeconds = 1_800_000_000,
            pendingUri = "content://media/external_primary/downloads/42", outputSha256 = sha, outputBytes = 105_397_360)
        journal.save(saved)
        assertEquals(saved, journal.load(saved.id))
        // A leftover temporary file from an interrupted write does not affect the committed record.
        File(journal.directory(saved.id), "${DownloadJournal.RECORD}.tmp").writeText("garbage")
        assertEquals(saved, journal.load(saved.id))

        val file = File(journal.directory(saved.id), DownloadJournal.RECORD)
        val original = file.readText()
        for (tamper in listOf(
            original + "\nunexpected=1\n",
            original.replace("publish.uri=content\\://media/", "publish.uri=content\\://other/"),
            original.replace("version=1", "version=2"),
            original.replace("stream.VIDEO_ONLY.bytes=90000000", "stream.VIDEO_ONLY.bytes=-1"),
            original.replace("phase=PUBLISHING", "phase=DONE"),
            "",
        )) {
            file.writeText(tamper)
            assertNull(tamper.take(40), journal.load(saved.id))
        }
        assertNull(journal.load("../escape"))
        // Invalid records are never written.
        try {
            journal.save(saved.copy(displayName = "../evil.mp4"))
            fail("invalid record saved")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun cancellationIsStickyAndDiscardStopsWrites() {
        val handle = JobHandle(journal, record())
        handle.update { it.copy(phase = JobPhase.RUNNING) }
        handle.markCancelling()
        handle.update { it.copy(phase = JobPhase.INTERRUPTED) }
        assertEquals(JobPhase.CANCELLING, journal.load(handle.id)?.phase)
        assertTrue(handle.discard())
        assertFalse(journal.directory(handle.id).exists())
        try {
            handle.update { it }
            fail("write after discard")
        } catch (_: IOException) {
        }
        assertFalse(journal.directory(handle.id).exists())
    }

    @Test
    fun onlyRecoverableStopsKeepData() {
        val kept = listOf(
            DownloadOutcome.Cancelled(interrupted = true),
            DownloadOutcome.TransferFailed(TransferFailure.INTERRUPTED),
            DownloadOutcome.TransferFailed(TransferFailure.DEADLINE),
            DownloadOutcome.TransferFailed(TransferFailure.UNEXPECTED_RESPONSE),
            DownloadOutcome.TransferFailed(TransferFailure.STORAGE),
            DownloadOutcome.PostprocessingFailed(MediaPostprocessResult.Failure(MediaPostprocessFailure.STORAGE)),
            DownloadOutcome.PublicationFailed(PublicationResult.Failure(PublicationFailure.COPY_FAILED)),
        )
        val discarded = listOf(
            DownloadOutcome.Cancelled(),
            DownloadOutcome.TransferFailed(TransferFailure.CANCELLED),
            DownloadOutcome.TransferFailed(TransferFailure.POLICY_DENIED),
            DownloadOutcome.TransferFailed(TransferFailure.SIZE_LIMIT),
            DownloadOutcome.TransferFailed(TransferFailure.INVALID_MEDIA),
            DownloadOutcome.TransferFailed(TransferFailure.ARTIFACT_MISMATCH),
            DownloadOutcome.PostprocessingFailed(MediaPostprocessResult.Failure(MediaPostprocessFailure.FFMPEG)),
            DownloadOutcome.PostprocessingFailed(MediaPostprocessResult.Failure(MediaPostprocessFailure.CANCELLED)),
            DownloadOutcome.PublicationFailed(PublicationResult.Failure(PublicationFailure.INVALID_NAME)),
        )
        kept.forEach { assertTrue(it.toString(), it.retainable()) }
        discarded.forEach { assertFalse(it.toString(), it.retainable()) }
    }

    @Test
    fun recoveryResolvesEachPhaseWithoutTouchingOtherEntries() {
        val check = FakeCheck()
        val running = record(created = now - 3_000)
        val cancelling = record(phase = JobPhase.CANCELLING).copy(pendingUri = uri(1))
        val committed = record().copy(phase = JobPhase.PUBLISHING, pendingUri = uri(2), outputSha256 = sha, outputBytes = 9)
        val expired = record(created = now - DownloadJournal.RETENTION_MILLIS - 1, phase = JobPhase.INTERRUPTED)
        listOf(running, cancelling, committed, expired).forEach(journal::save)
        File(journal.root, "not-a-job").mkdirs()
        check.states[uri(1)] = PublicationCheck.State.Pending
        check.states[uri(2)] = PublicationCheck.State.Committed("Downwind-x (1).mp4", "video/mp4", verified = true)

        val found = recoverDownloads(journal, check, now)

        val saved = found.filterIsInstance<Recovered.Saved>().single()
        assertEquals(uri(2), saved.uri)
        assertTrue(saved.verified)
        val retained = found.filterIsInstance<Recovered.Retained>().single().record
        assertEquals(running.id, retained.id)
        assertEquals(JobPhase.INTERRUPTED, retained.phase)
        assertEquals(retained, journal.load(running.id))
        // Only the cancelled job's own pending entry was removed; the committed one was never deleted.
        assertEquals(listOf(uri(1)), check.removed)
        assertEquals(listOf(running.id), journal.root.list()!!.toList())
    }

    @Test
    fun interruptedPublicationsAreCleanedUpByRecordedEntryOrName() {
        val check = FakeCheck()
        val pending = record().copy(phase = JobPhase.PUBLISHING, publishStartedAtSeconds = 1_799_999_000,
            pendingUri = uri(3))
        check.states[uri(3)] = PublicationCheck.State.Pending
        journal.save(pending)
        var kept = recoverDownloads(journal, check, now).filterIsInstance<Recovered.Retained>().single().record
        assertEquals(listOf(uri(3)), check.removed)
        assertEquals(null to null, kept.pendingUri to kept.publishStartedAtSeconds)

        // The entry was created but not recorded yet: only this job's name and start time identify it.
        journal.delete(kept.id)
        val unrecorded = record().copy(phase = JobPhase.PUBLISHING, publishStartedAtSeconds = 1_799_999_500)
        journal.save(unrecorded)
        kept = recoverDownloads(journal, check, now).filterIsInstance<Recovered.Retained>().single().record
        assertEquals(listOf(unrecorded.displayName to 1_799_999_500L), check.orphans)
        assertEquals(JobPhase.INTERRUPTED, kept.phase)

        // An unconfirmed removal keeps the record so a later recovery tries again.
        check.removable = false
        val stuck = kept.copy(pendingUri = uri(4))
        check.states[uri(4)] = PublicationCheck.State.Pending
        journal.save(stuck)
        kept = recoverDownloads(journal, check, now).filterIsInstance<Recovered.Retained>().single().record
        assertEquals(uri(4), kept.pendingUri)
        assertFalse(discardDownload(journal, check, kept))
    }

    @Test
    fun onlyTheNewestRetainedJobIsKept() {
        val older = record(created = now - 10_000, phase = JobPhase.INTERRUPTED)
        val newer = record(created = now - 5_000, phase = JobPhase.INTERRUPTED)
        journal.save(older)
        journal.save(newer)
        val found = recoverDownloads(journal, FakeCheck(), now)
        assertEquals(listOf(newer.id), found.map { (it as Recovered.Retained).record.id })
        assertNull(journal.load(older.id))
    }

    private fun uri(id: Int) = "content://media/external_primary/downloads/$id"

    private class FakeCheck : PublicationCheck {
        val states = mutableMapOf<String, PublicationCheck.State>()
        val removed = mutableListOf<String>()
        val orphans = mutableListOf<Pair<String, Long>>()
        var removable = true

        override fun state(uri: String, bytes: Long?, sha256: String?) = states[uri] ?: PublicationCheck.State.Missing

        override fun removePending(uri: String): Boolean {
            check(states[uri] == PublicationCheck.State.Pending) { "Only pending entries may be removed" }
            removed += uri
            return removable
        }

        override fun removeOrphans(displayName: String, sinceSeconds: Long): Boolean {
            orphans += displayName to sinceSeconds
            return removable
        }
    }
}
