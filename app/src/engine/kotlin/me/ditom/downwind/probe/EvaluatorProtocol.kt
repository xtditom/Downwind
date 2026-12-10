package me.ditom.downwind.probe

import android.util.JsonReader
import android.util.JsonToken
import java.io.IOException
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

internal object EvaluatorProtocol {
    const val VERSION = 1
    const val JOB = 1
    const val ARMED = 2
    const val RESULT = 3
    const val SOURCE_LIMIT = 8 * 1024 * 1024
    const val RESULT_LIMIT = 256 * 1024
    const val REVISION = "ba8db47f2ed77b73cee26d3beb5a82ddaa4318ed"
    const val RUNTIME_VERSION = "0.18.0"
    const val QUICKJS_WALL_SOURCE = "console.log('{\"answer\":42}');"
    val fixtureName = Regex("evaluator-[0-9a-f]{32}")

    enum class Mode(val v8: Boolean = false, val bounded: Boolean = false) {
        NORMAL, INTERRUPT, HARD_CPU, HARD_WALL, DELAY,
        V8_STARTUP(true), V8_FIXTURE(true), V8_WALL(true), V8_WRONG_REPLY(true), V8_DELAY(true), QUICKJS_WALL,
        V8_BOUNDED_FIXTURE(true, true), V8_BOUNDED_STARTUP(true, true), V8_BOUNDED_WALL(true, true),
        V8_BOUNDED_RSS_PROBE(true, true), V8_LIVE_REFERENCE(true, true);

        val v8Startup get() = this != V8_FIXTURE && this != V8_BOUNDED_FIXTURE && this != V8_LIVE_REFERENCE
    }

    /** The only modes a non-debuggable application build admits. The rest are diagnostics and fault injection. */
    val applicationModes = setOf(Mode.V8_BOUNDED_STARTUP, Mode.V8_LIVE_REFERENCE)
    // Keep the first six values in sync with the JNI result frame.
    enum class Status {
        OK, EVALUATION_ERROR, OUTPUT_LIMIT, INTERRUPTED, NO_OUTPUT, BAD_INPUT, BAD_JSON,
        TIMEOUT, CANCELLED, WORKER_DIED, BUSY, PROTOCOL_ERROR, LOAD_ERROR, TEARDOWN_ERROR,
    }

    private fun strictUtf8() = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)

    fun utf8(bytes: ByteArray, offset: Int = 0): String =
        strictUtf8().decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset)).toString()

    fun validateSourceUtf8(bytes: ByteArray): Boolean {
        val input = ByteBuffer.wrap(bytes)
        val scratch = CharBuffer.allocate(minOf(bytes.size, 8192))
        val decoder = strictUtf8()
        while (true) {
            val result = decoder.decode(input, scratch, true)
            if (result.isError) return false
            if (result.isUnderflow) break
            scratch.clear()
        }
        scratch.clear()
        while (true) {
            // Android's decoder can defer reporting a truncated sequence until flush.
            val result = decoder.flush(scratch)
            if (!result.isOverflow) return result.isUnderflow
            scratch.clear()
        }
    }

    fun validJson(bytes: ByteArray): Boolean = try {
        JsonReader(StringReader(EvaluatorProtocol.utf8(bytes))).use { reader ->
            reader.peek() == JsonToken.BEGIN_OBJECT && readValue(reader, 0) && reader.peek() == JsonToken.END_DOCUMENT
        }
    } catch (_: IOException) {
        false
    } catch (_: IllegalStateException) {
        false
    }

    private fun readValue(reader: JsonReader, depth: Int): Boolean {
        if (depth > 32) return false
        when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                val keys = mutableSetOf<String>()
                while (reader.hasNext()) {
                    if (!keys.add(reader.nextName()) || !readValue(reader, depth + 1)) return false
                }
                reader.endObject()
            }
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray()
                while (reader.hasNext()) if (!readValue(reader, depth + 1)) return false
                reader.endArray()
            }
            JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
            JsonToken.BOOLEAN -> reader.nextBoolean()
            JsonToken.NULL -> reader.nextNull()
            else -> return false
        }
        return true
    }
}
