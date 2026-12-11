package me.ditom.downwind

import android.net.Uri
import android.os.CancellationSignal
import android.os.Process
import android.provider.MediaStore.MediaColumns.IS_PENDING
import android.util.Log
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.MessageDigest
import java.util.concurrent.TimeUnit.SECONDS
import me.ditom.downwind.download.DownloadHistory
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.engine.PythonRuntime
import me.ditom.downwind.transfer.TransferRole
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The queue with offline fixtures. The process-death case is opt-in and runs in two instrumentation runs:
 * `-e queuePhase kill` queues two jobs and kills this process during the first, then `-e queuePhase verify`
 * reloads the queue.
 */
@RunWith(AndroidJUnit4::class)
class DownloadQueueDeviceTest {
    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val phase = InstrumentationRegistry.getArguments().getString("queuePhase")
    private val queue = FixtureQueue(context, if (phase == null) "queue-test" else "queue-kill")
    private val initialStaging = staging()

    @After
    fun tearDown() {
        if (phase == null || phase == "verify") queue.delete()
    }

    @Test
    fun jobsRunInOrderThroughPauseFailureRetryAndCancel() {
        assumeTrue(phase == null)
        val manager = queue.open()
        val first = queue.record("RESUMABLE_PACED", "a")
        val second = queue.record("RESUMABLE_PACED", "b")
        val failing = queue.record("FAIL_ONCE", "c")
        val quick = queue.record("RESUMABLE", "d")
        val cancelled = queue.record("RESUMABLE_PACED", "e")
        queue.onMain { listOf(first, second, failing, quick, cancelled).forEach { manager.add(it) } }

        // Pause the first once it holds partial data. The queue stops.
        awaitVideoBytes(first.id, 4_000)
        queue.onMain { manager.pause(first.id) }
        queue.await("the first job paused") { manager.state.active == null }
        assertEquals(JobPhase.PAUSED, queue.phase(first))
        assertEquals(JobPhase.QUEUED, queue.phase(second))
        assertTrue(queue.rows.isEmpty())

        // Two stopped jobs keep their own data, and the queue accounts for both.
        queue.onMain { manager.startQueue() }
        awaitVideoBytes(second.id, 2_000)
        queue.onMain { manager.pause(second.id) }
        queue.await("the second job paused") { manager.state.active == null }
        val kept = queue.onMain { manager.state.items.filter { it.keptBytes > 0 }.associate { it.record.id to it.keptBytes } }
        assertEquals(setOf(first.id, second.id), kept.keys)
        assertEquals(kept.values.sum(), queue.journal.entries().mapNotNull { it.second }.sumOf(queue.journal::keptBytes))

        // Resume the first: it runs, then the queue goes on through a failure to the next job.
        queue.modes[first.id] = "RESUMABLE"
        queue.modes[cancelled.id] = "RESUMABLE_PACED"
        queue.onMain { manager.resume(first.id) }
        queue.await("the last job running", 120_000) {
            manager.state.active?.id == cancelled.id && (manager.state.active?.update?.streamProgress?.downloadedBytes ?: 0) > 0
        }
        queue.onMain { manager.cancel(cancelled.id) }
        queue.await("the queue idle") { manager.state.active == null }
        assertEquals(JobPhase.PAUSED, queue.phase(second))
        assertEquals(JobPhase.FAILED, queue.phase(failing))
        assertEquals(JobPhase.CANCELLED, queue.phase(cancelled))
        assertEquals(0L, queue.journal.keptBytes(checkNotNull(queue.journal.load(cancelled.id))))
        assertEquals(setOf(first.id, quick.id), queue.history.list().map { it.id }.toSet())

        // Retry the failed job and resume the paused one.
        queue.modes[second.id] = "RESUMABLE"
        queue.onMain {
            manager.resume(failing.id)
            manager.resume(second.id)
        }
        queue.await("both finished", 120_000) { manager.state.active == null && manager.state.history.size == 4 }
        assertEquals(listOf(cancelled.id), queue.onMain { manager.state.items.map { it.record.id } })

        // Four files, one each, all the same merge of the same fixtures. Nothing else is pending.
        val entries = DownloadHistory(queue.directory.resolve("history")).list()
        assertEquals(setOf(first.id, second.id, failing.id, quick.id), entries.map { it.id }.toSet())
        assertEquals(4, queue.rows.count { pending(it) == 0 })
        assertEquals(0, queue.rows.count { pending(it) == 1 })
        assertEquals(1, entries.map { sha(Uri.parse(it.uri)) }.toSet().size)
        assertEquals(initialStaging, staging())

        // Removing a history entry leaves the file.
        val removed = entries.first()
        queue.onMain { manager.removeHistory(removed.id) }
        assertEquals(3, queue.history.list().size)
        assertEquals(0, pending(Uri.parse(removed.uri)))
        resolver.delete(Uri.parse(removed.uri), null, null)
        Log.i(TAG, "Queue sequence PASS kept=${kept.values.toList()}")
    }

