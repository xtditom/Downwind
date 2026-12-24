package me.ditom.downwind

import android.content.ContentValues
import android.net.Uri
import android.os.Debug
import android.os.Environment
import android.os.StatFs
import android.os.Process
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns.DISPLAY_NAME
import android.provider.MediaStore.MediaColumns.IS_PENDING
import android.util.Log
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicBoolean
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.JobEnd
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.engine.ListingResult
import me.ditom.downwind.presentation.lookedUp
import me.ditom.downwind.storage.SpaceDemand
import me.ditom.downwind.storage.SpaceLedger
import me.ditom.downwind.storage.SpaceReading
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Two downloads at once with offline fixtures: the real queue, Python transfer, FFprobe, FFmpeg and MediaStore.
 * The process-death case is opt-in and runs in two instrumentation runs: `-e concurrentPhase kill`, then
 * `-e concurrentPhase verify`. The same is true of the case with two jobs publishing: `killpub`, then `verifypub`.
 * No network is used.
 */
@RunWith(AndroidJUnit4::class)
class ConcurrentDownloadsDeviceTest {
    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val phase = InstrumentationRegistry.getArguments().getString("concurrentPhase")
    private val queue = FixtureQueue(context, if (phase == null) "concurrent-test" else "concurrent-kill")
    private val initialStaging = staging()
    private val extraRows = mutableListOf<Uri>()

    @After
    fun tearDown() {
        if (phase == null || phase == "verify" || phase == "verifypub") queue.delete()
        extraRows.forEach { runCatching { resolver.delete(it, null, null) } }
    }

    @Test
    fun twoJobsRunAndPublishTogetherWithIsolatedChildren() {
        assumeTrue(phase == null)
        val manager = queue.open(limit = 2)
        val a = queue.record("RESUMABLE_PACED", "a")
        val b = queue.record("RESUMABLE_PACED", "b")
        val sampler = ChildSampler().also { it.start() }
        val meter = Meter().also { it.start() }
        queue.onMain { manager.add(a); manager.add(b) }
        queue.await("two running", 20_000) { manager.state.activeJobs.size == 2 }
        var overlap = false
        queue.await("both transferring", 40_000) {
            overlap = overlap || manager.state.activeJobs.count { (it.update?.streamProgress?.downloadedBytes ?: 0) > 1_000 } == 2
            manager.state.history.size == 2
        }
        val wall = meter.stop()
        sampler.stop()
        assertTrue("the two jobs never transferred at the same time", overlap)
        queue.await("idle") { manager.state.activeJobs.isEmpty() }

        val entries = queue.history.list()
        assertEquals(setOf(a.id, b.id), entries.map { it.id }.toSet())
        assertEquals(2, entries.map { name(Uri.parse(it.uri)) }.toSet().size)
        assertEquals(1, entries.map { sha(Uri.parse(it.uri)) }.toSet().size)
        entries.forEach { assertEquals(0, pending(Uri.parse(it.uri))) }
        assertEquals(0, queue.rows.count { pending(it) == 1 })
        assertTrue(queue.journal.entries().isEmpty() || queue.journal.entries().all { it.second == null })
        assertEquals(initialStaging, staging())
        sampler.verify()
        Log.i(TAG, "Two jobs PASS wall=${wall}ms")
    }

