package me.ditom.downwind

import java.io.File
import java.util.UUID
import java.util.concurrent.Executor
import me.ditom.downwind.download.ActiveDownload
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
import me.ditom.downwind.download.JobRunner
import me.ditom.downwind.download.MAX_CONCURRENT_JOBS
import me.ditom.downwind.download.PublicationCheck
import me.ditom.downwind.download.QueueItem
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.download.REFUSED_REASON
import me.ditom.downwind.download.StopKind
import me.ditom.downwind.download.StreamRecord
import me.ditom.downwind.download.recoverDownloads
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.engine.ListingResult
import me.ditom.downwind.presentation.QueueDrain
import me.ditom.downwind.presentation.QueueSummary
import me.ditom.downwind.presentation.activeJobCount
import me.ditom.downwind.presentation.addedJobWaits
import me.ditom.downwind.presentation.lookedUp
import me.ditom.downwind.presentation.notStarted
import me.ditom.downwind.presentation.notificationTarget
import me.ditom.downwind.presentation.offersStart
import me.ditom.downwind.presentation.pauseHoldsWaitingJobs
import me.ditom.downwind.presentation.queueSummary
import me.ditom.downwind.transfer.TransferRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The queue with more than one job running: scheduling, stopping, the limit, recovery and the rules the screens use. */
class ConcurrentDownloadsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val journal by lazy { DownloadJournal(File(folder.root, "jobs")) }
    private val history by lazy { DownloadHistory(File(folder.root, "history")) }
    private var clock = 1_800_000_000_000L
    private val states = HashMap<String, PublicationCheck.State>()
    private val check = object : PublicationCheck {
        override fun state(uri: String, bytes: Long?, sha256: String?) = states[uri] ?: PublicationCheck.State.Missing
        override fun removePending(uri: String) = true.also { states.remove(uri) }
        override fun removeOrphans(displayName: String, sinceSeconds: Long, others: Collection<DownloadRecord>) = true
    }
    private val queue by lazy { DownloadQueue(journal, check) { clock++ } }
    private val runner = Runner()
    private var activations = 0

    private fun manager(limit: Int, recover: Boolean = false): DownloadManager {
        val created = DownloadManager(queue, history, runner, post = { it() }, onActive = { activations++ }, limit = limit)
        created.load(Executor { it.run() }) { if (recover) recoverDownloads(journal, check, history, clock++) }
        return created
    }

    private fun record(source: String, format: String = "aac-lc.m4a") = DownloadRecord(
        id = UUID.randomUUID().toString(), createdAtMillis = clock++, source = source, format = format,
        title = "Video $source", displayName = "Downwind-$source-$format", mimeType = "audio/mp4",
        streams = listOf(StreamRecord(TransferRole.AUDIO_ONLY, "140", 1_000, "1")),
    )

    private fun phase(record: DownloadRecord) = journal.load(record.id)?.phase

    private fun saved(record: DownloadRecord): JobEnd {
        val entry = HistoryEntry.of(record, "content://media/external/downloads/${clock}", record.displayName, 10, clock++)
        history.add(entry)
        journal.delete(record.id)
        return JobEnd.Finished(continueQueue = true, message = "Saved", saved = entry)
    }

    private fun ids(manager: DownloadManager) = manager.state.activeJobs.map { it.id }

    // ----- Scheduling -----

    @Test
    fun theLimitIsOneUntilTheUserRaisesIt() {
        val manager = manager(limit = 1)
        val (a, b) = listOf("a", "b").map(::record)
        manager.add(a)
        manager.add(b)
        assertEquals(listOf(a.id), runner.started)
        assertEquals(1, manager.state.limit)
        assertEquals(1, activations)
    }

    @Test
    fun twoJobsRunAtOnceAndTheThirdWaitsForASlot() {
        val manager = manager(limit = 2)
        val (a, b, c) = listOf("a", "b", "c").map(::record)
        listOf(a, b, c).forEach { assertEquals(AddResult.ADDED, manager.add(it)) }
        assertEquals(listOf(a.id, b.id), runner.started)
        assertEquals(listOf(a.id, b.id), ids(manager))
        assertEquals(JobPhase.QUEUED, phase(c))
        // The service starts once, for the first job.
        assertEquals(1, activations)

        runner.finish(b.id, saved(b))
        assertEquals(listOf(a.id, b.id, c.id), runner.started)
        assertEquals(listOf(a.id, c.id), ids(manager))
        runner.finish(a.id, saved(a))
        runner.finish(c.id, saved(c))
        assertTrue(manager.state.activeJobs.isEmpty())
        assertEquals(3, history.list().size)
    }

    @Test
    fun theServiceIsToldAgainOnlyAfterEveryJobHasEnded() {
        val manager = manager(limit = 2)
        val (a, b, c) = listOf("a", "b", "c").map(::record)
        manager.add(a)
        manager.add(b)
        runner.finish(a.id, saved(a))
        runner.finish(b.id, saved(b))
        assertEquals(1, activations)
        manager.add(c)
        assertEquals(2, activations)
    }

    @Test
    fun raisingTheLimitStartsWaitingJobsAndLoweringItStopsNothing() {
        val manager = manager(limit = 1)
        val (a, b, c, d) = listOf("a", "b", "c", "d").map(::record)
        listOf(a, b, c).forEach(manager::add)
        assertEquals(listOf(a.id), ids(manager))

        manager.setLimit(2)
        assertEquals(listOf(a.id, b.id), ids(manager))
        assertEquals(2, manager.state.limit)

        // Lowering stops nothing and starts nothing until fewer than the new limit run.
        manager.setLimit(1)
        assertEquals(listOf(a.id, b.id), ids(manager))
        assertTrue(runner.stops.isEmpty())
        runner.finish(a.id, saved(a))
        assertEquals(listOf(b.id), ids(manager))
        assertFalse(c.id in runner.started)
        runner.finish(b.id, saved(b))
        assertEquals(listOf(c.id), ids(manager))
        manager.add(d)
        assertEquals(listOf(c.id), ids(manager))
    }

    @Test
    fun aLimitOutsideTheAllowedRangeIsClamped() {
        val manager = manager(limit = 9)
        assertEquals(MAX_CONCURRENT_JOBS, manager.state.limit)
        manager.setLimit(0)
        assertEquals(1, manager.state.limit)
    }

    @Test
    fun aLimitRaisedWhileTheQueueIsStoppedStartsNothing() {
        val manager = manager(limit = 1)
        val (a, b, c) = listOf("a", "b", "c").map(::record)
        manager.add(a)
        manager.add(b)
        manager.pause(a.id)
        runner.finish(a.id, JobEnd.NotStarted("STOPPED", jobSpecific = false))
        assertFalse(manager.state.running)
        manager.add(c)
        manager.setLimit(2)
        assertTrue(runner.started == listOf(a.id))
        manager.startQueue()
        assertEquals(listOf(b.id, c.id), ids(manager))
    }

    // ----- Stopping -----

    @Test
    fun pausingOneJobStopsTheQueueWhileTheOtherRunsOn() {
        val manager = manager(limit = 2)
        val (a, b, c) = listOf("a", "b", "c").map(::record)
        listOf(a, b, c).forEach(manager::add)
        assertTrue(pauseHoldsWaitingJobs(manager.state, a.id))

        manager.pause(a.id)
        assertEquals(StopKind.PAUSE, runner.stops[a.id])
        assertNull(runner.stops[b.id])
        runner.finish(a.id, JobEnd.NotStarted("STOPPED", jobSpecific = false))
        assertEquals(JobPhase.PAUSED, phase(a))
        assertEquals(listOf(b.id), ids(manager))
        assertFalse(manager.state.running)
        assertEquals(QueueSummary.DOWNLOADING_ON_HOLD, queueSummary(manager.state))
        assertTrue(offersStart(manager.state))

        // The running job ends well; the waiting one still does not start by itself.
        runner.finish(b.id, saved(b))
        assertFalse(c.id in runner.started)
        assertEquals(QueueSummary.STOPPED, queueSummary(manager.state))

        manager.startQueue()
        assertEquals(listOf(c.id), ids(manager))
        assertTrue(manager.state.running)
    }

    @Test
    fun resumingAPausedJobRunsItAtOnceWhenASlotIsFreeAndRestartsTheQueue() {
        val manager = manager(limit = 2)
        val (a, b, c) = listOf("a", "b", "c").map(::record)
        listOf(a, b, c).forEach(manager::add)
        manager.pause(a.id)
        runner.finish(a.id, JobEnd.NotStarted("STOPPED", jobSpecific = false))
        assertFalse(manager.state.running)
        // A slot is free: the resumed job runs now, ahead of the one that waited, and the queue runs again.
        manager.resume(a.id)
        assertEquals(listOf(b.id, a.id), ids(manager))
        assertTrue(manager.state.running)
        assertEquals(JobPhase.QUEUED, phase(c))
    }

    @Test
    fun aResumedJobWaitsForItsTurnWhileBothSlotsAreTaken() {
        val manager = manager(limit = 2)
        val (a, b, c) = listOf("a", "b", "c").map(::record)
        listOf(a, b, c).forEach(manager::add)
        manager.pause(c.id)
        assertEquals(JobPhase.PAUSED, phase(c))
        manager.resume(c.id)
        assertEquals(JobPhase.QUEUED, phase(c))
        assertEquals(listOf(a.id, b.id), ids(manager))
        runner.finish(a.id, saved(a))
        assertEquals(listOf(b.id, c.id), ids(manager))
    }

    @Test
    fun aFailureThatWouldStopTheNextJobToStopsTheQueueButNotTheRunningJob() {
        val manager = manager(limit = 2)
        val (a, b, c) = listOf("a", "b", "c").map(::record)
        listOf(a, b, c).forEach(manager::add)
        runner.finish(a.id, JobEnd.Finished(continueQueue = false, message = "No connection"))
        assertEquals(listOf(b.id), ids(manager))
        assertFalse(manager.state.running)
        assertFalse(c.id in runner.started)
        assertTrue(runner.stops.isEmpty())
    }

    @Test
    fun aCancelOrAJobSpecificFailureFreesTheSlotAndTheQueueGoesOn() {
        val manager = manager(limit = 2)
        val (a, b, c, d) = listOf("a", "b", "c", "d").map(::record)
        listOf(a, b, c, d).forEach(manager::add)
        manager.cancel(a.id)
        assertEquals(StopKind.CANCEL, runner.stops[a.id])
        runner.finish(a.id, JobEnd.NotStarted("STOPPED", jobSpecific = false))
        assertEquals(JobPhase.CANCELLED, phase(a))
        assertEquals(listOf(b.id, c.id), ids(manager))

        runner.finish(b.id, JobEnd.NotStarted("LISTING_ACCESS", jobSpecific = true))
        assertEquals(JobPhase.FAILED, phase(b))
        assertEquals(listOf(c.id, d.id), ids(manager))
    }

    // ----- A refusal by YouTube holds the queue -----

    /** What the runner reports when a job's lookup is refused. */
    private val refusal = ListingFailure.REFUSED.notStarted()

    /** Two running and two waiting; the first is refused. */
    private fun refused(): Pair<DownloadManager, List<DownloadRecord>> {
        val manager = manager(limit = 2)
        val records = listOf("a", "b", "c", "d").map(::record)
        records.forEach(manager::add)
        runner.finish(records[0].id, refusal)
        return manager to records
    }

    private fun assertHeld(manager: DownloadManager, records: List<DownloadRecord>) {
        assertFalse(manager.state.running)
        assertEquals(records.take(2).map { it.id }, runner.started)
        records.drop(2).forEach { assertEquals(JobPhase.QUEUED, phase(it)) }
    }

    @Test
    fun aRefusedJobStaysResumableAndTheOtherRunningJobCarriesOn() {
        val (manager, records) = refused()
        assertHeld(manager, records)
        assertEquals(JobPhase.INTERRUPTED, phase(records[0]))
        assertEquals(REFUSED_REASON, journal.load(records[0].id)?.reason)
        assertEquals(listOf(records[1].id), ids(manager))
        assertTrue(runner.stops.isEmpty())
    }

    @Test
    fun theOtherJobFinishingAfterARefusalStartsNothing() {
        val (manager, records) = refused()
        runner.finish(records[1].id, saved(records[1]))
        assertHeld(manager, records)
        assertTrue(manager.state.activeJobs.isEmpty())
    }

    @Test
    fun theOtherJobBeingCancelledAfterARefusalStartsNothing() {
        val (manager, records) = refused()
        manager.cancel(records[1].id)
        runner.finish(records[1].id, JobEnd.NotStarted("STOPPED", jobSpecific = false))
        assertHeld(manager, records)
    }

    @Test
    fun theOtherJobFailingForItsOwnReasonAfterARefusalStartsNothing() {
        val (manager, records) = refused()
        runner.finish(records[1].id, ListingFailure.ACCESS.notStarted())
        assertEquals(JobPhase.FAILED, phase(records[1]))
        assertHeld(manager, records)
    }

    @Test
    fun bothRunningJobsBeingRefusedInEitherOrderStartsNothing() {
        for (order in listOf(listOf(0, 1), listOf(1, 0))) {
            val manager = manager(limit = 2)
            val records = listOf("a", "b", "c", "d").map { record("$it${order[0]}") }
            val before = runner.started.size
            records.forEach(manager::add)
            order.forEach { runner.finish(records[it].id, refusal) }
            assertFalse(manager.state.running)
            assertTrue(manager.state.activeJobs.isEmpty())
            assertEquals(records.take(2).map { it.id }, runner.started.drop(before))
            records.take(2).forEach { assertEquals(JobPhase.INTERRUPTED, phase(it)) }
            records.drop(2).forEach { manager.remove(it.id) }
        }
    }

    @Test
    fun aRefusalHoldsTheQueueEvenForAJobThatWasBeingStopped() {
        for (kind in StopKind.entries) {
            val manager = manager(limit = 1)
            val (a, b) = listOf("a", "b").map { record("$it${kind.name}") }
            val before = runner.started.size
            manager.add(a)
            manager.add(b)
            // Cancel on its own frees the slot and lets the queue go on; a refusal arriving with it must not.
            when (kind) {
                StopKind.CANCEL -> manager.cancel(a.id)
                StopKind.PAUSE -> manager.pause(a.id)
                StopKind.INTERRUPT -> manager.interrupt()
            }
            runner.finish(a.id, refusal)
            assertFalse(manager.state.running)
            assertEquals(listOf(a.id), runner.started.drop(before))
            assertEquals(JobPhase.QUEUED, phase(b))
            manager.remove(b.id)
        }
    }

    @Test
    fun onlyTheUserStartsAHeldQueueAgain() {
        val (manager, records) = refused()
        runner.finish(records[1].id, saved(records[1]))
        // Neither a changed limit, an engine change nor a new download behind waiting ones starts anything.
        manager.setLimit(1)
        manager.setLimit(2)
        assertTrue(manager.beginEngineChange())
        manager.endEngineChange()
        val later = record("e")
        assertEquals(AddResult.ADDED, manager.add(later))
        assertHeld(manager, records)
        assertEquals(JobPhase.QUEUED, phase(later))

        manager.startQueue()
        assertEquals(listOf(records[2].id, records[3].id), ids(manager))
    }

    @Test
    fun resumeStartsAHeldQueueAgain() {
        val (manager, records) = refused()
        manager.resume(records[0].id)
        assertEquals(listOf(records[1].id, records[0].id), ids(manager))
        assertTrue(manager.state.running)
    }

    private val refusedCheck = ListingResult.Failed(ListingFailure.REFUSED)

    @Test
    fun aRefusedLinkCheckHoldsTheQueueAndLeavesRunningJobsAlone() {
        val manager = manager(limit = 2)
        val records = listOf("a", "b", "c", "d").map(::record)
        records.forEach(manager::add)

        manager.lookedUp(refusedCheck)
        assertEquals(records.take(2).map { it.id }, ids(manager))
        assertTrue(runner.stops.isEmpty())
        assertHeld(manager, records)
        assertEquals(QueueSummary.DOWNLOADING_ON_HOLD, queueSummary(manager.state))

        // Both finish, the limit changes and another download is added: the waiting ones stay.
        records.take(2).forEach { runner.finish(it.id, saved(it)) }
        manager.setLimit(1)
        manager.setLimit(2)
        val later = record("e")
        assertEquals(AddResult.ADDED, manager.add(later))
        assertHeld(manager, records)
        assertEquals(JobPhase.QUEUED, phase(later))

        manager.startQueue()
        assertEquals(listOf(records[2].id, records[3].id), ids(manager))
    }

    @Test
    fun resumingOneJobStartsAQueueThatARefusedCheckHeld() {
        val manager = manager(limit = 1)
        val (a, b) = listOf("a", "b").map(::record)
        manager.add(a)
        manager.add(b)
        manager.lookedUp(refusedCheck)
        runner.finish(a.id, saved(a))
        assertEquals(listOf(a.id), runner.started)

        manager.resume(b.id)
        assertEquals(listOf(a.id, b.id), runner.started)
        assertTrue(manager.state.running)
    }

    @Test
    fun aLinkCheckThatWasNotRefusedLeavesTheQueueRunning() {
        val manager = manager(limit = 1)
        val (a, b) = listOf("a", "b").map(::record)
        manager.add(a)
        manager.add(b)
        ListingFailure.entries.filter { it != ListingFailure.REFUSED }
            .forEach { manager.lookedUp(ListingResult.Failed(it)) }
        manager.lookedUp(ListingResult.Cancelled)
        assertTrue(manager.state.running)

        runner.finish(a.id, saved(a))
        assertEquals(listOf(a.id, b.id), runner.started)
    }

    /** The release sources are not compiled here, so the one call is checked in the source. */
    @Test
    fun homeReportsEveryCheckToTheQueueIncludingOneNoLongerShown() {
        val home = repoFile("app/src/release/kotlin/me/ditom/downwind/HomeViewModel.kt").readText()
        val told = home.indexOf("downloads.lookedUp(result)")
        assertTrue(told >= 0)
        assertTrue(told < home.indexOf("if (gate.admits(ticket)) show(result)"))
    }

    @Test
    fun interruptStopsEveryRunningJobAndKeepsTheirData() {
        val manager = manager(limit = 2)
        val (a, b) = listOf("a", "b").map(::record)
        manager.add(a)
        manager.add(b)
        manager.interrupt()
        assertEquals(StopKind.INTERRUPT, runner.stops[a.id])
        assertEquals(StopKind.INTERRUPT, runner.stops[b.id])
        runner.finish(a.id, JobEnd.NotStarted("STOPPED", jobSpecific = false))
        runner.finish(b.id, JobEnd.NotStarted("STOPPED", jobSpecific = false))
        assertEquals(JobPhase.INTERRUPTED, phase(a))
        assertEquals(JobPhase.INTERRUPTED, phase(b))
        assertTrue(manager.state.activeJobs.isEmpty())
    }

    @Test
    fun aStopIsRequestedOncePerJob() {
        val manager = manager(limit = 2)
        val a = record("a")
        manager.add(a)
        manager.pause(a.id)
        manager.cancel(a.id)
        assertEquals(StopKind.PAUSE, runner.stops[a.id])
        assertEquals(1, runner.stopCount)
    }

    // ----- Engine changes, order, stale callbacks -----

    @Test
    fun anEngineChangeNeedsEveryJobToHaveEndedAndHoldsTheQueue() {
        val manager = manager(limit = 2)
        val (a, b, c) = listOf("a", "b", "c").map(::record)
        manager.add(a)
        manager.add(b)
        assertFalse(manager.beginEngineChange())
        runner.finish(a.id, saved(a))
        assertFalse(manager.beginEngineChange())
        runner.finish(b.id, saved(b))
        assertTrue(manager.beginEngineChange())
        manager.add(c)
        assertTrue(manager.state.activeJobs.isEmpty())
        manager.endEngineChange()
        manager.startQueue()
        assertEquals(listOf(c.id), ids(manager))
    }

    @Test
    fun movingSkipsEveryRunningJob() {
        val manager = manager(limit = 2)
        val (a, b, c, d) = listOf("a", "b", "c", "d").map(::record)
        listOf(a, b, c, d).forEach(manager::add)
        manager.move(d.id, up = true)
        manager.move(d.id, up = true)
        manager.move(d.id, up = true)
        assertEquals(listOf(a.id, b.id, d.id, c.id), manager.state.items.map { it.record.id })
    }

    @Test
    fun aLateCallbackOfAnEndedJobChangesNothing() {
        val manager = manager(limit = 2)
        val (a, b, c) = listOf("a", "b", "c").map(::record)
        listOf(a, b, c).forEach(manager::add)
        runner.finish(a.id, saved(a))
        assertEquals(listOf(b.id, c.id), ids(manager))
        // The first job reports again, and sends progress: neither reaches the jobs that run now.
        runner.finish(a.id, JobEnd.Finished(continueQueue = false, message = "again"))
        runner.progress(a.id, DownloadUpdate(DownloadStage.TRANSFERRING))
        assertEquals(listOf(b.id, c.id), ids(manager))
        assertTrue(manager.state.running)
        assertNull(manager.state.activeFor(b.id)?.update)
    }

    @Test
    fun eachJobKeepsItsOwnProgressAndStopState() {
        val manager = manager(limit = 2)
        val (a, b) = listOf("a", "b").map(::record)
        manager.add(a)
        manager.add(b)
        runner.progress(a.id, DownloadUpdate(DownloadStage.TRANSFERRING))
        runner.progress(b.id, DownloadUpdate(DownloadStage.PROCESSING))
        assertEquals(DownloadStage.TRANSFERRING, manager.state.activeFor(a.id)?.update?.stage)
        assertEquals(DownloadStage.PROCESSING, manager.state.activeFor(b.id)?.update?.stage)
        manager.pause(a.id)
        assertEquals(StopKind.PAUSE, manager.state.activeFor(a.id)?.stopping)
        assertNull(manager.state.activeFor(b.id)?.stopping)
        assertEquals(DownloadStage.PROCESSING, manager.state.activeFor(b.id)?.update?.stage)
    }

    // ----- Names, duplicates, restarts -----

    @Test
    fun theSameVideoInTwoFormatsRunsAtOnceAndAnExactDuplicateIsRefused() {
        val manager = manager(limit = 2)
        val audio = record("same", "aac-lc.m4a")
        val other = record("same", "he-aac.m4a")
        manager.add(audio)
        assertEquals(AddResult.ADDED, manager.add(other))
        assertEquals(setOf(audio.id, other.id), ids(manager).toSet())
        assertTrue(audio.displayName != other.displayName)
        assertEquals(AddResult.DUPLICATE, manager.add(record("same", "aac-lc.m4a")))
    }

    @Test
    fun aWaitingJobWithARunningJobsFileNameIsNotStartedBesideIt() {
        val manager = manager(limit = 2)
        val first = record("same")
        // Bypassing the queue's own duplicate rule: a second entry with the same output name.
        val twin = record("same").copy(order = first.order + 1)
        manager.add(first)
        journal.save(twin.copy(phase = JobPhase.QUEUED))
        manager.startQueue()
        assertEquals(listOf(first.id), ids(manager))
        runner.finish(first.id, saved(first))
        assertEquals(listOf(twin.id), ids(manager))
    }

    @Test
    fun aRestartStartsNothingAndRecoversEveryJobThatWasRunning() {
        val first = manager(limit = 2)
        val (a, b, c) = listOf("a", "b", "c").map(::record)
        listOf(a, b, c).forEach(first::add)
        assertEquals(2, runner.started.size)

        val restarted = DownloadManager(
            DownloadQueue(journal, check) { clock++ }, history, Runner(), post = { it() }, limit = 2,
        )
        restarted.load(Executor { it.run() }) { recoverDownloads(journal, check, history, clock++) }
        assertTrue(restarted.state.activeJobs.isEmpty())
        assertFalse(restarted.state.running)
        assertEquals(JobPhase.INTERRUPTED, phase(a))
        assertEquals(JobPhase.INTERRUPTED, phase(b))
        assertEquals(JobPhase.QUEUED, phase(c))
        assertEquals(QueueSummary.STOPPED, queueSummary(restarted.state))
    }

    @Test
    fun recoveryTreatsEachOfSeveralPublishingJobsOnItsOwnEvidence() {
        val committed = record("a").copy(
            phase = JobPhase.PUBLISHING, pendingUri = "content://media/external/downloads/11",
            outputSha256 = "a".repeat(64), outputBytes = 1_000, publishStartedAtSeconds = 1_800_000_000,
        )
        val pending = record("b").copy(
            phase = JobPhase.PUBLISHING, pendingUri = "content://media/external/downloads/12",
            outputSha256 = "b".repeat(64), outputBytes = 1_000, publishStartedAtSeconds = 1_800_000_000,
        )
        val running = record("c").copy(phase = JobPhase.RUNNING)
        listOf(committed, pending, running).forEach(journal::save)
        states[committed.pendingUri!!] = PublicationCheck.State.Committed(committed.displayName, "audio/mp4", true)
        states[pending.pendingUri!!] = PublicationCheck.State.Pending

        val manager = manager(limit = 2, recover = true)
        assertEquals(listOf(committed.displayName), history.list().map { it.displayName })
        assertNull(journal.load(committed.id))
        assertEquals(JobPhase.INTERRUPTED, phase(pending))
        assertNull(journal.load(pending.id)?.pendingUri)
        assertEquals(JobPhase.INTERRUPTED, phase(running))
        assertTrue(runner.started.isEmpty())
        assertTrue(manager.state.activeJobs.isEmpty())
    }

    // ----- Rules the screens and the service use -----

    @Test
    fun headerAndStartFollowTheQueueState() {
        fun item(phase: JobPhase) = QueueItem(record("x").copy(phase = phase), 0)
        val running = listOf(ActiveDownload("a", "A"), ActiveDownload("b", "B"))
        val waiting = listOf(item(JobPhase.QUEUED))
        assertEquals(QueueSummary.LOADING, queueSummary(QueueState()))
        assertEquals(QueueSummary.EMPTY, queueSummary(QueueState(ready = true)))
        assertEquals(QueueSummary.ENGINE_CHANGING, queueSummary(QueueState(ready = true, changingEngine = true)))
        assertEquals(QueueSummary.DOWNLOADING, queueSummary(QueueState(ready = true, activeJobs = running, running = true)))
        assertEquals(QueueSummary.DOWNLOADING,
            queueSummary(QueueState(ready = true, activeJobs = running, items = waiting, running = true)))
        assertEquals(QueueSummary.DOWNLOADING_ON_HOLD,
            queueSummary(QueueState(ready = true, activeJobs = running.take(1), items = waiting, running = false)))
        assertEquals(QueueSummary.STOPPED, queueSummary(QueueState(ready = true, items = waiting)))
        assertEquals(QueueSummary.IDLE, queueSummary(QueueState(ready = true, items = listOf(item(JobPhase.PAUSED)))))

        assertTrue(offersStart(QueueState(ready = true, items = waiting)))
        assertTrue(offersStart(QueueState(ready = true, activeJobs = running.take(1), items = waiting, running = false)))
        assertFalse(offersStart(QueueState(ready = true, activeJobs = running.take(1), items = waiting, running = true)))
        assertFalse(offersStart(QueueState(ready = true)))
        assertFalse(offersStart(QueueState(items = waiting)))
    }

    @Test
    fun theHoldNoticeAppearsOnlyWhenAnotherJobRunsAndOthersWait() {
        fun item() = QueueItem(record("x").copy(phase = JobPhase.QUEUED), 0)
        val both = listOf(ActiveDownload("a", "A"), ActiveDownload("b", "B"))
        assertTrue(pauseHoldsWaitingJobs(QueueState(ready = true, activeJobs = both, items = listOf(item()), running = true), "a"))
        // Nothing waits, or nothing else runs, or the queue is already on hold, or the job is already stopping.
        assertFalse(pauseHoldsWaitingJobs(QueueState(ready = true, activeJobs = both, running = true), "a"))
        assertFalse(pauseHoldsWaitingJobs(QueueState(ready = true, activeJobs = both.take(1), items = listOf(item()), running = true), "a"))
        assertFalse(pauseHoldsWaitingJobs(QueueState(ready = true, activeJobs = both, items = listOf(item()), running = false), "a"))
        assertFalse(pauseHoldsWaitingJobs(
            QueueState(ready = true, activeJobs = listOf(ActiveDownload("a", "A", stopping = StopKind.PAUSE), both[1]),
                items = listOf(item()), running = true), "a"))
        assertFalse(pauseHoldsWaitingJobs(QueueState(ready = true, activeJobs = both, items = listOf(item()), running = true), "z"))
    }

    @Test
    fun aNotificationActionReachesOnlyTheJobItNames() {
        val state = QueueState(ready = true, activeJobs = listOf(ActiveDownload("a", "A"), ActiveDownload("b", "B")))
        assertEquals("a", notificationTarget("a", state))
        assertEquals("b", notificationTarget("b", state))
        // A job that ended, a missing id and an unknown id never fall back to a running job.
        assertNull(notificationTarget("gone", state))
        assertNull(notificationTarget(null, state))
        assertNull(notificationTarget("a", QueueState(ready = true)))
    }

    @Test
    fun aNewDownloadWaitsOnlyWhenNoSlotIsFreeOrOthersWait() {
        val running = listOf(ActiveDownload("a", "A"))
        assertFalse(addedJobWaits(QueueState(ready = true, limit = 2, activeJobs = running)))
        assertTrue(addedJobWaits(QueueState(ready = true, limit = 1, activeJobs = running)))
        assertTrue(addedJobWaits(QueueState(ready = true, limit = 2, activeJobs = running,
            items = listOf(QueueItem(record("w").copy(phase = JobPhase.QUEUED), 0)))))
        assertFalse(addedJobWaits(QueueState(ready = true)))
    }

    @Test
    fun theDockCountsEveryRunningAndWaitingJobAndTheDrainWaitsForAllOfThem() {
        val waiting = QueueItem(record("w").copy(phase = JobPhase.QUEUED), 0)
        val both = listOf(ActiveDownload("a", "A"), ActiveDownload("b", "B"))
        assertEquals(3, activeJobCount(QueueState(items = listOf(waiting), activeJobs = both)))

        val drain = QueueDrain()
        drain.jobEnded("a", savedFile = true)
        // One job saved but the other still runs: not yet an emptied queue.
        assertFalse(drain.emptiedBy(QueueState(activeJobs = both.drop(1))))
        drain.jobEnded("b", savedFile = true)
        assertTrue(drain.emptiedBy(QueueState()))
    }

    @Test
    fun theStoredLimitIsReadSafely() {
        assertEquals(1, parseConcurrentDownloads(null))
        assertEquals(1, parseConcurrentDownloads(0))
        assertEquals(1, parseConcurrentDownloads(-3))
        assertEquals(1, parseConcurrentDownloads(MAX_CONCURRENT_JOBS + 1))
        assertEquals(1, parseConcurrentDownloads(1))
        assertEquals(MAX_CONCURRENT_JOBS, parseConcurrentDownloads(MAX_CONCURRENT_JOBS))
    }

    // ----- Python and Kotlin agree on the counts -----

    @Test
    fun theDnsSlotsCoverEveryDownloadPlusOneLookupThatHasNotReturned() {
        val source = repoFile("tools/native-probe/downwind_https.py").readText()
        val slots = Regex("^DNS_SLOTS = (\\d+)$", RegexOption.MULTILINE).find(source)?.groupValues?.get(1)?.toInt()
        assertEquals(MAX_CONCURRENT_JOBS + 1, slots)
        assertTrue(source.contains("DNS_SLOT = BoundedSemaphore(DNS_SLOTS)"))
    }

    @Test
    fun videoLookupsNeverUseTheDownloadDnsSlots() {
        val listing = repoFile("app/src/engine/assets/youtube_metadata.py").readText()
        assertFalse(listing.contains("DNS_SLOT"))
        // The only thing it takes from the transfer's HTTPS module is a size limit; it resolves names itself.
        val uses = listing.lines().filter { it.contains("downwind_https") }.map { it.trim() }
        assertEquals(listOf("from downwind_https import RANGE_STREAM_LIMIT"), uses)
        assertTrue(listing.contains("getaddrinfo"))
    }

    private fun repoFile(path: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, path)
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("$path not found above ${File("").absolutePath}")
    }

    /** A runner that keeps every job's callbacks, so a test ends them in any order. */
    private class Runner : JobRunner {
        val started = mutableListOf<String>()
        val stops = HashMap<String, StopKind>()
        var stopCount = 0
        private val ends = HashMap<String, (JobEnd) -> Unit>()
        private val updates = HashMap<String, (DownloadUpdate) -> Unit>()

        override fun run(record: DownloadRecord, onUpdate: (DownloadUpdate) -> Unit, onEnd: (JobEnd) -> Unit): JobControl {
            started += record.id
            ends[record.id] = onEnd
            updates[record.id] = onUpdate
            return JobControl {
                stops[record.id] = it
                stopCount++
            }
        }

        fun finish(id: String, result: JobEnd) = checkNotNull(ends[id]).invoke(result)

        fun progress(id: String, update: DownloadUpdate) = checkNotNull(updates[id]).invoke(update)
    }
}