    /** A video can be looked up while another downloads: the lookup has its own thread in the interpreter. */
    @Test
    fun metadataIsReadWhileAJobTransfers() {
        assumeTrue(phase == null)
        val manager = queue.open()
        val job = queue.record("RESUMABLE_PACED", "a")
        queue.onMain { manager.add(job) }
        awaitVideoBytes(job.id, 1_000)
        repeat(3) {
            val before = videoBytes(job.id)
            val report = PythonRuntime.engine.listings.submit<String> {
                PythonRuntime.engine.readMetadata(context, "metadata_preflight.py", "listing:available",
                    CancellationSignal(), admitPlayers = false)
            }.get(40, SECONDS)
            assertTrue(report.take(80), report.startsWith("{"))
            val state = queue.onMain { manager.state.active }
            assertEquals(job.id, state?.id)
            Log.i(TAG, "Listing during transfer $it bytes=$before->${videoBytes(job.id)}")
        }
        queue.await("the job saved", 90_000) { manager.state.history.size == 1 }
        assertEquals(initialStaging, staging())
    }

    /** Opt-in phase 1. */
    @Test
    fun processDeath() {
        assumeTrue(phase == "kill")
        queue.directory.deleteRecursively()
        val manager = queue.open()
        val first = queue.record("RESUMABLE_PACED", "a")
        val second = queue.record("RESUMABLE", "b")
        queue.onMain {
            manager.add(first)
            manager.add(second)
        }
        queue.await("audio transferring") {
            val update = manager.state.active?.update
            update?.stream == TransferRole.AUDIO_ONLY && (update.streamProgress?.downloadedBytes ?: 0) >= 2_000
        }
        Log.i(TAG, "Killing with one job running and one queued")
        Process.killProcess(Process.myPid())
    }

    /** Opt-in phase 2. */
    @Test
    fun recoveryAfterProcessDeath() {
        assumeTrue(phase == "verify")
        val manager = queue.open()
        val items = queue.onMain { manager.state.items }
        assertEquals(listOf(JobPhase.INTERRUPTED, JobPhase.QUEUED), items.map { it.record.phase })
        assertEquals("PROCESS_STOPPED", items.first().record.reason)
        assertTrue(items.first().keptBytes > 0)
        // Nothing starts by itself.
        assertNull(queue.onMain { manager.state.active })
        assertTrue(queue.history.list().isEmpty())

        queue.onMain { manager.resume(items.first().record.id) }
        queue.await("both jobs saved", 90_000) { manager.state.active == null && manager.state.history.size == 2 }
        val entries = queue.history.list()
        assertEquals(1, entries.map { sha(Uri.parse(it.uri)) }.toSet().size)
        entries.forEach { assertEquals(0, pending(Uri.parse(it.uri))) }
        assertTrue(queue.journal.entries().isEmpty())
        Log.i(TAG, "Queue recovery after process death PASS")
    }

    private fun awaitVideoBytes(id: String, bytes: Long) = queue.await("video bytes") {
        val active = queue.manager.state.active
        active?.id == id && active.update?.stage == DownloadStage.TRANSFERRING &&
            active.update.stream == TransferRole.VIDEO_ONLY &&
            (active.update.streamProgress?.downloadedBytes ?: 0) >= bytes
    }

    private fun videoBytes(id: String) =
        queue.onMain { queue.manager.state.active?.takeIf { it.id == id }?.update?.streamProgress?.downloadedBytes }

    private fun pending(uri: Uri): Int? =
        resolver.query(uri, arrayOf(IS_PENDING), null, null, null)?.use { if (it.moveToFirst()) it.getInt(0) else null }

    private fun sha(uri: Uri): String = MessageDigest.getInstance("SHA-256")
        .digest(checkNotNull(resolver.openInputStream(uri)).use { it.readBytes() }).joinToString("") { "%02x".format(it) }

    private fun staging() = context.cacheDir.listFiles().orEmpty().filter {
        it.name.startsWith("transfer-") || it.name.startsWith("postprocess-")
    }.toSet()

    private companion object {
        const val TAG = "DownwindQueue"
    }
}