    @Test
    fun pauseAndCancelOneJobLeaveTheOtherAndHoldTheQueue() {
        assumeTrue(phase == null)
        val manager = queue.open(limit = 2)
        val a = queue.record("RESUMABLE_PACED", "a")
        val b = queue.record("RESUMABLE_PACED", "b")
        val c = queue.record("RESUMABLE_PACED", "c")
        queue.onMain { listOf(a, b, c).forEach { manager.add(it) } }
        queue.await("a and b transferring", 40_000) {
            manager.state.activeJobs.map { it.id }.toSet() == setOf(a.id, b.id) &&
                manager.state.activeJobs.all { (it.update?.streamProgress?.downloadedBytes ?: 0) > 2_000 }
        }
        assertEquals(JobPhase.QUEUED, queue.phase(c))

        // Pausing a stops the queue admitting c; b keeps running.
        queue.onMain { manager.pause(a.id) }
        queue.await("a paused") { manager.state.activeJobs.map { it.id } == listOf(b.id) }
        assertEquals(JobPhase.PAUSED, queue.phase(a))
        assertFalse(queue.onMain { manager.state.running })
        val bBefore = bytes(b.id)
        SystemClock.sleep(2_500)
        assertTrue("b stopped progressing", bytes(b.id) > bBefore)
        assertEquals("c must stay on hold", JobPhase.QUEUED, queue.phase(c))
        assertEquals(listOf(b.id), queue.onMain { manager.state.activeJobs.map { it.id } })

        // Cancelling b leaves a's data and journal untouched and does not start c (the queue is stopped).
        val aKept = queue.journal.keptBytes(checkNotNull(queue.journal.load(a.id)))
        assertTrue(aKept > 0)
        queue.onMain { manager.cancel(b.id) }
        queue.await("b cancelled") { manager.state.activeJobs.isEmpty() }
        assertEquals(JobPhase.CANCELLED, queue.phase(b))
        assertEquals(0L, queue.journal.keptBytes(checkNotNull(queue.journal.load(b.id))))
        assertEquals(JobPhase.PAUSED, queue.phase(a))
        assertEquals(aKept, queue.journal.keptBytes(checkNotNull(queue.journal.load(a.id))))
        SystemClock.sleep(1_000)
        assertEquals(JobPhase.QUEUED, queue.phase(c))
        assertTrue(queue.onMain { manager.state.activeJobs.isEmpty() })

        // Start runs c; resuming a runs it beside c; both finish.
        queue.modes[a.id] = "RESUMABLE"
        queue.onMain { manager.startQueue(); manager.resume(a.id) }
        queue.await("a and c running", 20_000) { manager.state.activeJobs.map { it.id }.toSet() == setOf(a.id, c.id) }
        queue.await("both saved", 90_000) { manager.state.activeJobs.isEmpty() && manager.state.history.size == 2 }
        assertEquals(setOf(a.id, c.id), queue.history.list().map { it.id }.toSet())
        assertEquals(0, queue.rows.count { pending(it) == 1 })
        assertEquals(initialStaging, staging())
        Log.i(TAG, "Pause, cancel and hold PASS")
    }

    /** The refusal is given to the queue the way Home gives it; no request is made. */
    @Test
    fun aRefusedLinkCheckHoldsTheQueueWhileRunningDownloadsFinish() {
        assumeTrue(phase == null)
        val manager = queue.open(limit = 2)
        val a = queue.record("RESUMABLE_PACED", "a")
        val b = queue.record("RESUMABLE_PACED", "b")
        val c = queue.record("RESUMABLE_PACED", "c")
        queue.onMain { listOf(a, b, c).forEach { manager.add(it) } }
        queue.await("a and b transferring", 40_000) {
            manager.state.activeJobs.map { it.id }.toSet() == setOf(a.id, b.id) &&
                manager.state.activeJobs.all { (it.update?.streamProgress?.downloadedBytes ?: 0) > 2_000 }
        }

        queue.onMain { manager.lookedUp(ListingResult.Failed(ListingFailure.REFUSED)) }
        assertFalse(queue.onMain { manager.state.running })
        assertEquals(2, queue.onMain { manager.state.activeJobs.size })
        queue.await("both running jobs saved", 90_000) {
            manager.state.activeJobs.isEmpty() && manager.state.history.size == 2
        }
        SystemClock.sleep(2_000)
        assertEquals("c must stay on hold", JobPhase.QUEUED, queue.phase(c))
        assertTrue(queue.onMain { manager.state.activeJobs.isEmpty() })

        queue.onMain { manager.startQueue() }
        queue.await("c saved", 90_000) { manager.state.activeJobs.isEmpty() && manager.state.history.size == 3 }
        assertEquals(initialStaging, staging())
        Log.i(TAG, "Refused link check holds the queue PASS")
    }

