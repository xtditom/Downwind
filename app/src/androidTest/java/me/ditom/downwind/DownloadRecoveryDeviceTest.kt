package me.ditom.downwind

import android.content.ContentValues
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns.DISPLAY_NAME
import android.provider.MediaStore.MediaColumns.IS_PENDING
import android.provider.MediaStore.MediaColumns.MIME_TYPE
import android.provider.MediaStore.MediaColumns.RELATIVE_PATH
import android.util.Log
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import me.ditom.downwind.download.DownloadHistory
import me.ditom.downwind.download.DownloadJob
import me.ditom.downwind.download.DownloadJournal
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadPlan
import me.ditom.downwind.download.DownloadRecord
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.download.JobHandle
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.RetainedJob
import me.ditom.downwind.download.RetainedStreamTransfer
import me.ditom.downwind.download.StreamRecord
import me.ditom.downwind.download.hex
import me.ditom.downwind.download.removePublication
import me.ditom.downwind.download.recoverDownloads
import me.ditom.downwind.engine.PythonRuntime
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.NativeMediaTools
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.MediaStorePublications
import me.ditom.downwind.storage.PublicationListener
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferRole
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Persistent recovery with offline fixtures served as validated range streams: interruption and Resume,
 * user cancellation, a changed source, and publication recovery. The process-death cases are opt-in and
 * run in two instrumentation runs: `-e recoveryPhase kill-transfer|kill-processing|kill-publishing` kills
 * this process at that point, then `-e recoveryPhase verify` recovers and resumes the job.
 */
@RunWith(AndroidJUnit4::class)
class DownloadRecoveryDeviceTest {
    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val rows = Collections.synchronizedSet(mutableSetOf<Uri>())
    private val publisher = MediaPublisher(resolver) { uri ->
        rows += uri
        resolver.openOutputStream(uri, "wt")
    }
    private val coordinator = PythonProbe.referenceDownloadCoordinator(publisher)
    private val check = MediaStorePublications(resolver, context.packageName)
    private val downloads = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val phase = InstrumentationRegistry.getArguments().getString("recoveryPhase")
    private val journal = DownloadJournal(File(context.noBackupFilesDir, if (phase == null) "jobs-recovery-test" else "jobs-recovery-kill"))
    private val history = DownloadHistory(File(context.noBackupFilesDir, "history-recovery-test"))
    private val processor = MediaPostprocessor(context.cacheDir, NativeMediaTools(File(context.applicationInfo.nativeLibraryDir)),
        inputRoots = listOf(journal.root))
    private val videoBytes = fixture("h264.mp4").size.toLong()
    private val audioBytes = fixture("aac.m4a").size.toLong()
    private val plan = DownloadPlan.Merge(source("video.mp4", videoBytes), source("audio.m4a", audioBytes))
    private val initialStaging = staging()

    @After
    fun tearDown() {
        rows.forEach { runCatching { resolver.delete(it, null, null) } }
        if (phase == null || phase == "verify") {
            journal.root.deleteRecursively()
            File(context.noBackupFilesDir, "history-recovery-test").deleteRecursively()
        }
    }

