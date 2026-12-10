package me.ditom.downwind

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.BaseColumns._ID
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns.DISPLAY_NAME
import android.provider.MediaStore.MediaColumns.RELATIVE_PATH
import android.provider.MediaStore.MediaColumns.SIZE
import android.util.Log
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import me.ditom.downwind.probe.EvaluatorProtocol.Mode
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadPlan
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.media.MediaPostprocessor
import me.ditom.downwind.media.NativeMediaTools
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.probe.EvaluatorProtocol.Status
import me.ditom.downwind.probe.IsolatedEvaluator
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.probe.V8DeviceProbe
import me.ditom.downwind.transfer.TransferRole
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.json.JSONObject

class V8DeviceQualificationTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun requireOptIn() = assumeTrue("Requires the opt-in debug V8 APK", V8DeviceProbe.isPackaged(context))

    private fun withForegroundEvaluator(block: (IsolatedEvaluator, ForegroundCheck) -> Unit) =
        inForeground { check ->
            IsolatedEvaluator(context, traceLifecycle = true) {
                check.record(it)
                Log.i("DownwindCompare", it)
            }.use {
                block(it, check)
            }
        }

    internal class ForegroundCheck(val signal: CancellationSignal, val verify: () -> Unit) {
        private var deadline = 0L

        fun record(message: String) {
            if (message.contains(" job_deadline deadline=")) {
                deadline = message.substringAfter(" job_deadline deadline=").substringBefore(' ').toLong()
            }
        }

        fun evaluate(expectExpiry: Boolean = false, job: () -> IsolatedEvaluator.Outcome): IsolatedEvaluator.Outcome {
            verify()
            deadline = 0
            val outcome = job()
            val returned = SystemClock.elapsedRealtime()
            verify()
            check(expectExpiry || deadline == 0L || returned < deadline) {
                "Guarded evaluator retired after the job deadline"
            }
            return outcome
        }
    }

    private fun expect(outcome: IsolatedEvaluator.Outcome, status: Status): IsolatedEvaluator.Outcome {
        check(outcome.status == status) { "Expected $status, got ${outcome.status}" }
        return outcome
    }

    @Test
    fun guardedStartup() = withForegroundEvaluator { evaluator, foreground ->
        withBoundaryFixture { token ->
            val result = foreground.evaluate { evaluator.evaluate(
                V8DeviceProbe.STARTUP_SOURCE.encodeToByteArray(), mode = Mode.V8_STARTUP,
                fixture = token, cancellation = foreground.signal,
                operationDeadline = SystemClock.elapsedRealtime() + 30_000,
            ) }
            check(result.status == Status.OK) { "Guarded V8 startup returned ${result.status}" }
            check(result.workerPid > 0 && !result.diedBeforeUnbind && result.boundary)
            check(result.bytes.decodeToString(throwOnInvalidSequence = true) == "{\"answer\":42}")
        }
    }

    private fun withBoundaryFixture(block: (String) -> Unit) {
        val token = "evaluator-" + UUID.randomUUID().toString().replace("-", "")
        val markers = listOf(File(context.filesDir, token), File(context.cacheDir, token))
        try {
            markers.forEach { marker ->
                marker.writeText("trusted offline boundary fixture")
                check(marker.readText() == "trusted offline boundary fixture")
            }
            block(token)
        } finally {
            markers.forEach { marker -> check(!marker.exists() || marker.delete()) }
        }
    }

    @Test
    fun guardedControls() = withForegroundEvaluator { evaluator, foreground ->
        runGuardedControls(evaluator, foreground = foreground)
    }

    internal fun runGuardedControls(
        evaluator: IsolatedEvaluator,
        recordWallTimeout: Boolean = false,
        foreground: ForegroundCheck? = null,
    ): Pair<IsolatedEvaluator.Outcome, IsolatedEvaluator.Outcome> {
        val pids = mutableSetOf<Int>()
        val deadline = SystemClock.elapsedRealtime() + 30_000
        fun evaluate(
            source: ByteArray, mode: Mode, declaredLength: Int = source.size,
            budget: Long = 7_000, cancelWhenArmed: Boolean = false,
        ): IsolatedEvaluator.Outcome {
            val cancellation = if (cancelWhenArmed) CancellationSignal() else foreground?.signal
            val job = {
                evaluator.evaluate(source, mode = mode, declaredLength = declaredLength,
                    budget = budget, cancellation = cancellation, operationDeadline = deadline,
                    armed = if (cancelWhenArmed) { { checkNotNull(cancellation).cancel() } } else null)
            }
            return foreground?.evaluate(expectExpiry = budget == 450L, job = job) ?: job()
        }
        fun run(source: String, status: Status, mode: Mode = Mode.V8_FIXTURE): IsolatedEvaluator.Outcome {
            val outcome = expect(evaluate(source.encodeToByteArray(), mode), status)
            check(outcome.workerPid > 0 && pids.add(outcome.workerPid))
            return outcome
        }

        run("40 + 2", Status.BAD_INPUT)
        expect(evaluate(byteArrayOf(0xC3.toByte(), 0x28), Mode.V8_FIXTURE), Status.BAD_INPUT)
        val startup = V8DeviceProbe.STARTUP_SOURCE.encodeToByteArray()
        expect(evaluate(startup, Mode.V8_STARTUP, declaredLength = startup.size + 1), Status.BAD_INPUT)
        expect(evaluate(ByteArray(8 * 1024 * 1024 + 1), Mode.V8_FIXTURE), Status.BAD_INPUT)
        run(V8DeviceProbe.OUTPUT_LIMIT, Status.OUTPUT_LIMIT)
        run(V8DeviceProbe.BAD_JSON, Status.BAD_JSON)
        run(V8DeviceProbe.DOUBLE_RESULT, Status.EVALUATION_ERROR)
        val external = run(V8DeviceProbe.EXTERNAL_LIMIT, Status.OK)
        check(external.bytes.decodeToString() == "{\"size\":8388608,\"refused\":true}")
        val stack = run(V8DeviceProbe.STACK, Status.OK)
        check(stack.bytes.decodeToString() == "{\"limited\":true}")
        run(V8DeviceProbe.STARTUP_SOURCE, Status.OK, Mode.V8_WRONG_REPLY)

        expect(evaluate(startup, Mode.V8_DELAY, cancelWhenArmed = true), Status.CANCELLED)
        expect(evaluate(startup, Mode.V8_DELAY, budget = 450), Status.TIMEOUT)

        check(run(V8DeviceProbe.CPU, Status.WORKER_DIED).diedBeforeUnbind)
        run(V8DeviceProbe.STARTUP_SOURCE, Status.OK, Mode.V8_STARTUP)
        val wall = evaluate(startup, Mode.V8_WALL)
        check(wall.workerPid > 0 && pids.add(wall.workerPid))
        if (!recordWallTimeout || wall.status != Status.TIMEOUT) {
            check(expect(wall, Status.WORKER_DIED).diedBeforeUnbind)
        }
        val recovery = if (wall.status == Status.TIMEOUT) {
            // The original sequence shares its budget. Measure recovery separately after an expired replay.
            expect(evaluator.evaluate(startup, mode = Mode.V8_STARTUP,
                operationDeadline = SystemClock.elapsedRealtime() + 30_000), Status.OK)
        } else {
            run(V8DeviceProbe.STARTUP_SOURCE, Status.OK, Mode.V8_STARTUP)
        }
        return wall to recovery
    }

    @Test
    fun compareTrustedFixtures() = inForeground { foreground ->
        compareInForeground(foreground.signal, foreground.verify)
    }

    @Test
    fun profileQuickJsPreprocessing() = inForeground(requireV8 = false) { foreground ->
        val fixtures = mapOf(
            "small" to ("339eb2d36ab998b73504568e7ffac45a777a0fd0d34371150e962b39dc44bb40" to "fixture-xyz"),
            "packed-table" to ("fb7656f3aebce9e7a17a3d89399568297a91b3f9d0131bbe59253d412bae3d3c" to "119-clip-xyz"),
            "object-records" to ("bcac8e300e0844f151e91a627052c4b93969d693352ff1e5ce285421fb20b99c" to "g17-17-xyz"),
        )
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val pids = mutableSetOf<Int>()
        IsolatedEvaluator(context, traceLifecycle = true) {
            foreground.record(it)
            Log.i("DownwindCompare", it)
        }.use { evaluator ->
            for ((fixture, expected) in fixtures) {
                val source = assets.open("$fixture.js").use { it.readBytes() }
                val hash = MessageDigest.getInstance("SHA-256").digest(source).toHexString()
                check(hash == expected.first)
                repeat(3) { sample ->
                    Log.i("DownwindCompare", "ejs_profile fixture=$fixture sample=${sample + 1}")
                    val output = expect(foreground.evaluate {
                        evaluator.evaluate(source, cancellation = foreground.signal,
                            operationDeadline = SystemClock.elapsedRealtime() + 30_000)
                    }, Status.OK)
                    check(output.workerPid > 0 && pids.add(output.workerPid) && !output.diedBeforeUnbind)
                    val envelope = JSONObject(output.bytes.decodeToString(throwOnInvalidSequence = true))
                    val stamps = envelope.getJSONArray("stamps")
                    check(stamps.length() == 8)
                    val times = (0 until stamps.length()).map(stamps::getLong)
                    check(times.zipWithNext().all { (first, second) -> first <= second })
                    val result = envelope.getJSONObject("result")
                    val replies = result.getJSONArray("responses")
                    check(result.getString("type") == "result" && replies.length() == 2)
                    check(replies.getJSONObject(0).getJSONObject("data").getString("xyz") == expected.second)
                    check(replies.getJSONObject(1).getJSONObject("data").getString("abcd") == "dcba")
                    Log.i("DownwindCompare", "ejs_verified fixture=$fixture pid=${output.workerPid} stamps=${times.joinToString(",")}")
                }
            }
        }
    }

    @Test
    fun assessListingWorkloads() = withForegroundEvaluator { evaluator, foreground ->
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val pids = mutableSetOf<Int>()
        val fixtures = listOf("listing-mixed", "heap-lower", "heap-upper", "helpers-1m", "helpers-large")
        val selected = InstrumentationRegistry.getArguments().getString("listingFixture")
        check(selected == null || selected in fixtures) { "Unknown listing fixture" }
        val recoverySource = context.assets.open("v8-device-fixtures/small.js").use { it.readBytes() }
        check(V8DeviceProbe.isTrustedFixture(recoverySource))

        fun run(label: String, source: ByteArray, mode: Mode): IsolatedEvaluator.Outcome {
            Log.i("DownwindCompare", "listing_job fixture=$label mode=$mode")
            return foreground.evaluate {
                evaluator.evaluate(source, mode = mode, cancellation = foreground.signal,
                    operationDeadline = SystemClock.elapsedRealtime() + 30_000)
            }.also { check(it.workerPid > 0 && pids.add(it.workerPid)) }
        }

        for (fixture in fixtures.filter { selected == null || it == selected }) {
            val source = assets.open("$fixture.js").use { it.readBytes() }
            check(V8DeviceProbe.isTrustedFixture(source))
            val modes = listOf(Mode.NORMAL, Mode.V8_FIXTURE)
            repeat(2) { sample ->
                for (mode in if (sample == 0) modes else modes.asReversed()) {
                    val result = run("$fixture-${sample + 1}", source, mode)
                    if (result.status == Status.OK) {
                        check(!result.diedBeforeUnbind)
                        verifyListingAnswer(fixture, result.bytes)
                    } else {
                        check(mode == Mode.NORMAL && fixture != "heap-lower" && result.bytes.isEmpty() &&
                            (result.status == Status.EVALUATION_ERROR ||
                                (result.status == Status.WORKER_DIED && result.diedBeforeUnbind))) {
                            "Unexpected $fixture $mode result ${result.status}"
                        }
                        val recovery = expect(run("recovery-$fixture-${sample + 1}", recoverySource, mode), Status.OK)
                        verifyListingAnswer("recovery", recovery.bytes)
                    }
                }
            }
        }
    }

    @Test
    fun boundedMixedWorkload() = withForegroundEvaluator { evaluator, foreground ->
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        assumeTrue("Requires the opt-in mixed EJS fixture", "listing-mixed.js" in assets.list("").orEmpty())
        val source = assets.open("listing-mixed.js").use { it.readBytes() }
        check(V8DeviceProbe.isTrustedFixture(source))
        withBoundaryFixture { token ->
            val result = foreground.evaluate {
                evaluator.evaluate(source, mode = Mode.V8_BOUNDED_FIXTURE, fixture = token,
                    cancellation = foreground.signal, operationDeadline = SystemClock.elapsedRealtime() + 30_000)
            }
            expect(result, Status.OK)
            check(result.workerPid > 0 && result.boundary && !result.diedBeforeUnbind)
            verifyListingAnswer("listing-mixed", result.bytes, reportPhases = false)
            Log.i("DownwindCompare", "bounded_mixed_answers_verified pid=${result.workerPid}")
        }
    }

    @Test
    fun boundedActualPlayerN() = withForegroundEvaluator { evaluator, foreground ->
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        assumeTrue("Requires the opt-in actual-player fixture", "e16-player-input.js" in assets.list("").orEmpty())
        val source = assets.open("e16-player-input.js").use { it.readBytes() }
        val expected = assets.open("expected-n.json").bufferedReader().use { JSONObject(it.readText()) }
        val fixtureDigest = "972c1ffa2908335e5683e5853324d9e46f645781b098bbda1711f0534b5e8e3c"
        fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
        check(digest(source) == fixtureDigest && expected.getString("assembled_sha256") == fixtureDigest)
        val answers = expected.getJSONObject("answers")
        check(answers.length() == 2)
        withBoundaryFixture { token ->
            val result = foreground.evaluate {
                evaluator.evaluate(source, mode = Mode.V8_BOUNDED_FIXTURE, fixture = token,
                    cancellation = foreground.signal, operationDeadline = SystemClock.elapsedRealtime() + 30_000)
            }
            expect(result, Status.OK)
            check(result.workerPid > 0 && result.boundary && !result.diedBeforeUnbind)
            verifyReferenceAnswers(result.bytes, answers)
            Log.i("DownwindCompare", "bounded_actual_n_answers_verified pid=${result.workerPid}")
        }
    }

    @Test
    fun reviewedCatalogKnownAnswers() = withForegroundEvaluator { evaluator, foreground ->
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        assumeTrue("Requires an independently reviewed player replay", "reviewed-player-input.js" in assets.list("").orEmpty())
        val source = assets.open("reviewed-player-input.js").use { it.readBytes() }
        val expected = assets.open("reviewed-player-answers.json").bufferedReader().use { JSONObject(it.readText()) }
        val digest = MessageDigest.getInstance("SHA-256").digest(source).toHexString()
        check(expected.getString("assembled_sha256") == digest)
        val reviewed = checkNotNull(me.ditom.downwind.probe.ReviewedReferencePlayers.load(context.assets))
        val code = me.ditom.downwind.probe.ReviewedReferencePlayers.executableDigest(source)
        check(reviewed.profile(code) == expected.getString("profile"))
        val result = foreground.evaluate {
            evaluator.evaluate(source, mode = Mode.V8_LIVE_REFERENCE, cancellation = foreground.signal,
                operationDeadline = SystemClock.elapsedRealtime() + 30_000)
        }
        expect(result, Status.OK)
        check(result.workerPid > 0 && !result.diedBeforeUnbind)
        verifyReferenceAnswers(result.bytes, expected.getJSONObject("answers"))
        Log.i("DownwindCompare", "reviewed_catalog_n_answers_verified profile=${reviewed.profile(code)} pid=${result.workerPid}")
    }

    private fun verifyReferenceAnswers(bytes: ByteArray, answers: JSONObject) {
        fun digest(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).toHexString()
        val root = JSONObject(bytes.decodeToString(throwOnInvalidSequence = true))
        check(root.length() == 2 && root.getString("type") == "result")
        val responses = root.getJSONArray("responses")
        check(responses.length() == 1)
        val response = responses.getJSONObject(0)
        check(response.length() == 2 && response.getString("type") == "result")
        val actual = response.getJSONObject("data")
        check(answers.length() in 1..8 && actual.length() == answers.length())
        for (input in actual.keys()) {
            val answer = actual.get(input)
            check(answer is String && answers.optString(digest(input.encodeToByteArray())) == digest(answer.encodeToByteArray()))
        }
    }

    @Test
    fun liveReferenceInputValidation() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        assumeTrue("Requires the opt-in captured reference", "e16-player-input.js" in assets.list("").orEmpty())
        val text = assets.open("e16-player-input.js").use { it.readBytes().decodeToString(throwOnInvalidSequence = true) }
        val marker = "\"requests\": [{\"type\": \"n\", \"challenges\": ["
        val start = text.lastIndexOf(marker) + marker.length
        check(start > marker.length)
        val tail = text.indexOf("]}], \"output_preprocessed\": false", start)
        check(tail > start)
        val prefix = text.substring(0, start)
        val suffix = text.substring(tail)
        val reviewed = checkNotNull(me.ditom.downwind.probe.ReviewedReferencePlayers.load(context.assets))
        fun accepted(candidate: String) = reviewed.profile(
            me.ditom.downwind.probe.ReviewedReferencePlayers.executableDigest(candidate.encodeToByteArray()),
        ) != null
        check(accepted(text))
        check(accepted(prefix + "\"fresh-n_1\", \"fresh.n~2\"" + suffix))
        for (bad in listOf("", "42", "\"a\", \"a\"", "\"a\\u0022\"", "\"a\"];bad();[\"b\"",
            "\"${"x".repeat(129)}\"", (1..9).joinToString(", ") { "\"n$it\"" })) {
            check(!accepted(prefix + bad + suffix))
        }
        check(!accepted(" " + text))
        check(!accepted(text.replaceRange(start - marker.length, start, marker.replace("\"n\"", "\"sig\""))))
        check(!accepted(prefix + "\"valid-n\"" + suffix.replace("false", "true")))
    }

    @Test
    fun liveReferenceMetadata() = inForeground { foreground ->
        val ticket = File(context.noBackupFilesDir, PythonProbe.REFERENCE_TICKET)
        assumeTrue("Requires the one-use reference metadata authorization", ticket.isFile)
        val download = InstrumentationRegistry.getArguments().getString("referenceDownload") == "true"
        var plan: DownloadPlan.Merge? = null

        fun metadata(signal: CancellationSignal): String {
            val outcome = CompletableFuture<String>()
            if (download) PythonProbe.runLiveReferencePlan(context, signal, { plan = it }) { outcome.complete(it) }
            else PythonProbe.runMetadataPreflight(context, PythonProbe.REFERENCE_URL, signal) { outcome.complete(it) }
            return outcome.get(40, TimeUnit.SECONDS)
        }

        foreground.verify()
        check(metadata(CancellationSignal().apply { cancel() }) == "Metadata preflight CANCELLED")
        check(ticket.isFile) { "Cancellation before dispatch consumed the authorization" }
        val report = metadata(foreground.signal)
        check(!ticket.exists()) { "The reference metadata authorization was not consumed" }
        // This projection and its numeric diagnostics contain no format URLs or challenge values.
        report.lineSequence().forEach { Log.i("DownwindCompare", it) }
        foreground.verify()
        check(report.startsWith("{")) { "Live metadata did not complete. See the sanitized diagnostic." }
        val metadata = JSONObject(report.lineSequence().first())
        check(metadata.getString("status") == "ok" && metadata.getString("video_id") == "FaX-uawBMJw")
        check(metadata.getString("title").isNotBlank() && metadata.getDouble("duration") > 0)
        check(metadata.getInt("format_count") > 0) { "No formats were returned" }
        if (download) verifyReferenceDownload(checkNotNull(plan), foreground)
    }

    private fun verifyReferenceDownload(plan: DownloadPlan.Merge, foreground: ForegroundCheck) {
        foreground.verify()
        val result = CompletableFuture<DownloadResult>()
        val scratch = context.cacheDir.list()?.toSet().orEmpty()
        val processor = MediaPostprocessor(context.cacheDir, NativeMediaTools(File(context.applicationInfo.nativeLibraryDir)))
        val timeoutMillis = plan.video.timeoutMillis + plan.audio.timeoutMillis + 30_000
        val buckets = mutableMapOf<TransferRole, Long>()
        Log.i("DownwindCompare", "reference_download_budget_ms=$timeoutMillis video_ms=${plan.video.timeoutMillis} audio_ms=${plan.audio.timeoutMillis}")
        val outcome = PythonProbe.referenceDownloadCoordinator(MediaPublisher(context.contentResolver)).start(
            "Downwind-Reference-FaX-uawBMJw.mp4", plan, PythonProbe.referencePlanTransfer(context, plan), processor,
            timeoutMillis = timeoutMillis,
            onUpdate = { update ->
                if (update.progress == null) Log.i("DownwindCompare", "reference_download_stage=${update.stage}")
                val stream = update.stream
                val bytes = update.streamProgress?.downloadedBytes
                if (stream != null && bytes != null) {
                    val bucket = bytes / (256 * 1024)
                    if (bucket > buckets.getOrDefault(stream, -1)) {
                        buckets[stream] = bucket
                        Log.i("DownwindCompare", "reference_download_progress stream=$stream bytes=$bytes")
                    }
                }
            },
            onResult = { result.complete(it) },
        )
        check(outcome is DownloadStart.Accepted)
        foreground.signal.setOnCancelListener(outcome.job::cancel)
        val finished = try {
            result.get(timeoutMillis + 6_000, TimeUnit.MILLISECONDS)
        } finally {
            foreground.signal.setOnCancelListener(null)
            if (!result.isDone) outcome.job.cancel()
        }
        foreground.verify()
        check(!finished.stagingCleanupFailed && context.cacheDir.list()?.toSet().orEmpty() == scratch)
        val saved = finished.outcome as? DownloadOutcome.Saved
        check(saved != null) { "Reference download ended with ${finished.outcome}" }
        val file = saved.publication
        verifyReferencePlayback(file.uri, file.displayName, file.bytes)
    }

    @Test
    fun publishedReferencePlayback() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("referencePlayback") == "true")
        val downloads = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val name = "Downwind-Reference-FaX-uawBMJw.mp4"
        val columns = arrayOf(_ID, SIZE)
        val match = "$DISPLAY_NAME = ? AND $RELATIVE_PATH = ?"
        val (uri, bytes) = checkNotNull(context.contentResolver.query(downloads, columns, match,
            arrayOf(name, "Download/Downwind/"), null)).use { rows ->
            check(rows.moveToFirst())
            val file = ContentUris.withAppendedId(downloads, rows.getLong(0)) to rows.getLong(1)
            check(!rows.moveToNext())
            file
        }
        verifyReferencePlayback(uri, name, bytes)
    }

    private fun verifyReferencePlayback(uri: Uri, name: String, bytes: Long) {
        val open: (MediaExtractor) -> Unit = { it.setDataSource(context, uri, null) }
        check(PostprocessedMediaEvidence.tracks(open).keys == setOf("video/avc", "audio/mp4a-latm"))
        val audio = PostprocessedMediaEvidence.audioLevel(open, expectedChannels = 2, sampleLimit = 4 * 44_100 * 2L)
        check(audio.samples > 0 && audio.peak > 0)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val frame = checkNotNull(retriever.getFrameAtTime(1_000_000))
            frame.recycle()
        } finally {
            retriever.release()
        }
        Log.i("DownwindCompare", "reference_download_playable name=$name bytes=$bytes audio_samples=${audio.samples}")
    }

    @Test
    fun boundedLifecycle() = withForegroundEvaluator { evaluator, foreground ->
        val startup = V8DeviceProbe.STARTUP_SOURCE.encodeToByteArray()
        val cpu = V8DeviceProbe.CPU.encodeToByteArray()
        val pids = mutableSetOf<Int>()

        fun run(label: String, source: ByteArray, mode: Mode, status: Status,
                cancellation: CancellationSignal = foreground.signal, armed: (() -> Unit)? = null): IsolatedEvaluator.Outcome {
            Log.i("DownwindCompare", "bounded_case $label")
            val result = foreground.evaluate {
                evaluator.evaluate(source, mode = mode, cancellation = cancellation, armed = armed,
                    operationDeadline = SystemClock.elapsedRealtime() + 30_000)
            }
            expect(result, status)
            check(result.workerPid > 0 && pids.add(result.workerPid))
            if (status != Status.OK) check(result.bytes.isEmpty())
            return result
        }

        val tooLong = evaluator.evaluate(startup, mode = Mode.V8_BOUNDED_STARTUP,
            budget = V8DeviceProbe.BOUNDED_PARENT_MS + 1)
        check(expect(tooLong, Status.BAD_INPUT).workerPid == -1)
        run("source-denied", "console.log('{}');".encodeToByteArray(), Mode.V8_BOUNDED_FIXTURE, Status.BAD_INPUT)

        val handler = Handler(Looper.getMainLooper())
        val cancellation = CancellationSignal()
        val cancel = Runnable {
            Log.i("DownwindCompare", "bounded_cancel_requested")
            cancellation.cancel()
        }
        try {
            val cancelled = run("cancel", cpu, Mode.V8_BOUNDED_FIXTURE, Status.CANCELLED, cancellation) {
                check(handler.postDelayed(cancel, 1_500))
            }
            check(!cancelled.diedBeforeUnbind)
        } finally {
            handler.removeCallbacks(cancel)
        }

        check(run("cpu", cpu, Mode.V8_BOUNDED_FIXTURE, Status.WORKER_DIED).diedBeforeUnbind)
        check(run("wall", startup, Mode.V8_BOUNDED_WALL, Status.WORKER_DIED).diedBeforeUnbind)
        check(run("rss-stop", startup, Mode.V8_BOUNDED_RSS_PROBE, Status.WORKER_DIED).diedBeforeUnbind)
        val recovered = run("recovery", startup, Mode.V8_BOUNDED_STARTUP, Status.OK)
        check(recovered.bytes.decodeToString(throwOnInvalidSequence = true) == "{\"answer\":42}")
    }

    private fun verifyListingAnswer(fixture: String, bytes: ByteArray, reportPhases: Boolean = true) {
        val envelope = JSONObject(bytes.decodeToString(throwOnInvalidSequence = true))
        if (fixture == "heap-lower" || fixture == "heap-upper") {
            val count = if (fixture == "heap-lower") 240_000L else 1_280_000L
            check(envelope.length() == 2 && envelope.getLong("objects") == count &&
                envelope.getLong("sum") == count * (count - 1) / 2)
            return
        }
        val mixed = fixture == "listing-mixed"
        val result = if (mixed) envelope.getJSONObject("result") else envelope
        if (mixed && reportPhases) {
            val stamps = envelope.getJSONArray("stamps")
            check(stamps.length() == 8)
            val times = (0 until stamps.length()).map(stamps::getLong)
            val durations = times.zipWithNext { start, finish -> finish - start }
            check(durations.all { it >= 0 })
            Log.i("DownwindCompare", "listing_phases parse=${durations[0]} transform=${durations[1]} " +
                "generate=${durations[2]} compile=${durations[4]} setup=${durations[5]} challenges=${durations[6]}")
        }
        val responses = result.getJSONArray("responses")
        val n = if (mixed) "119-clip-g17-17-xyz" else "fixture-xyz"
        check(result.getString("type") == "result" && responses.length() == 2)
        check(responses.getJSONObject(0).getJSONObject("data").getString("xyz") == n)
        check(responses.getJSONObject(1).getJSONObject("data").getString("abcd") == "dcba")
    }

    private fun inForeground(requireV8: Boolean = true, block: (ForegroundCheck) -> Unit) {
        if (requireV8) requireOptIn()
        val cancellation = CancellationSignal()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val lifecycle = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) cancellation.cancel()
            }
            val focus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
                if (!focused) cancellation.cancel()
            }
            val screen = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = cancellation.cancel()
            }
            scenario.onActivity { it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                activity.lifecycle.addObserver(lifecycle)
                activity.window.decorView.viewTreeObserver.addOnWindowFocusChangeListener(focus)
            }
            ContextCompat.registerReceiver(context, screen, IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            cancellation.setOnCancelListener { Log.w("DownwindCompare", "Foreground lost") }
            fun checkForeground() {
                check(!cancellation.isCanceled) { "Foreground lost during the comparison" }
                check(scenario.state == Lifecycle.State.RESUMED) { "Comparison activity paused" }
                scenario.onActivity { activity ->
                    val awake = activity.getSystemService(PowerManager::class.java).isInteractive
                    val locked = activity.getSystemService(KeyguardManager::class.java).isKeyguardLocked
                    val focused = activity.hasWindowFocus()
                    Log.i("DownwindCompare", "foreground awake=$awake locked=$locked focused=$focused")
                    check(awake && !locked && focused) { "Comparison requires an awake, focused caller" }
                }
                check(!cancellation.isCanceled) { "Foreground lost during the comparison" }
            }
            try {
                block(ForegroundCheck(cancellation, ::checkForeground))
            } finally {
                context.unregisterReceiver(screen)
                scenario.onActivity { activity ->
                    activity.window.decorView.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
                    activity.lifecycle.removeObserver(lifecycle)
                }
            }
        }
    }

    private fun compareInForeground(cancellation: CancellationSignal, checkForeground: () -> Unit) {
        val fixtures = mapOf("small" to "fixture-xyz", "packed-table" to "119-clip-xyz",
            "object-records" to "g17-17-xyz", "structured" to "")
        val pids = mutableSetOf<Int>()
        var deadline = 0L
        IsolatedEvaluator(context, traceLifecycle = true) { message ->
            if (message.contains(" job_deadline deadline=")) {
                deadline = message.substringAfter(" job_deadline deadline=").substringBefore(' ').toLong()
            }
            Log.i("DownwindCompare", message)
        }.use { evaluator ->
            for ((name, nAnswer) in fixtures) {
                val source = context.assets.open("v8-device-fixtures/$name.js").use { it.readBytes() }
                var firstResult: ByteArray? = null
                repeat(3) { iteration ->
                    val modes = if (iteration % 2 == 0) listOf(Mode.NORMAL, Mode.V8_FIXTURE)
                        else listOf(Mode.V8_FIXTURE, Mode.NORMAL)
                    for (mode in modes) {
                        checkForeground()
                        deadline = 0
                        Log.i("DownwindCompare", "compare fixture=$name sample=${iteration + 1} mode=$mode")
                        val output = evaluator.evaluate(source, mode = mode, cancellation = cancellation,
                            operationDeadline = SystemClock.elapsedRealtime() + 30_000)
                        val returned = SystemClock.elapsedRealtime()
                        checkForeground()
                        expect(output, Status.OK)
                        check(returned < deadline) { "$name $mode retired after the job deadline" }
                        check(output.workerPid > 0 && pids.add(output.workerPid) && !output.diedBeforeUnbind)
                        if (firstResult == null) firstResult = output.bytes
                        check(output.bytes.contentEquals(firstResult)) { "$name result bytes differed" }
                        val json = JSONObject(output.bytes.decodeToString(throwOnInvalidSequence = true))
                        if (name == "structured") {
                            check(json.length() == 1 && json.getInt("answer") == 225791)
                        } else {
                            val responses = json.getJSONArray("responses")
                            check(json.getString("type") == "result" && responses.length() == 2)
                            check(responses.getJSONObject(0).getJSONObject("data").getString("xyz") == nAnswer)
                            check(responses.getJSONObject(1).getJSONObject("data").getString("abcd") == "dcba")
                        }
                        val digest = MessageDigest.getInstance("SHA-256").digest(output.bytes).toHexString()
                        Log.i("DownwindCompare", "verified fixture=$name mode=$mode sha256=$digest " +
                            "deadlineMarginMs=${deadline - returned}")
                    }
                }
            }
        }
    }
}