    @Test
    fun anUnexpectedExceptionIsAFailureAndFreesItsSlot() {
        assumeTrue(phase == null)
        val manager = queue.open(limit = 2)
        val broken = queue.record("THROW", "t")
        val a = queue.record("RESUMABLE_PACED", "a")
        val b = queue.record("RESUMABLE_PACED", "b")
        queue.onMain { manager.add(broken) }
        queue.await("the broken job ended") { manager.state.activeJobs.isEmpty() && queue.phase(broken) != null &&
            queue.phase(broken) != JobPhase.QUEUED }
        val failed = checkNotNull(queue.journal.load(broken.id))
        Log.i(TAG, "Exception job phase=${failed.phase} reason=${failed.reason}")
        assertEquals(JobPhase.INTERRUPTED, failed.phase)
        assertEquals("TRANSFER_ENGINE", failed.reason)

        // If the slot or the space reservation leaked, two more jobs could not run together.
        queue.onMain { manager.add(a); manager.add(b); manager.startQueue() }
        queue.await("a and b running together", 30_000) { manager.state.activeJobs.map { it.id }.toSet() == setOf(a.id, b.id) }
        queue.await("a and b saved", 90_000) { manager.state.activeJobs.isEmpty() && manager.state.history.size == 2 }
        assertEquals(initialStaging, staging())
    }

    @Test
    fun theCoordinatorRefusesAJobBeyondItsCapacityAndAcceptsOneAfter() {
        assumeTrue(phase == null)
        queue.open(limit = 2)
        val ended = CountDownLatch(3)
        val results = Collections.synchronizedList(mutableListOf<JobEnd>())
        val onEnd: (JobEnd) -> Unit = { results += it; ended.countDown() }
        val a = queue.record("RESUMABLE_PACED", "a")
        val b = queue.record("RESUMABLE_PACED", "b")
        val c = queue.record("RESUMABLE_PACED", "c")
        val first = queue.startDirect(a, {}, onEnd)
        val second = queue.startDirect(b, {}, onEnd)
        val third = queue.startDirect(c, {}, onEnd)
        assertTrue(first is DownloadStart.Accepted)
        assertTrue(second is DownloadStart.Accepted)
        assertEquals(DownloadStart.Busy, third)
        // Once one ends, the capacity is free again.
        var again: DownloadStart = DownloadStart.Busy
        val deadline = SystemClock.elapsedRealtime() + 60_000
        while (again !is DownloadStart.Accepted && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(250)
            again = queue.startDirect(c, {}, onEnd)
        }
        assertTrue("capacity was never released", again is DownloadStart.Accepted)
        assertTrue(ended.await(90, SECONDS))
        assertEquals(3, results.size)
        assertEquals(initialStaging, staging())
    }