    @Test
    fun interruptionKeepsDataAndResumeCompletesTheSameFile() {
        assumeTrue(phase == null)
        val baseline = published(execute(newHandle(), "RESUMABLE").first)
        val before = rows.toSet()

        val handle = newHandle()
        val (stopped, _) = execute(handle, "RESUMABLE_PACED") { job, update ->
            if (update.stream == TransferRole.VIDEO_ONLY && (update.streamProgress?.downloadedBytes ?: 0) >= 4_000) job.interrupt()
        }
        assertEquals(DownloadOutcome.Cancelled(interrupted = true), stopped.outcome)
        assertTrue(stopped.retainedForResume)
        val kept = checkNotNull(journal.load(handle.id))
        assertEquals(JobPhase.INTERRUPTED, kept.phase)
        val part = File(journal.streamDirectory(handle.id, TransferRole.VIDEO_ONLY), "${RetainedJob.MEDIA}.part")
        val keptBytes = part.length()
        assertTrue("kept $keptBytes", keptBytes in 4_000 until videoBytes)
        // The interrupted run created no Downloads entry.
        assertEquals(before, rows.toSet())

        val (resumed, updates) = execute(JobHandle(journal, kept), "RESUMABLE")
        // The resumed transfer starts from the kept bytes instead of zero.
        val first = updates.first { it.stream == TransferRole.VIDEO_ONLY && it.streamProgress != null &&
            it.stage == DownloadStage.TRANSFERRING && it.streamProgress.downloadedBytes > 0 }
        assertTrue("first=${first.streamProgress} kept=$keptBytes", first.streamProgress!!.downloadedBytes >= keptBytes)
        assertEquals(baseline, published(resumed))
        assertNull(journal.load(handle.id))
        assertFalse(journal.directory(handle.id).exists())
        assertEquals(handle.record().displayName, history.load(handle.id)?.displayName)
        assertEquals(initialStaging, staging())
        Log.i(TAG, "Resume PASS kept=$keptBytes first=${first.streamProgress!!.downloadedBytes} sha=$baseline")
    }

    @Test
    fun userCancellationDiscardsKeptDataAndPendingEntries() {
        assumeTrue(phase == null)
        val handle = newHandle()
        val (result, _) = execute(handle, "RESUMABLE_PACED") { job, update ->
            if ((update.streamProgress?.downloadedBytes ?: 0) >= 2_000) job.cancel()
        }
        assertEquals(DownloadOutcome.Cancelled(), result.outcome)
        assertFalse(result.retainedForResume)
        assertCancelledWithoutData(handle.id)
        assertTrue(rows.isEmpty())
        assertEquals(initialStaging, staging())

        // Cancelling during publication removes the pending entry and the job.
        val publishing = newHandle()
        val (late, _) = execute(publishing, "RESUMABLE") { job, update ->
            if (update.stage == DownloadStage.PUBLISHING) job.cancel()
        }
        assertTrue(late.outcome is DownloadOutcome.Cancelled)
        assertCancelledWithoutData(publishing.id)
        assertTrue(rows.all { pending(it) == null })
    }

    @Test
    fun changedSourceRestartsTheStreamInsteadOfReusingBytes() {
        assumeTrue(phase == null)
        val baseline = published(execute(newHandle(), "RESUMABLE").first)
        val handle = newHandle()
        execute(handle, "RESUMABLE_PACED") { job, update ->
            if (update.stream == TransferRole.VIDEO_ONLY && (update.streamProgress?.downloadedBytes ?: 0) >= 4_000) job.interrupt()
        }
        val kept = checkNotNull(journal.load(handle.id))
        // The same itag and size, but the server now reports another validator for the representation.
        val (resumed, updates) = execute(JobHandle(journal, kept), "RESUMABLE_CHANGED")
        val video = updates.filter { it.stream == TransferRole.VIDEO_ONLY && it.stage == DownloadStage.TRANSFERRING }
            .mapNotNull { it.streamProgress?.downloadedBytes }.filter { it > 0 }
        assertTrue("video progress $video", video.first() < 4_000)
        assertEquals(baseline, published(resumed))
    }

    @Test
    fun interruptedPublicationIsRemovedAndPublishedOnce() {
        assumeTrue(phase == null)
        val handle = newHandle()
        // Both streams complete, then stop during the merge.
        execute(handle, "RESUMABLE") { job, update -> if (update.stage == DownloadStage.PROCESSING) job.interrupt() }
        var kept = checkNotNull(journal.load(handle.id))
        assertTrue(kept.complete)
        // As if a later attempt died after creating its pending entry and recording it.
        val stale = insert(kept.displayName, pending = true, ByteArray(1024) { 7 })
        journal.save(kept.copy(phase = JobPhase.PUBLISHING, publishStartedAtSeconds = System.currentTimeMillis() / 1000 - 1,
            pendingUri = stale.toString()))
        kept = recover(handle.id)
        assertNull(pending(stale))
        assertEquals(JobPhase.INTERRUPTED, kept.phase)

        val (resumed, _) = execute(JobHandle(journal, kept), "RESUMABLE", online = false)
        published(resumed)
        assertEquals(1, rows.count { pending(it) != null })
        assertFalse(journal.directory(handle.id).exists())
    }

