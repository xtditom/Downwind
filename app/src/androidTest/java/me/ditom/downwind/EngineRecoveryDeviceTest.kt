package me.ditom.downwind

import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import me.ditom.downwind.engine.EngineReleases
import me.ditom.downwind.engine.EngineStore
import me.ditom.downwind.probe.PythonProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Recovery from a downloaded engine that cannot load, and from a download that is cut off. */
@RunWith(AndroidJUnit4::class)
class EngineRecoveryDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    // A visible activity keeps vendor battery managers from freezing the test process.
    @get:Rule
    val visible = ActivityScenarioRule(MainActivity::class.java)

    /** Offline. Needs the internal build, which packages the engine check and the isolated runtime. */
    @Test
    fun anEngineThatCannotImportLeavesTheBundledEngineWorking() {
        assumeTrue(context.assets.list("").orEmpty().contains("internal_engine_check.py"))
        val bundled = context.assets.open("python-wheels.zip").use { checkNotNull(EngineStore.zipVersion(it)) }
        val broken = File(context.noBackupFilesDir, "recovery-test-engine")
        val working = File(context.noBackupFilesDir, "recovery-test-working-engine")
        ZipOutputStream(broken.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("yt_dlp/__init__.py"))
            zip.write("raise ImportError('broken engine')\n".encodeToByteArray())
            zip.closeEntry()
        }
        fun run(entry: String, argument: String, engine: File?) = PythonProbe.engine.worker.submit(Callable {
            PythonProbe.engine.readMetadata(context, entry, argument, CancellationSignal(),
                admitPlayers = true, engine = engine)
        }).get(60, TimeUnit.SECONDS)
        try {
            assertEquals("Engine check FAIL | engine_load_failed",
                run("internal_engine_check.py", bundled, broken))
            // The listing path marks the failure, which the host uses to take the download out of use.
            // The deliberately invalid URL stops it before any network request.
            val listing = run("internal_youtube.py", "invalid", broken)
            assertTrue(listing, "Engine load failed" in listing.lines())
            // The same interpreter then loads a working engine in full, including its solver scripts.
            context.assets.open("python-wheels.zip").use { input -> working.outputStream().use(input::copyTo) }
            assertEquals("Engine check PASS", run("internal_engine_check.py", bundled, working))
            assertTrue("Engine load failed" !in run("internal_youtube.py", "invalid", null).lines())
        } finally {
            broken.delete()
            working.delete()
        }
    }

    /** The packaged request, session, format and evaluator fixtures. No network request. */
    @Test
    fun offlineExtractionFixturesPass() {
        val report = CompletableFuture<String>()
        PythonProbe.runMetadataPreflight(context, null, CancellationSignal()) { report.complete(it) }
        val lines = report.get(90, TimeUnit.SECONDS)
        assertTrue(lines, "Metadata preflight PASS" in lines)
    }

    /**
     * Opt in with `-e engineNetwork <release tag>`. Downloads from GitHub and turns Wi-Fi off while
     * the engine file is arriving. Cancellation and the interruption are timed.
     */
    @Test
    fun aCutOffDownloadFailsInBoundedTime() {
        val version = InstrumentationRegistry.getArguments().getString("engineNetwork")
        assumeTrue(version != null)
        val directory = File(context.cacheDir, "engine-cut-off").apply { deleteRecursively(); mkdirs() }
        val engine = File(directory, EngineStore.ENGINE)

        fun attempt(onFirstBytes: () -> Unit, cancelled: () -> Boolean): Long {
            var triggered = 0L
            engine.delete()
            val failure = runCatching {
                EngineReleases.download(checkNotNull(version), directory, System.nanoTime() + 120_000_000_000L, {
                    if (triggered == 0L && engine.length() > 0) {
                        triggered = SystemClock.elapsedRealtime()
                        onFirstBytes()
                    }
                    cancelled()
                })
            }.exceptionOrNull()
            assertTrue("download must fail, was $failure", failure is IOException)
            assertTrue("cut off before the end", triggered != 0L && engine.length() < EngineStore.MAX_ENGINE)
            return SystemClock.elapsedRealtime() - triggered
        }

        var cancel = false
        val cancelMillis = attempt({ cancel = true }) { cancel }
        Log.i(TAG, "engine download cancelled after_ms=$cancelMillis bytes=${engine.length()}")
        try {
            val lossMillis = attempt({ shell("svc wifi disable"); shell("svc data disable") }) { false }
            Log.i(TAG, "engine download lost_network after_ms=$lossMillis bytes=${engine.length()}")
            assertTrue(lossMillis < 40_000)
        } finally {
            val data = InstrumentationRegistry.getArguments().getString("restoreData") == "true"
            shell("svc wifi enable")
            if (data) shell("svc data enable")
            directory.deleteRecursively()
        }
    }

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes() }
    }

    private companion object {
        const val TAG = "DownwindRecovery"
    }
}