    @Test
    fun twoPublicationsOneWithATakenNameKeepTheExistingFile() {
        assumeTrue(phase == null)
        val manager = queue.open(limit = 2)
        val a = queue.record("RESUMABLE_PACED", "a")
        val b = queue.record("RESUMABLE_PACED", "b")
        // A file that is not the job's, already saved under the job's name.
        val existing = ContentValues().apply {
            put(DISPLAY_NAME, a.displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Downwind")
        }
        val taken = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, existing))
        extraRows += taken
        resolver.openOutputStream(taken, "w")!!.use { it.write("existing file".toByteArray()) }
        queue.onMain { manager.add(a); manager.add(b) }
        queue.await("both saved", 90_000) { manager.state.activeJobs.isEmpty() && manager.state.history.size == 2 }
        val entries = queue.history.list().associateBy { it.id }
        val savedA = name(Uri.parse(entries.getValue(a.id).uri))
        val savedB = name(Uri.parse(entries.getValue(b.id).uri))
        Log.i(TAG, "Saved names: a=$savedA b=$savedB (wanted ${a.displayName})")
        assertNotEquals(a.displayName, savedA)
        assertTrue(savedA, savedA!!.startsWith(a.displayName.substringBeforeLast('.')) && savedA.contains(" ("))
        assertEquals(b.displayName, savedB)
        // The existing file is untouched and still ours to remove.
        assertEquals("existing file", resolver.openInputStream(taken)!!.use { String(it.readBytes()) })
        assertEquals(0, pending(taken))
        assertEquals(0, queue.rows.count { pending(it) == 1 })
    }

    /** One job against two, in the same process after a warm-up: wall time, CPU time and peak memory. */
    @Test
    fun measureOneJobAgainstTwo() {
        assumeTrue(phase == null)
        val manager = queue.open(limit = 2)
        val warm = queue.record("RESUMABLE", "w")
        queue.onMain { manager.add(warm) }
        queue.await("warm-up saved", 60_000) { manager.state.history.size == 1 }
        val results = mutableListOf<String>()
        for (count in listOf(1, 2)) {
            val jobs = List(count) { queue.record("RESUMABLE_PACED", "m$count$it") }
            System.gc()
            val meter = Meter().also { it.start() }
            val cpuBefore = Process.getElapsedCpuTime()
            val before = queue.history.list().size
            queue.onMain { jobs.forEach { manager.add(it) } }
            queue.await("saved", 90_000) { manager.state.activeJobs.isEmpty() && manager.state.history.size == before + count }
            val wall = meter.stop()
            val cpu = Process.getElapsedCpuTime() - cpuBefore
            results += "jobs=$count wall=${wall}ms cpu=${cpu}ms peakPss=${meter.peakKb}KiB startPss=${meter.startKb}KiB"
        }
        results.forEach { Log.i(TAG, "MEASURE $it") }
    }

    /** Opt-in phase 1: two jobs running, then the process is killed. */
    @Test
    fun processDeathWithTwoJobsRunning() {
        assumeTrue(phase == "kill")
        queue.directory.deleteRecursively()
        val manager = queue.open(limit = 2)
        queue.onMain { manager.add(queue.record("RESUMABLE_PACED", "a")); manager.add(queue.record("RESUMABLE_PACED", "b")) }
        queue.await("both transferring", 40_000) {
            manager.state.activeJobs.size == 2 &&
                manager.state.activeJobs.all {
                    it.update?.stream == me.ditom.downwind.transfer.TransferRole.AUDIO_ONLY &&
                        (it.update?.streamProgress?.downloadedBytes ?: 0) >= 2_000
                }
        }
        Log.i(TAG, "Killing with two jobs running")
        Process.killProcess(Process.myPid())
    }

    /** Opt-in phase 2: both are Interrupted with data kept, nothing starts, and both resume together. */
    @Test
    fun recoveryOfTwoInterruptedJobs() {
        assumeTrue(phase == "verify")
        val manager = queue.open(limit = 2)
        val items = queue.onMain { manager.state.items }
        assertEquals(listOf(JobPhase.INTERRUPTED, JobPhase.INTERRUPTED), items.map { it.record.phase })
        assertTrue(items.joinToString { "${it.record.reason}/${it.keptBytes}" },
            items.all { it.record.reason == "PROCESS_STOPPED" && it.keptBytes > 0 })
        assertTrue(queue.onMain { manager.state.activeJobs.isEmpty() })
        assertTrue(queue.history.list().isEmpty())
        SystemClock.sleep(1_500)
        assertTrue("nothing may start by itself", queue.onMain { manager.state.activeJobs.isEmpty() })

        items.forEach { item -> queue.modes[item.record.id] = "RESUMABLE_PACED" }
        queue.onMain { items.forEach { manager.resume(it.record.id) } }
        queue.await("both running", 20_000) { manager.state.activeJobs.size == 2 }
        queue.await("both saved", 90_000) { manager.state.activeJobs.isEmpty() && manager.state.history.size == 2 }
        val entries = queue.history.list()
        assertEquals(1, entries.map { sha(Uri.parse(it.uri)) }.toSet().size)
        entries.forEach { assertEquals(0, pending(Uri.parse(it.uri))) }
        assertTrue(queue.journal.entries().isEmpty())
        Log.i(TAG, "Recovery of two interrupted jobs PASS")
    }

    /** Opt-in phase 1: both jobs have a pending Downloads entry and neither has committed, then the process is killed. */
    @Test
    fun processDeathWithTwoJobsPublishing() {
        assumeTrue(phase == "killpub")
        queue.directory.deleteRecursively()
        val manager = queue.open(limit = 2)
        val arrived = java.util.concurrent.atomic.AtomicInteger()
        queue.onPendingEntry = {
            // The first job waits inside its publication for the second, so that both are publishing when the kill comes.
            if (arrived.incrementAndGet() < 2) {
                SystemClock.sleep(30_000)
            } else {
                Log.i(TAG, "Killing with two jobs publishing")
                Process.killProcess(Process.myPid())
            }
        }
        queue.onMain { manager.add(queue.record("RESUMABLE", "a")); manager.add(queue.record("RESUMABLE", "b")) }
        queue.await("the process to be killed while both publish", 90_000) { false }
    }

    /**
     * Opt-in phase 2: recovery removes both pending entries without touching anything else, both jobs are Interrupted
     * with their data kept, nothing starts by itself, and both resume and publish exactly once.
     */
    @Test
    fun recoveryOfTwoJobsInterruptedWhilePublishing() {
        assumeTrue(phase == "verifypub")
        val manager = queue.open(limit = 2)
        val items = queue.onMain { manager.state.items }
        assertEquals(2, items.size)
        assertTrue(items.joinToString { "${it.record.phase}/${it.record.reason}/${it.record.pendingUri}" }, items.all {
            it.record.phase == JobPhase.INTERRUPTED && it.record.reason == "PROCESS_STOPPED" &&
                it.record.pendingUri == null && it.keptBytes > 0
        })
        val left = pendingRows(items.map { it.record.displayName.substringBeforeLast('.') })
        assertTrue("pending entries left after recovery: $left", left.isEmpty())
        assertTrue(queue.history.list().isEmpty())
        assertTrue(queue.onMain { manager.state.activeJobs.isEmpty() })
        SystemClock.sleep(1_500)
        assertTrue("nothing may start by itself", queue.onMain { manager.state.activeJobs.isEmpty() })

        items.forEach { queue.modes[it.record.id] = "RESUMABLE" }
        queue.onMain { items.forEach { manager.resume(it.record.id) } }
        queue.await("both saved", 90_000) { manager.state.activeJobs.isEmpty() && manager.state.history.size == 2 }
        val entries = queue.history.list()
        assertEquals(items.map { it.record.id }.toSet(), entries.map { it.id }.toSet())
        assertEquals(2, entries.map { name(Uri.parse(it.uri)) }.toSet().size)
        assertEquals(1, entries.map { sha(Uri.parse(it.uri)) }.toSet().size)
        entries.forEach { assertEquals(0, pending(Uri.parse(it.uri))) }
        assertTrue("pending entries left: " + pendingRows(items.map { it.record.displayName.substringBeforeLast('.') }),
            pendingRows(items.map { it.record.displayName.substringBeforeLast('.') }).isEmpty())
        assertTrue(queue.journal.entries().isEmpty())
        Log.i(TAG, "Recovery of two jobs interrupted while publishing PASS")
    }

    /**
     * The real space ledger with this device's real free-space figures. Nothing is filled and nothing large is written:
     * the demand is simply a little more than what is free. The refused job writes nothing, keeps nothing and holds no
     * reservation; once the demand fits (the same figures, a small demand) it runs and is saved exactly once.
     */
    @Test
    fun jobRefusedForLackOfSpaceWritesNothingAndRunsOnceSpaceFits() {
        assumeTrue(phase == null)
        val cache = StatFs(context.cacheDir.path).availableBytes
        val external = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
        assertTrue("free space unreadable", cache > 0 && external > 0)
        val ledger = SpaceLedger { SpaceReading(cache, external, null) }
        var demand = SpaceDemand(maxOf(cache, external) + MIB, MIB)
        val manager = queue.open(limit = 2)
        queue.admission = { id -> ledger.reserve(id, demand) }
        val job = queue.record("RESUMABLE", "storage")
        queue.onMain { manager.add(job) }
        queue.await("refused", 40_000) {
            manager.state.activeJobs.isEmpty() && manager.state.items.singleOrNull()?.record?.phase == JobPhase.INTERRUPTED
        }
        val kept = queue.onMain { manager.state.items.single() }
        assertEquals("TRANSFER_STORAGE", kept.record.reason)
        assertEquals(0, kept.keptBytes)
        assertEquals(0, ledger.reservations())
        assertTrue(queue.history.list().isEmpty())
        assertEquals(0, queue.rows.size)
        assertEquals(initialStaging, staging())

        demand = SpaceDemand(MIB, MIB)
        queue.onMain { manager.resume(job.id) }
        queue.await("saved", 60_000) { manager.state.activeJobs.isEmpty() && manager.state.history.size == 1 }
        ledger.release(job.id)
        val entry = queue.history.list().single()
        assertEquals(0, pending(Uri.parse(entry.uri)))
        assertTrue(queue.journal.entries().isEmpty())
        assertEquals(initialStaging, staging())
        Log.i(TAG, "Refusal for lack of space PASS free=${cache / MIB} MiB")
    }

    @Suppress("DEPRECATION")
    private fun pendingRows(stems: List<String>): List<String> = stems.flatMap { stem ->
        resolver.query(MediaStore.setIncludePending(MediaStore.Downloads.EXTERNAL_CONTENT_URI), arrayOf(DISPLAY_NAME),
            "$IS_PENDING = 1 AND $DISPLAY_NAME LIKE ?", arrayOf("$stem%"), null)
            ?.use { buildList { while (it.moveToNext()) add(it.getString(0)) } }.orEmpty()
    }

    private fun bytes(id: String): Long =
        queue.onMain { queue.manager.state.activeJobs.firstOrNull { it.id == id }?.update?.streamProgress?.downloadedBytes } ?: 0L

    private fun pending(uri: Uri): Int? =
        resolver.query(uri, arrayOf(IS_PENDING), null, null, null)?.use { if (it.moveToFirst()) it.getInt(0) else null }

    private fun name(uri: Uri): String? =
        resolver.query(uri, arrayOf(DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

    private fun sha(uri: Uri): String = MessageDigest.getInstance("SHA-256")
        .digest(checkNotNull(resolver.openInputStream(uri)).use { it.readBytes() }).joinToString("") { "%02x".format(it) }

    private fun staging() = context.cacheDir.listFiles().orEmpty().filter {
        it.name.startsWith("transfer-") || it.name.startsWith("postprocess-")
    }.toSet()

    /** Wall time and peak PSS of the process while it runs. */
    private class Meter {
        @Volatile private var running = false
        @Volatile var peakKb = 0L
        var startKb = 0L
        private var began = 0L
        private var thread: Thread? = null

        fun start() {
            startKb = Debug.getPss()
            peakKb = startKb
            began = SystemClock.elapsedRealtime()
            running = true
            thread = Thread {
                while (running) {
                    peakKb = maxOf(peakKb, Debug.getPss())
                    SystemClock.sleep(200)
                }
            }.also { it.isDaemon = true; it.start() }
        }

        fun stop(): Long {
            running = false
            thread?.join(1_000)
            return SystemClock.elapsedRealtime() - began
        }
    }

    /**
     * Reads every child of this process from /proc a few hundred times a second and keeps what each held open.
     * A child belongs to one job, so it may hold paths of one job's staging only, and no socket.
     */
    private inner class ChildSampler {
        private val seen = java.util.concurrent.ConcurrentHashMap<Int, MutableSet<String>>()
        private val names = java.util.concurrent.ConcurrentHashMap<Int, String>()
        private val running = AtomicBoolean()
        private var thread: Thread? = null

        fun start() {
            running.set(true)
            thread = Thread {
                val me = Process.myPid()
                while (running.get()) {
                    File("/proc").listFiles()?.forEach { dir ->
                        val pid = dir.name.toIntOrNull() ?: return@forEach
                        if (pid == me || parent(pid) != me) return@forEach
                        val targets = seen.getOrPut(pid) { Collections.synchronizedSet(mutableSetOf()) }
                        File(dir, "cmdline").runCatching { readText().substringBefore('\u0000') }.getOrNull()
                            ?.takeIf { it.isNotEmpty() }?.let { names[pid] = it.substringAfterLast('/') }
                        if (names[pid]?.startsWith("lib") != true) return@forEach
                        File(dir, "fd").listFiles()?.forEach { fd ->
                            runCatching { Files.readSymbolicLink(fd.toPath()).toString() }.getOrNull()?.let { targets += it }
                        }
                    }
                    SystemClock.sleep(5)
                }
            }.also { it.isDaemon = true; it.start() }
        }

        fun stop() {
            running.set(false)
            thread?.join(1_000)
        }

        private fun parent(pid: Int): Int? = runCatching {
            File("/proc/$pid/stat").readText().substringAfterLast(')').trim().split(' ')[1].toInt()
        }.getOrNull()

        fun verify() {
            // A child seen between fork and exec still carries the app's name and a copy of its descriptors, which
            // the runtime closes before exec. Only a child that has executed its own program counts.
            val executed = seen.filter { (pid, _) -> names[pid]?.startsWith("lib") == true }
            // Descriptors are read only after the child's name shows its own program (see the sampler loop).
            val summary = executed.entries.joinToString("; ") { (pid, fds) ->
                "${names[pid]}#$pid fds=${fds.size} jobs=${jobDirs(fds)}"
            }
            Log.i(TAG, "Children sampled: ${seen.size}, executed ${executed.size}: $summary")
            assertTrue("no FFmpeg or FFprobe child was sampled", executed.isNotEmpty())
            executed.forEach { (pid, fds) ->
                assertTrue("${names[pid]} holds a socket: ${fds.filter { it.startsWith("socket:") }}",
                    fds.none { it.startsWith("socket:") })
                // One job's input folder and one staging folder, never two of either.
                assertTrue("${names[pid]} read inputs of more than one job: ${jobDirs(fds)}",
                    jobDirs(fds).count { it.startsWith("jobs/") } <= 1)
                assertTrue("${names[pid]} held more than one staging folder: ${jobDirs(fds)}",
                    jobDirs(fds).count { !it.startsWith("jobs/") } <= 1)
            }
        }

        // Staging folders and journal job folders are named per job; a child may hold the folders of one job only.
        private fun jobDirs(fds: Set<String>): Set<String> = fds.mapNotNull {
            Regex("(postprocess-[^/]+|transfer-[^/]+|jobs/[0-9a-f-]{36})").find(it)?.value
        }.toSet()
    }

    private companion object {
        const val TAG = "DownwindConcurrent"
        const val MIB = 1024L * 1024
    }
}