    @Test
    fun committedPublicationIsReportedWithoutAnotherCopy() {
        assumeTrue(phase == null)
        val data = ByteArray(4096) { (it % 251).toByte() }
        val sha = MessageDigest.getInstance("SHA-256").digest(data).hex()
        for (verified in listOf(true, false)) {
            val record = newRecord()
            val committed = insert(record.displayName, pending = false, data)
            journal.save(record.copy(phase = JobPhase.PUBLISHING, publishStartedAtSeconds = System.currentTimeMillis() / 1000,
                pendingUri = committed.toString(), outputBytes = data.size.toLong(),
                outputSha256 = if (verified) sha else "0".repeat(64)))
            val saved = recoverDownloads(journal, check, history, System.currentTimeMillis()).single()
            assertEquals(committed.toString(), saved.uri)
            assertEquals(saved, history.load(record.id))
            assertEquals(verified, saved.verified)
            assertEquals(0, pending(committed))
            assertNull(journal.load(record.id))
        }
    }

    @Test
    fun unrecordedPendingEntryIsFoundOnlyByThisJobsNameAndTime() {
        assumeTrue(phase == null)
        val record = newRecord()
        val started = System.currentTimeMillis() / 1000
        val ours = insert(record.displayName, pending = true, ByteArray(10))
        val numbered = insert(record.displayName, pending = true, ByteArray(10))
        val other = insert("Downwind-Other-${UUID.randomUUID().toString().take(8)}.mp4", pending = true, ByteArray(10))
        val finished = insert(record.displayName, pending = false, ByteArray(10))
        Log.i(TAG, "orphan names=${listOf(ours, numbered, finished).map(::displayName)}")
        journal.save(record.copy(phase = JobPhase.PUBLISHING, publishStartedAtSeconds = started))
        val kept = recover(record.id)
        assertNull(pending(ours))
        assertNull(pending(numbered))
        assertEquals(1, pending(other))
        assertEquals(0, pending(finished))
        assertNull(kept.publishStartedAtSeconds)

        // An entry created before the job's publication started is not the job's.
        val earlier = newRecord().copy(displayName = record.displayName)
        val before = insert(record.displayName, pending = true, ByteArray(10))
        journal.save(earlier.copy(phase = JobPhase.PUBLISHING, publishStartedAtSeconds = System.currentTimeMillis() / 1000 + 60))
        recover(earlier.id)
        assertEquals(1, pending(before))
    }

    /**
     * Two jobs publishing at once whose names look like numbered variants of each other. One is cancelled in the window
     * before its entry is recorded, so its clean-up searches by name: it removes its own row and never the other job's,
     * whether that row is recorded in the other job's journal or not yet.
     */
    @Test
    fun cleaningUpOneJobsUnrecordedEntryLeavesAnotherJobsNumberedLookalike() {
        assumeTrue(phase == null)
        val stem = "Downwind-Collide-${UUID.randomUUID().toString().take(8)}"
        val started = System.currentTimeMillis() / 1000
        val first = newRecord().copy(displayName = "$stem.mp4", phase = JobPhase.PUBLISHING, publishStartedAtSeconds = started)
        val ownRow = insert(first.displayName, pending = true, ByteArray(10))
        val recordedRow = insert("$stem (1).mp4", pending = true, ByteArray(10))
        val second = newRecord().copy(displayName = "$stem (1).mp4", phase = JobPhase.PUBLISHING,
            publishStartedAtSeconds = started, pendingUri = recordedRow.toString())
        val unrecordedRow = insert("$stem (2).mp4", pending = true, ByteArray(10))
        val third = newRecord().copy(displayName = "$stem (2).mp4", phase = JobPhase.PUBLISHING, publishStartedAtSeconds = started)
        listOf(first, second, third).forEach(journal::save)
        assertEquals("$stem.mp4", displayName(ownRow))

        val cleaned = removePublication(check, first, journal.others(first))
        assertNull("the job's own entry is removed", pending(ownRow))
        assertEquals("a recorded entry of another job stays", 1, pending(recordedRow))
        assertEquals("an unrecorded entry named for another job stays", 1, pending(unrecordedRow))
        assertNull(cleaned?.publishStartedAtSeconds)
    }

