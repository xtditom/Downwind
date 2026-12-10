package me.ditom.downwind.probe

import android.content.Context
import android.util.Log
import java.io.File
import java.security.MessageDigest
import me.ditom.downwind.probe.EvaluatorProtocol.Status

internal object V8DeviceProbe {
    private const val LIBRARY = "downwind_v8_device_probe"
    const val BOUNDED_CPU_SECONDS = 8
    const val BOUNDED_WALL_MS = 12_000
    const val BOUNDED_PARENT_MS = 14_000L
    const val BOUNDED_RSS_KIB = 512 * 1024
    const val BOUNDED_MIN_AVAILABLE_KIB = 2 * 1024 * 1024
    const val STARTUP_SOURCE = "new ArrayBuffer(3).byteLength + 39"
    private const val STARTUP_SHA256 = "d3eb6f95c4e195a980f616a39a72f9aab28d99250814402c6f435101bec7cf2c"
    private const val MIXED_SHA256 = "830858442a25876067c2fadaa20d0837380fb1a79dde478b3a30a95896248662"
    internal const val REFERENCE_SHA256 = "972c1ffa2908335e5683e5853324d9e46f645781b098bbda1711f0534b5e8e3c"
    private const val REFERENCE_CODE_SHA256 = "2a494d0c395b8e24d0615af380c235877e621ca1b584dd6ddf65eee4c0e8e0ac"
    private const val REFERENCE_INPUT_PREFIX = "\"requests\": [{\"type\": \"n\", \"challenges\": ["
    private const val REFERENCE_INPUT_SUFFIX = "]}], \"output_preprocessed\": false})));\n        "
    private val nInput = Regex("\"[A-Za-z0-9_.~-]{1,128}\"")
    const val CPU = "for (;;) {}"
    const val OUTPUT_LIMIT = "console.log('x'.repeat(262145));"
    const val BAD_JSON = "console.log('{\"x\":1,\"x\":2}');"
    const val DOUBLE_RESULT = "console.log('{}'); console.log('{}');"
    const val EXTERNAL_LIMIT = """const below = new ArrayBuffer(8388608);
        let refused = false; try { new ArrayBuffer(1); } catch (e) { refused = e instanceof RangeError; }
        console.log(JSON.stringify({size:below.byteLength, refused}));"""
    const val STACK = """let limited = false;
        try { (function descend(n) { return n + descend(n+1); })(1); } catch (e) { limited = e instanceof RangeError; }
        console.log(JSON.stringify({limited}));"""

    private val fixtureDigests = setOf(
        "b0a7d5ddcef4135a1e81bf2b3dd2499a28311b34458a8c2f21c84effcedab6e7",
        "25eb848b67bfee15ec61de0a764615b7071bcb56e833d9d6cfda663b375058cd",
        "20fe888ab5b092e00596ab3d82fb098ea72d1405860800a0ac65bfc54a19a686",
        "1126877694966d3764765f5d09d49d3789b6e3b8eec9c51529e053ac8223b30d",
        MIXED_SHA256,
        "af8a531d35b56ed048176598e659905ec10113b283f855ec9ab085e3613a3664",
        "9b54628880361b68e0f2278f2d19bb1d6fb6b1a560ec88ecd23a6735eb650e5a",
        "679f6bba80a897571f7a099b57e32da094304381bb92703a3c1e670ac578a3e7",
        "76fdb511cf13ebfa598a53ac1d27148492a3556ad70165412b46abdc69261f6c",
    )
    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    private val controlDigests by lazy {
        listOf(CPU, OUTPUT_LIMIT, BAD_JSON, DOUBLE_RESULT, EXTERNAL_LIMIT, STACK)
            .mapTo(mutableSetOf()) { digest(it.encodeToByteArray()) }
    }

    fun isPackaged(context: Context): Boolean =
        File(context.applicationInfo.nativeLibraryDir, "lib$LIBRARY.so").isFile

    fun isTrustedFixture(source: ByteArray): Boolean = digest(source) in fixtureDigests

    fun isReviewedReference(source: ByteArray): Boolean {
        if (source.size !in 1..EvaluatorProtocol.SOURCE_LIMIT) return false
        // Only the bounded canonical JSON string array may vary. Keep every other byte pinned.
        val tailStart = (source.size - 1200).coerceAtLeast(0)
        val tail = String(source, tailStart, source.size - tailStart, Charsets.ISO_8859_1)
        val marker = tail.lastIndexOf(REFERENCE_INPUT_PREFIX)
        if (marker < 0 || !tail.endsWith(REFERENCE_INPUT_SUFFIX)) return false
        val start = marker + REFERENCE_INPUT_PREFIX.length
        val end = tail.length - REFERENCE_INPUT_SUFFIX.length
        if (start >= end) return false
        val values = tail.substring(start, end).split(", ")
        if (values.size !in 1..8 || values.toSet().size != values.size || values.any { !nInput.matches(it) }) return false
        val hash = MessageDigest.getInstance("SHA-256")
        hash.update(source, 0, tailStart + start)
        hash.update(source, tailStart + end, source.size - tailStart - end)
        return hash.digest().toHexString() == REFERENCE_CODE_SHA256
    }

    fun evaluate(source: ByteArray, mode: EvaluatorProtocol.Mode): ByteArray {
        val trusted = if (mode == EvaluatorProtocol.Mode.V8_LIVE_REFERENCE) {
            isReviewedReference(source)
        } else {
            val hash = digest(source)
            when {
                mode.v8Startup -> hash == STARTUP_SHA256
                mode.bounded -> hash == MIXED_SHA256 || hash == REFERENCE_SHA256 || hash == digest(CPU.encodeToByteArray())
                else -> hash in fixtureDigests || hash in controlDigests
            }
        }
        if (!trusted) return byteArrayOf(Status.BAD_INPUT.ordinal.toByte())

        Log.i("DownwindV8", "guarded_library_load_start")
        try {
            System.loadLibrary(LIBRARY)
        } catch (error: UnsatisfiedLinkError) {
            // This isolated diagnostic uses only the qualified installer-managed APK libraries.
            Log.e("DownwindV8", "library_load_failed", error)
            return byteArrayOf(Status.LOAD_ERROR.ordinal.toByte())
        }
        Log.i("DownwindV8", "guarded_library_load_done")
        return nativeEvaluate(source, mode.v8Startup, mode.bounded).also { Log.i("DownwindV8", "native_status=${it[0]}") }
    }

    @JvmStatic private external fun nativeEvaluate(source: ByteArray, startup: Boolean, bounded: Boolean): ByteArray
}
