package me.ditom.downwind.media

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.atomic.AtomicLong

internal enum class MediaTool(val executable: String) { FFMPEG("libffmpeg.so"), FFPROBE("libffprobe.so") }
internal data class NativeMediaResult(val exitCode: Int, val output: ByteArray, val hadErrors: Boolean)
internal class MediaChildNotReaped : IOException()

/** Runs the bundled tools without a shell. Raw diagnostics stay inside the job. */
internal class NativeMediaTools(
    private val nativeLibraryDir: File,
    private val start: (ProcessBuilder) -> Process = ProcessBuilder::start,
) {
    fun run(
        tool: MediaTool,
        args: List<String>,
        work: File,
        checkpoint: () -> Unit,
        onMediaTime: ((Long) -> Unit)? = null,
    ): NativeMediaResult {
        checkpoint()
        val readers = Executors.newFixedThreadPool(2)
        try {
            val child = start(ProcessBuilder(listOf(File(nativeLibraryDir, tool.executable).absolutePath) + args)
                .directory(work))
            try {
                child.outputStream.close()
                val latest = AtomicLong(-1)
                val stdout = readers.submit<ByteArray> {
                    if (onMediaTime == null) readBounded(child.inputStream, 8192)
                    else readProgress(child.inputStream, latest)
                }
                val stderr = readers.submit<ByteArray> { readBounded(child.errorStream, 8192) }
                var reported = -1L
                fun poll() {
                    checkpoint()
                    val position = latest.get()
                    if (position > reported) {
                        reported = position
                        onMediaTime?.invoke(position)
                        checkpoint()
                    }
                }
                while (!child.waitFor(25, MILLISECONDS)) {
                    poll()
                    if (stdout.isDone) stdout.get()
                    if (stderr.isDone) stderr.get()
                }
                val output = await(stdout, ::poll)
                val errors = await(stderr, ::poll)
                poll()
                return NativeMediaResult(child.exitValue(), output, errors.isNotEmpty())
            } finally {
                try {
                    if (child.isAlive) terminate(child)
                } finally {
                    // Readers own stdout and stderr. Closing stdin again is harmless after a failed start-up step.
                    runCatching { child.outputStream.close() }
                }
            }
        } finally {
            readers.shutdownNow()
        }
    }

    private fun await(result: Future<ByteArray>, poll: () -> Unit): ByteArray {
        while (!result.isDone) {
            poll()
            Thread.sleep(5)
        }
        return result.get()
    }

    private fun terminate(child: Process) {
        try {
            child.destroyForcibly()
        } catch (_: Exception) {
            if (child.isAlive) throw MediaChildNotReaped()
        }
        val deadline = System.nanoTime() + MILLISECONDS.toNanos(2_000)
        var interrupted = Thread.interrupted()
        try {
            while (child.isAlive && System.nanoTime() < deadline) {
                try {
                    child.waitFor(25, MILLISECONDS)
                } catch (_: InterruptedException) {
                    interrupted = true
                }
            }
            if (child.isAlive) throw MediaChildNotReaped()
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    private fun readBounded(source: InputStream, limit: Int): ByteArray = source.use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            if (output.size() + count > limit) throw IOException("Media tool output exceeded its limit")
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    }

    private fun readProgress(source: InputStream, latest: AtomicLong): ByteArray = source.buffered().use { input ->
        val line = StringBuilder()
        // Not accumulated. About 3 KB per second of FFmpeg run time, so this allows a very long copy.
        var remaining = 32 * 1024 * 1024
        while (true) {
            val byte = input.read()
            if (byte == -1) break
            if (--remaining < 0 || line.length > 1024) throw IOException("Media progress exceeded its limit")
            if (byte == '\n'.code) {
                val text = line.toString()
                if (text.startsWith("out_time_us=")) {
                    text.substringAfter('=').trim().toLongOrNull()?.let { time ->
                        if (time > latest.get()) latest.set(time)
                    }
                }
                line.setLength(0)
            } else {
                line.append(byte.toChar())
            }
        }
        byteArrayOf()
    }
}