    /** Opt-in phase 1: start a job and kill this process at the requested point. */
    @Test
    fun processDeath() {
        assumeTrue(phase?.startsWith("kill-") == true)
        journal.root.deleteRecursively()
        val handle = newHandle()
        Log.i(TAG, "Killing at $phase job=${handle.id}")
        val kill = { Log.i(TAG, "Process killed at $phase"); Process.killProcess(Process.myPid()) }
        execute(handle, if (phase == "kill-transfer") "RESUMABLE_PACED" else "RESUMABLE", listener = { inner ->
            object : PublicationListener by inner {
                override fun pending(uri: Uri) {
                    inner.pending(uri)
                    if (phase == "kill-publishing") kill()
                }
            }
        }) { _, update ->
            if (phase == "kill-transfer" && update.stream == TransferRole.AUDIO_ONLY &&
                (update.streamProgress?.downloadedBytes ?: 0) >= 2_000 ||
                phase == "kill-processing" && update.stage == DownloadStage.PROCESSING) kill()
        }
        throw AssertionError("The process was not killed")
    }

    /** Opt-in phase 2: recover what the killed process left and resume it. */
    @Test
    fun recoveryAfterProcessDeath() {
        assumeTrue(phase == "verify")
        val kept = recover(journal.entries().single().first)
        assertEquals(JobPhase.INTERRUPTED, kept.phase)
        assertEquals("PROCESS_STOPPED", kept.reason)
        assertNull(kept.pendingUri)
        val leftovers = pendingNamed(kept.displayName)
        assertTrue("pending entries left: $leftovers", leftovers.isEmpty())
        val video = kept.stream(TransferRole.VIDEO_ONLY)
        Log.i(TAG, "Recovered complete=${kept.streams.map { it.completed != null }}")
        assertNotNull("the video stream finished before the kill", video.completed)

        val (resumed, _) = execute(JobHandle(journal, kept), "RESUMABLE", online = !kept.complete)
        val resumedSha = published(resumed)
        val baseline = published(execute(newHandle(), "RESUMABLE").first)
        assertEquals(baseline, resumedSha)
        assertEquals(initialStaging, staging())
        Log.i(TAG, "Recovery after process death PASS sha=$resumedSha")
    }

    private fun execute(
        handle: JobHandle,
        mode: String,
        online: Boolean = true,
        listener: (PublicationListener) -> PublicationListener = { it },
        onUpdate: (DownloadJob, DownloadUpdate) -> Unit = { _, _ -> },
    ): Pair<DownloadResult, List<DownloadUpdate>> {
        val job = RetainedJob(journal, handle, check, history)
        val base = RetainedStreamTransfer { request, directory, transferJob, update ->
            val key = if (request.role == TransferRole.VIDEO_ONLY) "video-1" else "audio-1"
            PythonRuntime.engine.downloadStager(context, request, "$mode:fixture:key=$key", retained = directory)
                .stage(transferJob, update)
        }
        val updates = Collections.synchronizedList(mutableListOf<DownloadUpdate>())
        val ready = CountDownLatch(1)
        val done = CountDownLatch(1)
        var accepted: DownloadJob? = null
        var result: DownloadResult? = null
        val start = coordinator.start(handle.record().displayName, plan, job.transfer(online, base), processor, 90_000,
            listener(job.publication), onUpdate = { update ->
                updates += update
                if (ready.await(5, SECONDS)) onUpdate(checkNotNull(accepted), update)
            }) {
            result = job.finish(it)
            done.countDown()
        }
        accepted = (start as DownloadStart.Accepted).job.also { it.onCancel = { handle.markCancelling() } }
        ready.countDown()
        assertTrue("job did not finish", done.await(90, SECONDS))
        return checkNotNull(result) to updates.toList()
    }

