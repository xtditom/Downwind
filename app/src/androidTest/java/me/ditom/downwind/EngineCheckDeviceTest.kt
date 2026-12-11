package me.ditom.downwind

import android.os.CancellationSignal
import android.util.Log
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import me.ditom.downwind.engine.ChallengeRuntime
import me.ditom.downwind.engine.EngineReleases
import me.ditom.downwind.engine.EngineStore
import me.ditom.downwind.engine.ReleaseSignature
import me.ditom.downwind.engine.SandboxRuntime
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.probe.SolverProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The compatibility check that an engine must pass: known challenges, solved in the real sandbox. */
@RunWith(AndroidJUnit4::class)
class EngineCheckDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    // A visible activity keeps vendor battery managers from freezing the test process.
    @get:Rule
    val visible = ActivityScenarioRule(MainActivity::class.java)

    private val bundled by lazy {
        context.assets.open("python-wheels.zip").use { checkNotNull(EngineStore.zipVersion(it)) }
    }

    private fun check(
        version: String, engine: File?, runtime: ((String) -> Unit) -> ChallengeRuntime = { SandboxRuntime(context, it) },
    ): String = PythonProbe.engine.worker.submit(Callable {
        PythonProbe.engine.readMetadata(context, "internal_engine_check.py", version, CancellationSignal(),
            admitPlayers = true, report = { Log.i(TAG, it) }, engine = engine, runtime = runtime)
    }).get(90, TimeUnit.SECONDS).also { Log.i(TAG, "version=$version engine=${engine?.name} report=$it") }

    /** The bundled packages as a candidate engine, optionally with one source edit. */
    private fun candidate(name: String, edit: Pair<String, String>? = null): File {
        val file = File(context.noBackupFilesDir, name)
        var edited = false
        ZipInputStream(context.assets.open("python-wheels.zip")).use { input ->
            ZipOutputStream(file.outputStream()).use { output ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    if (entry.isDirectory) continue
                    var bytes = input.readBytes()
                    if (edit != null && entry.name == SOLVER_PROVIDER) {
                        val source = bytes.decodeToString()
                        check(edit.first in source) { "The bundled provider changed" }
                        bytes = source.replace(edit.first, edit.second).encodeToByteArray()
                        edited = true
                    }
                    output.putNextEntry(ZipEntry(entry.name))
                    output.write(bytes)
                    output.closeEntry()
                }
            }
        }
        check(edited == (edit != null))
        return file
    }

    /** Offline. The edited candidates import, pass every hook check and load their scripts; only solving differs. */
    @Test
    fun onlyAnEngineThatSolvesTheKnownChallengesPasses() {
        val working = candidate("check-working")
        val throwing = candidate("check-throwing",
            "console.log(JSON.stringify(jsc(" to
                "jsc = () => {{ throw new Error('check') }};\n        console.log(JSON.stringify(jsc(")
        val wrong = candidate("check-wrong",
            "NChallengeOutput(response_data['data'])" to
                "NChallengeOutput({k: v[::-1] for k, v in response_data['data'].items()})")
        try {
            assertEquals(PASS, check(bundled, null))
            assertEquals(PASS, check(bundled, working))
            assertEquals("Engine check FAIL | evaluator_failed", check(bundled, throwing))
            assertEquals("Engine check FAIL | challenge_mismatch", check(bundled, wrong))
            // A rejected candidate leaves nothing of itself in the interpreter.
            assertEquals(PASS, check(bundled, null))
        } finally {
            listOf(working, throwing, wrong).forEach { it.delete() }
        }
    }

    /**
     * Opt in with `-e engineNetwork <release tag>`; downloads that release from GitHub. The strict
     * runtime reproduces the host difference that the former load-only check did not catch for
     * 2026.12.06.
     */
    @Test
    fun aDownloadedReleaseIsSolvedNotJustLoaded() {
        val version = InstrumentationRegistry.getArguments().getString("engineNetwork")
        assumeTrue(version != null)
        checkNotNull(version)
        val directory = File(context.cacheDir, "engine-check").apply { deleteRecursively(); mkdirs() }
        try {
            EngineReleases.download(version, directory, System.nanoTime() + 120_000_000_000L, { false })
            val key = context.assets.open("yt-dlp-release-key.asc").use { it.readBytes().decodeToString() }
            val signature = checkNotNull(ReleaseSignature.fromArmoredKey(key, ReleaseSignature.YT_DLP_FINGERPRINT))
            assertNull(EngineStore(File(directory, "store"), bundled, signature).inspect(directory, version))
            val engine = File(directory, EngineStore.ENGINE)
            assertEquals(PASS, check(version, engine))
            assertEquals("Engine check FAIL | evaluator_failed", check(version, engine) { StrictRuntime(it) })
            assertEquals(PASS, check(bundled, null))
        } finally {
            directory.deleteRecursively()
        }
    }

    /** The sandbox's own default, which hides the polyfill that EJS 0.9.0 declares inside a block. */
    private inner class StrictRuntime(report: (String) -> Unit) : ChallengeRuntime {
        private val sandbox = SandboxRuntime(context, report)

        override fun prepare(cancellation: CancellationSignal, deadline: Long) = sandbox.prepare(cancellation, deadline)

        override fun evaluate(
            source: ByteArray, program: SolverProgram?, cancellation: CancellationSignal, deadline: Long,
        ) = sandbox.evaluate("'use strict';\n".encodeToByteArray() + source, program, cancellation, deadline)

        override fun close() = sandbox.close()
    }

    private companion object {
        const val TAG = "DownwindEngineCheck"
        const val PASS = "Engine check PASS"
        const val SOLVER_PROVIDER = "yt_dlp/extractor/youtube/jsc/_builtin/ejs.py"
    }
}
