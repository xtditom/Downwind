package me.ditom.downwind.probe

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit.SECONDS

internal object JavaScriptProbe {
    private data class Output(val exit: Int, val stdout: String, val stderr: String, val timedOut: Boolean) {
        val success get() = !timedOut && exit == 0 && stderr.isEmpty()
        val failure get() = !timedOut && exit != 0 && stdout.isEmpty()
    }

    private data class Check(
        val label: String,
        val args: List<String>,
        val timeoutSeconds: Long = 5,
        val accepts: (Output) -> Boolean,
    )

    fun run(context: Context, executable: File, runPython: (String) -> String): List<String> {
        val scratch = Files.createTempDirectory(context.cacheDir.toPath(), "downwind-js-").toFile()
        val report = mutableListOf<String>()
        try {
            val fixtures = listOf("valid.js", "stdlib.mjs", "syntax-error.js", "runtime-error.js", "timeout.js")
            for (name in fixtures) {
                context.assets.open("javascript-probe/$name").use { input ->
                    File(scratch, name).outputStream().use { input.copyTo(it) }
                }
            }
            fun script(name: String) = listOf("--script", File(scratch, name).absolutePath)
            val json = """{"value":42,"values":[4,6,8],"text":"✓"}"""
            val checks = listOf(
                Check("detector banner", listOf("--help")) {
                    it.success && it.stdout.lineSequence().firstOrNull() == "QuickJS-ng version 0.18.0"
                },
                Check("version", listOf("--version")) { it.success && it.stdout.trim() == "0.18.0" },
                Check("classic script JSON", script("valid.js")) { it.success && it.stdout.trim() == json },
                Check("standard modules", listOf("--module", File(scratch, "stdlib.mjs").absolutePath)) {
                    it.success && it.stdout.trim() == """{"math":8,"timer":"function"}"""
                },
                Check("syntax error", script("syntax-error.js")) { it.failure && "SyntaxError" in it.stderr },
                Check("runtime error", script("runtime-error.js")) {
                    it.failure && "Error: downwind-probe-runtime" in it.stderr
                },
                Check("timeout and reap", script("timeout.js"), timeoutSeconds = 1) {
                    it.timedOut && it.exit != 0 && it.stdout.isEmpty() && it.stderr.isEmpty()
                },
                Check("script after timeout", script("valid.js")) { it.success && it.stdout.trim() == json },
            )
            for (mode in listOf("Direct", "Python")) {
                for (check in checks) {
                    val label = "$mode QuickJS ${check.label}"
                    val command = listOf(executable.absolutePath) + check.args
                    report += try {
                        val output = if (mode == "Direct") {
                            runDirect(command, scratch, check.timeoutSeconds)
                        } else {
                            val request = JSONObject().put("command", JSONArray(command))
                                .put("timeout", check.timeoutSeconds)
                            val response = JSONObject(runPython(request.toString()))
                            Output(response.getInt("exit"), response.getString("stdout"),
                                response.getString("stderr"), response.getBoolean("timedOut"))
                        }
                        val passed = check.accepts(output)
                        val witness = if (output.stdout.isEmpty()) "" else ", ${output.stdout.lineSequence().first()}"
                        "$label ${if (passed) "PASS" else "FAIL"} | exit=${output.exit}, " +
                            "stdout=${output.stdout.length} chars, stderr=${output.stderr.length} chars, " +
                            "timedOut=${output.timedOut}$witness"
                    } catch (error: Exception) {
                        "$label FAIL | ${error.javaClass.simpleName}: ${error.message}"
                    }
                }
            }
        } finally {
            val removed = scratch.deleteRecursively()
            report += "JavaScript scratch cleanup ${if (removed) "PASS" else "FAIL"} | removed=$removed"
        }
        return report
    }

    private fun runDirect(command: List<String>, scratch: File, timeoutSeconds: Long): Output {
        val stdout = File(scratch, "stdout.txt")
        val stderr = File(scratch, "stderr.txt")
        val child = ProcessBuilder(command).redirectOutput(stdout).redirectError(stderr).start()
        try {
            child.outputStream.close()
            val timedOut = !child.waitFor(timeoutSeconds, SECONDS)
            if (timedOut) {
                child.destroyForcibly()
                check(child.waitFor(5, SECONDS)) { "Could not reap QuickJS after timeout" }
            }
            return Output(child.exitValue(), stdout.readText(), stderr.readText(), timedOut)
        } finally {
            if (child.isAlive) {
                child.destroyForcibly()
                child.waitFor(5, SECONDS)
            }
        }
    }
}
