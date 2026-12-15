package me.ditom.downwind

import me.ditom.downwind.download.AddResult
import me.ditom.downwind.download.DownloadHistory
import me.ditom.downwind.download.DownloadJournal
import me.ditom.downwind.download.DownloadManager
import me.ditom.downwind.download.DownloadQueue
import me.ditom.downwind.download.DownloadRecord
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.download.HistoryEntry
import me.ditom.downwind.download.JobControl
import me.ditom.downwind.download.JobEnd
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.JobReport
import me.ditom.downwind.download.JobRunner
import me.ditom.downwind.download.PublicationCheck
import me.ditom.downwind.download.StopKind
import me.ditom.downwind.download.StreamRecord
import me.ditom.downwind.download.TransferRate
import me.ditom.downwind.engine.AudioCodec
import me.ditom.downwind.engine.VideoCodec
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.presentation.QueueDrain
import me.ditom.downwind.presentation.movesToHistory
import me.ditom.downwind.presentation.redownloadChoice
import me.ditom.downwind.transfer.TransferProgress
import me.ditom.downwind.transfer.TransferRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID
import java.util.concurrent.Executor

class DownloadQueueTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val journal by lazy { DownloadJournal(File(folder.root, "jobs")) }
    private val history by lazy { DownloadHistory(File(folder.root, "history")) }
    private var clock = 1_800_000_000_000L
    private val check = object : PublicationCheck {
        override fun state(uri: String, bytes: Long?, sha256: String?) = PublicationCheck.State.Missing
        override fun removePending(uri: String) = true
        override fun removeOrphans(displayName: String, sinceSeconds: Long, others: Collection<DownloadRecord>) = true
    }
    private val queue by lazy { DownloadQueue(journal, check) { clock++ } }
    private val runner = FakeRunner()
    private val reports = mutableListOf<JobReport>()
    private var activations = 0
    private val manager by lazy { newManager() }

    private fun newManager(): DownloadManager {
        val manager = DownloadManager(queue, history, runner, post = { it() }, onActive = { activations++ })
        manager.observeReports { reports += it }
        manager.load(Executor { it.run() }) {}
        return manager
    }

    private fun record(source: String, format: String = "aac-lc.m4a") = DownloadRecord(
        id = UUID.randomUUID().toString(), createdAtMillis = clock++, source = source, format = format,
        title = "Video $source", displayName = "Downwind-$source-$format", mimeType = "audio/mp4",
        streams = listOf(StreamRecord(TransferRole.AUDIO_ONLY, "140", 1_000, "1")),
    )

    private fun phase(record: DownloadRecord) = journal.load(record.id)?.phase

    private fun keep(record: DownloadRecord, bytes: Int = 100) {
        val directory = journal.streamDirectory(record.id, TransferRole.AUDIO_ONLY)
        directory.mkdirs()
        File(directory, "media.mp4.part").writeBytes(ByteArray(bytes))
    }

    @Test
    fun jobsRunOneAtATimeInOrder() {
        val (first, second, third) = listOf("a", "b", "c").map(::record)
        listOf(first, second, third).forEach { assertEquals(AddResult.ADDED, manager.add(it)) }
        assertEquals(listOf(first.id), runner.started)
        assertEquals(JobPhase.RUNNING, phase(first))
        assertEquals(JobPhase.QUEUED, phase(second))

        // The third moves ahead of the second; the running job keeps its place.
        manager.move(third.id, up = true)
        manager.move(third.id, up = true)
        assertEquals(listOf(first.id, third.id, second.id), manager.state.items.map { it.record.id })

        runner.finish(saved(first))
        runner.finish(saved(third))
        runner.finish(saved(second))
        assertEquals(listOf(first.id, third.id, second.id), runner.started)
        assertNull(manager.state.active)
        assertTrue(manager.state.items.isEmpty())
        assertEquals(setOf(first.id, second.id, third.id), manager.state.history.map { it.id }.toSet())
        // One activation: the queue never went idle between jobs.
        assertEquals(1, activations)
        assertEquals(3, reports.size)
    }

    /** The tracker, fed by a real manager as the History switch is. */
    private fun drains(): () -> Int {
        val drain = QueueDrain()
        var count = 0
        manager.observeReports { drain.jobEnded(it.id, savedFile = it.saved != null) }
        manager.observe { if (drain.emptiedBy(it)) count++ }
        return { count }
    }

    @Test
    fun onlyTheLastSuccessfulDownloadEmptiesTheQueue() {
        val count = drains()
        val (first, second) = listOf("a", "b").map(::record)
        listOf(first, second).forEach { manager.add(it) }
        runner.finish(saved(first))
        assertEquals(0, count())
        runner.finish(saved(second))
        assertEquals(1, count())
        // Later changes of an empty queue are not downloads finishing.
        manager.removeHistory(first.id)
        manager.startQueue()
        assertEquals(1, count())
    }

    @Test
    fun aStoppedOrFailedEntryKeepsTheQueueAndRemovingItIsNotASuccess() {
        val count = drains()
        val (paused, failed, last) = listOf("a", "b", "c").map(::record)
        manager.add(paused)
        manager.pause(paused.id)
        runner.finish(JobEnd.NotStarted("STOPPED", jobSpecific = false))
        manager.add(failed)
        runner.finish(JobEnd.NotStarted("HTTP", jobSpecific = true))
        manager.add(last)
        manager.resume(last.id)
        runner.finish(saved(last))
        assertEquals(2, manager.state.items.size)
        assertEquals(0, count())
        manager.remove(paused.id)
        manager.remove(failed.id)
        assertTrue(manager.state.items.isEmpty())
        assertEquals(0, count())
    }

    @Test
    fun cancellingTheLastDownloadOrSavingNothingDoesNotCount() {
        val count = drains()
        val first = record("a")
        manager.add(first)
        manager.cancel(first.id)
        runner.finish(JobEnd.NotStarted("STOPPED", jobSpecific = false))
        // The cancelled entry stays listed, so the Queue is not empty; removing it is not a success.
        assertEquals(1, manager.state.items.size)
        manager.remove(first.id)
        val second = record("b")
        manager.add(second)
        journal.delete(second.id)
        runner.finish(JobEnd.Finished(continueQueue = true, message = "Cancelled."))
        assertTrue(manager.state.items.isEmpty())
        assertEquals(0, count())
    }

    @Test
    fun anEmptiedQueueOnScreenMovesToHistoryUnlessDownloadsOpensOnQueue() {
        assertTrue(movesToHistory(true, DownloadsTabChoice.AUTOMATIC))
        assertTrue(movesToHistory(true, DownloadsTabChoice.HISTORY))
        assertFalse(movesToHistory(true, DownloadsTabChoice.QUEUE))
        for (choice in DownloadsTabChoice.entries) assertFalse(movesToHistory(false, choice))
    }

    @Test
    fun theSameVideoAndFormatIsNotQueuedTwice() {
        val first = record("a")
        manager.add(first)
        assertEquals(AddResult.DUPLICATE, manager.add(record("a")))
        assertEquals(AddResult.ADDED, manager.add(record("a", "he-aac.m4a")))
        manager.cancel(first.id)
        runner.finish(JobEnd.NotStarted("STOPPED", jobSpecific = false))
        // A cancelled entry of the same choice is replaced, not duplicated.
        val again = record("a")
        assertEquals(AddResult.ADDED, manager.add(again))
        assertNull(journal.load(first.id))
        assertEquals(2, manager.state.items.size)
    }

    @Test
    fun pauseKeepsDataAndStopsTheQueueUntilAsked() {
        val (first, second) = listOf("a", "b").map(::record)
        manager.add(first)
        manager.add(second)
        keep(first)
        manager.pause(first.id)
        assertEquals(StopKind.PAUSE, runner.stopped)
        assertEquals(StopKind.PAUSE, manager.state.active?.stopping)
        runner.finish(JobEnd.NotStarted("STOPPED", jobSpecific = false))
        assertEquals(JobPhase.PAUSED, phase(first))
        assertEquals(100L, manager.state.items.first().keptBytes)
        assertEquals(listOf(first.id), runner.started)
        assertNull(manager.state.active)

        // A new job added while another waits joins the stopped queue.
        val third = record("c")
        manager.add(third)
        assertEquals(listOf(first.id), runner.started)

        manager.startQueue()
        assertEquals(listOf(first.id, second.id), runner.started)
        // Resuming while another job runs only queues it; its position puts it next.
        manager.resume(first.id)
        assertEquals(JobPhase.QUEUED, phase(first))
        assertEquals(100L, journal.keptBytes(checkNotNull(journal.load(first.id))))
        runner.finish(saved(second))
        assertEquals(listOf(first.id, second.id, first.id), runner.started)
    }

    @Test
    fun resumeFromIdleRunsThatJobFirst() {
        val (first, second) = listOf("a", "b").map(::record)
        manager.add(first)
        manager.add(second)
        manager.pause(second.id)
        manager.pause(first.id)
        runner.finish(JobEnd.NotStarted("STOPPED", jobSpecific = false))
        manager.resume(second.id)
        assertEquals(second.id, manager.state.active?.id)
    }

    @Test
    fun cancellingTheRunningJobDeletesItsDataAndContinues() {
        val (first, second) = listOf("a", "b").map(::record)
        manager.add(first)
        manager.add(second)
        keep(first)
        manager.cancel(first.id)
        manager.pause(first.id)
        assertEquals("a second request is ignored while stopping", StopKind.CANCEL, runner.stopped)
        runner.finish(JobEnd.NotStarted("STOPPED", jobSpecific = false))
        assertEquals(JobPhase.CANCELLED, phase(first))
        assertEquals(0L, journal.keptBytes(checkNotNull(journal.load(first.id))))
        assertEquals(second.id, manager.state.active?.id)
        assertEquals("Download cancelled.", reports.single().message)
    }

    @Test
    fun failuresStopTheQueueOnlyWhenTheyWouldRepeat() {
        val (first, second, third) = listOf("a", "b", "c").map(::record)
        listOf(first, second, third).forEach { manager.add(it) }
        // About this video only: record it and go on.
        runner.finish(JobEnd.NotStarted("LISTING_ACCESS", jobSpecific = true))
        assertEquals(JobPhase.FAILED, phase(first))
        assertEquals(second.id, manager.state.active?.id)
        // Would repeat for every job: stop with the rest still queued.
        runner.finish(JobEnd.NotStarted("LISTING_NETWORK", jobSpecific = false))
        assertEquals(JobPhase.INTERRUPTED, phase(second))
        assertNull(manager.state.active)
        assertEquals(JobPhase.QUEUED, phase(third))

        // Retry of the failed job runs it now.
        manager.resume(first.id)
        assertEquals(first.id, manager.state.active?.id)
        assertNull(journal.load(first.id)?.reason)
    }

    @Test
    fun aKeptJobWhoseFormatDisappearedKeepsItsData() {
        val first = record("a")
        manager.add(first)
        keep(first)
        runner.finish(JobEnd.NotStarted("FORMAT_UNAVAILABLE", jobSpecific = true))
        assertEquals(JobPhase.INTERRUPTED, phase(first))
        assertEquals(100L, manager.state.items.single().keptBytes)
    }

    @Test
    fun interruptKeepsTheJobAndStopsTheQueue() {
        val (first, second) = listOf("a", "b").map(::record)
        manager.add(first)
        manager.add(second)
        manager.interrupt()
        runner.finish(JobEnd.NotStarted("STOPPED", jobSpecific = false))
        assertEquals(JobPhase.INTERRUPTED, phase(first))
        assertNull(manager.state.active)
    }

    @Test
    fun nothingStartsByItselfAfterReload() {
        val (first, second) = listOf("a", "b").map(::record)
        manager.add(first)
        manager.add(second)
        runner.started.clear()
        // A new process: the same journal, recovered the way the engine does it.
        val reloaded = DownloadManager(queue, history, runner, post = { it() })
        reloaded.load(Executor { it.run() }) {
            me.ditom.downwind.download.recoverDownloads(journal, check, history, clock)
        }
        assertTrue(runner.started.isEmpty())
        assertEquals(JobPhase.INTERRUPTED, phase(first))
        assertEquals(JobPhase.QUEUED, phase(second))
        assertEquals(1, reloaded.state.waiting)
        reloaded.startQueue()
        assertEquals(listOf(second.id), runner.started)
    }

    @Test
    fun nothingChangesBeforeRecoveryFinished() {
        var finishRecovery: () -> Unit = {}
        val waiting = DownloadManager(queue, history, runner, post = { it() })
        waiting.load(Executor { finishRecovery = { it.run() } }) {}
        assertEquals(AddResult.FULL, waiting.add(record("a")))
        assertTrue(journal.entries().isEmpty())
        finishRecovery()
        assertTrue(waiting.state.ready)
        assertEquals(AddResult.ADDED, waiting.add(record("a")))
    }

    @Test
    fun anEngineChangeExcludesJobs() {
        val first = record("a")
        assertTrue(manager.state.ready)
        assertTrue(manager.beginEngineChange())
        assertFalse(manager.beginEngineChange())
        manager.add(first)
        manager.startQueue()
        assertTrue(runner.started.isEmpty())
        manager.endEngineChange()
        manager.startQueue()
        assertEquals(listOf(first.id), runner.started)
        assertFalse(manager.beginEngineChange())
    }

    @Test
    fun aRedownloadIsLinkedToItsRetainedEntryOnlyWhenItIsQueued() {
        val job = record("abcdefghijk")
        val old = HistoryEntry.of(record("abcdefghijk"), "content://media/external_primary/downloads/1", "a.m4a", 5, clock)
        history.add(old.copy(deleted = true))
        assertEquals(AddResult.ADDED, manager.add(job, redownloadOf = old.id))
        assertEquals(job.id, history.load(old.id)?.redownloadJob)
        // A second request for the same thing is refused and must not take the link away from the queued job.
        assertEquals(AddResult.DUPLICATE, manager.add(record("abcdefghijk"), redownloadOf = old.id))
        assertEquals(job.id, history.load(old.id)?.redownloadJob)
    }

    @Test
    fun removingHistoryAndEntriesLeavesNothingElseBehind() {
        val (first, second) = listOf("a", "b").map(::record)
        manager.add(first)
        manager.add(second)
        keep(second)
        // The running job cannot be removed.
        manager.remove(first.id)
        assertEquals(JobPhase.RUNNING, phase(first))
        manager.remove(second.id)
        assertFalse(journal.directory(second.id).exists())
        runner.finish(saved(first))
        manager.removeHistory(first.id)
        assertTrue(manager.state.history.isEmpty())
        assertTrue(history.list().isEmpty())
    }

    @Test
    fun historyKeepsTheNewestEntriesAndRejectsDamage() {
        val small = DownloadHistory(File(folder.root, "small"), limit = 2)
        val entries = (1..3).map { HistoryEntry.of(record("v$it"), "content://media/external/downloads/$it",
            "v$it.m4a", 10, it.toLong()) }
        entries.forEach(small::add)
        assertEquals(listOf(entries[2], entries[1]), small.list())
        File(folder.root, "small/${entries[2].id}.properties").writeText("version=1")
        assertEquals(listOf(entries[1]), small.list())
        assertFalse(small.remove("../escape"))
    }

    @Test
    fun transferRateIgnoresKeptBytesAndEstimatesTimeLeft() {
        var now = 0L
        val rate = TransferRate { now }
        fun update(received: Long, stream: TransferRole = TransferRole.VIDEO_ONLY, before: Long = 0) = DownloadUpdate(
            DownloadStage.TRANSFERRING, TransferProgress(before + received, 10_000_000), stream = stream,
            streamProgress = TransferProgress(received, 8_000_000))
        // Resumed: the first report jumps to the kept bytes, which are not speed.
        assertNull(rate.sample(update(0)).bytesPerSecond)
        assertNull(rate.sample(update(4_000_000)).bytesPerSecond)
        now += 2_000_000_000
        val steady = rate.sample(update(6_000_000))
        assertEquals(1_000_000L, steady.bytesPerSecond)
        assertEquals(4L, steady.remainingSeconds)
        // The next stream is measured from its own first report; the speed carries over.
        assertEquals(1_000_000L, rate.sample(update(500_000, TransferRole.AUDIO_ONLY, 8_000_000)).bytesPerSecond)
        assertNull(rate.sample(DownloadUpdate(DownloadStage.PROCESSING)).bytesPerSecond)
    }

    @Test
    fun savedSuffixesDescribeTheChoiceAgain() {
        val formats = listOf(
            YouTubeFormat(AudioCodec.AAC_LC), YouTubeFormat(AudioCodec.HE_AAC), YouTubeFormat(AudioCodec.OPUS),
            YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.H264, 720, 30),
            YouTubeFormat(AudioCodec.HE_AAC, VideoCodec.H264, 1080, 60),
            YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.AV1, 2160, 60),
            YouTubeFormat(AudioCodec.OPUS, VideoCodec.VP9, 144, 30),
        )
        formats.forEach {
            assertEquals(it.label, YouTubeFormat.fromSuffix(it.filenameSuffix)?.label)
        }
        assertNull(YouTubeFormat.fromSuffix("fixture.mp4"))
    }

    @Test
    fun aConfirmedChoiceKeepsItsExactFormatFromQueueToRedownload() {
        // Two variants of one quality, which only a complete list shows side by side, and another frame rate.
        val formats = listOf(
            YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.H264, 1080, 60),
            YouTubeFormat(AudioCodec.HE_AAC, VideoCodec.AV1, 1080, 60, recommended = false),
            YouTubeFormat(AudioCodec.OPUS, VideoCodec.VP9, 1080, 48, recommended = false),
            YouTubeFormat(AudioCodec.HE_AAC, recommended = false),
        )
        val records = formats.map { record("a", it.filenameSuffix).copy(mimeType = it.mimeType) }
        records.forEach { assertEquals(AddResult.ADDED, manager.add(it)) }
        // As written to disk, which is what a later run of the job reads.
        assertEquals(formats.map { it.filenameSuffix }, records.map { journal.load(it.id)?.format })
        records.forEach { runner.finish(saved(it)) }
        val kept = records.map { checkNotNull(history.load(it.id)) }
        assertEquals(formats, kept.map { redownloadChoice(formats.reversed(), it.format) })
    }

    private fun saved(record: DownloadRecord): JobEnd {
        // What a finished job leaves: a history entry and no journal entry.
        val entry = HistoryEntry.of(record, "content://media/external/downloads/1", record.displayName, 10, clock++)
        history.add(entry)
        journal.delete(record.id)
        return JobEnd.Finished(continueQueue = true, message = "Saved", saved = entry)
    }

    private class FakeRunner : JobRunner {
        val started = mutableListOf<String>()
        var stopped: StopKind? = null
        private var end: ((JobEnd) -> Unit)? = null

        override fun run(record: DownloadRecord, onUpdate: (DownloadUpdate) -> Unit, onEnd: (JobEnd) -> Unit): JobControl {
            started += record.id
            stopped = null
            end = onEnd
            return JobControl { stopped = it }
        }

        fun finish(result: JobEnd) = checkNotNull(end).invoke(result)
    }
}