    private fun recover(id: String): DownloadRecord {
        recoverDownloads(journal, check, history, System.currentTimeMillis())
        return checkNotNull(journal.load(id))
    }

    private fun assertCancelledWithoutData(id: String) {
        val record = checkNotNull(journal.load(id))
        assertEquals(JobPhase.CANCELLED, record.phase)
        assertEquals(0L, journal.keptBytes(record))
        assertTrue(TransferRole.entries.none { journal.streamDirectory(id, it).exists() })
    }

    private fun published(result: DownloadResult): String {
        val saved = result.outcome as? DownloadOutcome.Saved ?: throw AssertionError("Not saved: $result")
        val bytes = checkNotNull(resolver.openInputStream(saved.publication.uri)).use { it.readBytes() }
        assertEquals("ftyp", bytes.decodeToString(4, 8))
        assertEquals(0, pending(saved.publication.uri))
        return MessageDigest.getInstance("SHA-256").digest(bytes).hex()
    }

    private fun newRecord() = DownloadRecord(
        id = UUID.randomUUID().toString(), createdAtMillis = System.currentTimeMillis(), source = "fixture",
        format = "fixture.mp4", title = "Recovery fixture",
        displayName = "Downwind-Recovery-${UUID.randomUUID().toString().take(8)}.mp4", mimeType = "video/mp4",
        streams = listOf(StreamRecord(TransferRole.VIDEO_ONLY, "136", videoBytes, "1"),
            StreamRecord(TransferRole.AUDIO_ONLY, "140", audioBytes, "1")),
    )

    private fun newHandle() = JobHandle(journal, newRecord())

    private fun insert(name: String, pending: Boolean, data: ByteArray): Uri {
        val uri = checkNotNull(resolver.insert(downloads, ContentValues().apply {
            put(DISPLAY_NAME, name)
            put(MIME_TYPE, "video/mp4")
            put(RELATIVE_PATH, MediaPublisher.DESTINATION)
            put(IS_PENDING, 1)
        }))
        rows += uri
        checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(data) }
        if (!pending) assertEquals(1, resolver.update(uri, ContentValues().apply { put(IS_PENDING, 0) }, null, null))
        return uri
    }

    private fun pending(uri: Uri): Int? =
        resolver.query(uri, arrayOf(IS_PENDING), null, null, null)?.use { if (it.moveToFirst()) it.getInt(0) else null }

    private fun displayName(uri: Uri): String? =
        resolver.query(uri, arrayOf(DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

    private fun pendingNamed(name: String): List<String> {
        val stem = name.substringBeforeLast('.')
        @Suppress("DEPRECATION")
        val all = MediaStore.setIncludePending(downloads)
        return resolver.query(all, arrayOf(DISPLAY_NAME), "$IS_PENDING = 1 AND $DISPLAY_NAME LIKE ?", arrayOf("$stem%"), null)
            ?.use { buildList { while (it.moveToNext()) add(it.getString(0)) } }.orEmpty()
    }

    private fun staging(): Set<File> = context.cacheDir.listFiles().orEmpty().filter {
        it.name.startsWith("transfer-") || it.name.startsWith("postprocess-")
    }.toSet()

    private fun fixture(name: String) = context.assets.open("python-probe/media-fixtures/$name").use { it.readBytes() }

    private fun source(name: String, size: Long) =
        TransferRequest("https://transfer.invalid/$name", 32_768, 30_000, size, TransferRole.PROGRESSIVE)

    companion object {
        private const val TAG = "DownwindRecovery"
    }
}
