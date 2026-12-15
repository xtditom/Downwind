package me.ditom.downwind

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.Collections
import java.util.UUID
import java.util.concurrent.Executor
import me.ditom.downwind.background.describe
import me.ditom.downwind.download.DownloadHistory
import me.ditom.downwind.download.DownloadJournal
import me.ditom.downwind.download.DownloadManager
import me.ditom.downwind.download.DownloadPlan
import me.ditom.downwind.download.DownloadQueue
import me.ditom.downwind.download.DownloadRecord
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.download.JobControl
import me.ditom.downwind.download.JobEnd
import me.ditom.downwind.download.JobHandle
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.JobRunner
import me.ditom.downwind.download.RetainedJob
import me.ditom.downwind.download.RetainedStreamTransfer
import me.ditom.downwind.download.StopKind
import me.ditom.downwind.download.StreamRecord
import me.ditom.downwind.download.recoverDownloads
import me.ditom.downwind.engine.PythonRuntime
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.NativeMediaTools
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.MediaStorePublications
import me.ditom.downwind.storage.PublicationListener
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferResult
import me.ditom.downwind.transfer.TransferRole

/**
 * The real queue, journal, history, transfer, merge and publication with offline fixtures in place of
 * YouTube. [modes] choose each job's fixture behaviour by record id: RESUMABLE, RESUMABLE_PACED (about
 * 12 s of transfer), FAIL_ONCE or THROW (an unexpected exception inside the job).
 */
internal class FixtureQueue(private val context: Context, name: String) {
    private val resolver = context.contentResolver
    private val main = Handler(Looper.getMainLooper())
    val directory = File(context.noBackupFilesDir, name)
    val journal = DownloadJournal(File(directory, "jobs"))
    val history = DownloadHistory(File(directory, "history"))
    val check = MediaStorePublications(resolver, context.packageName)
    val rows: MutableSet<Uri> = Collections.synchronizedSet(mutableSetOf())
    val modes: MutableMap<String, String> = Collections.synchronizedMap(mutableMapOf())
    private val handles = java.util.concurrent.ConcurrentHashMap<String, JobHandle>()
    private val publisher = MediaPublisher(resolver) { uri ->
        rows += uri
        resolver.openOutputStream(uri, "wt")
    }
    private val coordinator = PythonProbe.referenceDownloadCoordinator(publisher)
    // One processor per job, as the engine builds it: a processor runs one stage at a time.
    private fun newProcessor() = MediaPostprocessor(context.cacheDir,
        NativeMediaTools(File(context.applicationInfo.nativeLibraryDir)), inputRoots = listOf(journal.root))
    private val videoBytes = fixture("h264.mp4")
    private val audioBytes = fixture("aac.m4a")
    private val plan = DownloadPlan.Merge(source("video.mp4", videoBytes), source("audio.m4a", audioBytes))

    private val runner = JobRunner { record, onUpdate, onEnd -> run(record, onUpdate, onEnd) }

    lateinit var manager: DownloadManager
        private set

    /** Asked before a job's first stream; false refuses it for lack of space, as the engine's space ledger does. */
    @Volatile
    var admission: ((String) -> Boolean)? = null

    /** Called, after the journal has recorded it, each time a job's pending Downloads entry exists. */
    @Volatile
    var onPendingEntry: ((Uri) -> Unit)? = null

    /** A manager over the same journal and history, as a new process would build it. */
    fun open(onActive: () -> Unit = {}, limit: Int = 1): DownloadManager {
        onMain {
            manager = DownloadManager(DownloadQueue(journal, check), history, runner, post = { main.post(it) },
                onActive = onActive, limit = limit)
            manager.load(Executor { PythonRuntime.engine.worker.execute(it) }) {
                recoverDownloads(journal, check, history, System.currentTimeMillis())
            }
        }
        await("recovery") { manager.state.ready }
        return manager
    }

