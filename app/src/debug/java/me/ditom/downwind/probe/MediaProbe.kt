package me.ditom.downwind.probe

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS

internal object MediaProbe {
    fun runDirect(nativeDirectory: File, cacheDirectory: File): List<String> {
        val missing = File(cacheDirectory, "downwind-missing-${System.nanoTime()}.mp4")
        val readers = Executors.newFixedThreadPool(2)
        try {
            return listOf("ffmpeg", "ffprobe").flatMap { tool ->
                val executable = File(nativeDirectory, "lib$tool.so").absolutePath
                val invalid = if (tool == "ffmpeg") listOf("-i", missing.path) else listOf(missing.path)
                listOf("version" to listOf("-version"), "missing input" to (listOf("-v", "error") + invalid))
                    .map { (test, args) ->
                        try {
                            val child = ProcessBuilder(listOf(executable) + args).start()
                            try {
                                child.outputStream.close()
                                val stdout = readers.submit<String> { child.inputStream.bufferedReader().use { it.readText() } }
                                val stderr = readers.submit<String> { child.errorStream.bufferedReader().use { it.readText() } }
                                check(child.waitFor(10, SECONDS)) { "timed out" }
                                val output = stdout.get(5, SECONDS)
                                val errors = stderr.get(5, SECONDS)
                                val exit = child.exitValue()
                                val version = output.lineSequence().firstOrNull().orEmpty()
                                val ok = if (test == "version") {
                                    exit == 0 && version.startsWith("$tool version 8.1.4 ") && errors.isEmpty()
                                } else {
                                    exit != 0 && output.isEmpty() && "No such file or directory" in errors
                                }
                                val detail = if (test == "version") version.take(120) else "missing file reported=${"No such file or directory" in errors}"
                                "Direct $tool $test ${if (ok) "PASS" else "FAIL"} | exit=$exit, " +
                                    "stdout=${output.length} chars, stderr=${errors.length} chars, $detail"
                            } finally {
                                if (child.isAlive) {
                                    child.destroyForcibly()
                                    child.waitFor(5, SECONDS)
                                }
                            }
                        } catch (error: Exception) {
                            "Direct $tool $test FAIL | ${error.javaClass.simpleName}: ${error.message}"
                        }
                    }
            }
        } finally {
            readers.shutdownNow()
        }
    }
}