    fun record(mode: String, label: String): DownloadRecord {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        modes[id] = mode
        return DownloadRecord(
            id = id, createdAtMillis = now, source = "fixture-$label", format = "fixture.mp4",
            title = "Queue fixture $label", displayName = "Downwind-Queue-$label-${id.take(8)}.mp4",
            mimeType = "video/mp4",
            streams = listOf(StreamRecord(TransferRole.VIDEO_ONLY, "136", videoBytes, "1"),
                StreamRecord(TransferRole.AUDIO_ONLY, "140", audioBytes, "1")),
        )
    }

    fun phase(record: DownloadRecord): JobPhase? = journal.load(record.id)?.phase

    fun delete() {
        rows.forEach { runCatching { resolver.delete(it, null, null) } }
        history.list().forEach { runCatching { resolver.delete(Uri.parse(it.uri), null, null) } }
        directory.deleteRecursively()
    }

    fun <T> onMain(action: () -> T): T {
        var result: T? = null
        var failure: Throwable? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            try {
                result = action()
            } catch (error: Throwable) {
                failure = error
            }
        }
        failure?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    fun await(what: String, millis: Long = 60_000, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + millis
        while (!onMain(condition)) {
            if (SystemClock.elapsedRealtime() > deadline) {
                throw AssertionError("Timed out waiting for $what: " + onMain { manager.state })
            }
            SystemClock.sleep(50)
        }
    }

    /** Starts [record] on the coordinator directly, without the queue (for capacity and failure checks). */
    fun startDirect(record: DownloadRecord, onUpdate: (DownloadUpdate) -> Unit, onEnd: (JobEnd) -> Unit): DownloadStart =
        begin(record, onUpdate, onEnd)

    private fun run(record: DownloadRecord, onUpdate: (DownloadUpdate) -> Unit, onEnd: (JobEnd) -> Unit): JobControl {
        val accepted = (begin(record, onUpdate, onEnd) as DownloadStart.Accepted).job
        accepted.onCancel = { handles.getValue(record.id).markCancelling() }
        accepted.onPause = { handles.getValue(record.id).markPausing() }
        return JobControl { kind ->
            when (kind) {
                StopKind.PAUSE -> accepted.pause()
                StopKind.CANCEL -> accepted.cancel()
                StopKind.INTERRUPT -> accepted.interrupt()
            }
        }
    }

    private fun begin(record: DownloadRecord, onUpdate: (DownloadUpdate) -> Unit, onEnd: (JobEnd) -> Unit): DownloadStart {
        val mode = modes[record.id] ?: "RESUMABLE"
        val job = RetainedJob(journal, JobHandle(journal, record), check, history)
        handles[record.id] = job.handle
        val base = RetainedStreamTransfer { request, directory, transferJob, update ->
            if (request.role == TransferRole.VIDEO_ONLY && admission?.invoke(record.id) == false) {
                // What the engine does when its space ledger refuses the job.
                TransferResult.Failure(TransferFailure.STORAGE)
            } else if (mode == "THROW") {
                throw IllegalStateException("fixture failure")
            } else if (mode == "FAIL_ONCE") {
                modes[record.id] = "RESUMABLE"
                TransferResult.Failure(TransferFailure.INVALID_MEDIA)
            } else {
                val key = if (request.role == TransferRole.VIDEO_ONLY) "video-1" else "audio-1"
                PythonRuntime.engine.downloadStager(context, request, "$mode:fixture:key=$key", retained = directory)
                    .stage(transferJob, update)
            }
        }
        val publication = object : PublicationListener by job.publication {
            override fun pending(uri: Uri) {
                job.publication.pending(uri)
                onPendingEntry?.invoke(uri)
            }
        }
        val start = coordinator.start(record.displayName, plan, job.transfer(true, base), newProcessor(), 90_000,
            publication, onUpdate) { raw ->
            val result = job.finish(raw)
            onEnd(JobEnd.Finished(!result.retainedForResume, result.describe(record.mimeType), history.load(record.id)))
        }
        return start
    }

    private fun fixture(name: String) =
        context.assets.open("python-probe/media-fixtures/$name").use { it.readBytes() }.size.toLong()

    private fun source(name: String, size: Long) =
        TransferRequest("https://transfer.invalid/$name", 32_768, 30_000, size, TransferRole.PROGRESSIVE)
}
