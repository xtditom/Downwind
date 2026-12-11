package me.ditom.downwind

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.HttpURLConnection
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import me.ditom.downwind.engine.EngineRejection
import me.ditom.downwind.engine.EngineReleases
import me.ditom.downwind.engine.EngineStore
import me.ditom.downwind.engine.EngineVersion
import me.ditom.downwind.engine.InstallOutcome
import me.ditom.downwind.engine.ReleaseSignature
import me.ditom.downwind.engine.YouTubeUrl
import me.ditom.downwind.engine.install
import me.ditom.downwind.engine.recheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EngineUpdateTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val store by lazy { EngineStore(File(folder.root, "engines"), BUNDLED, ReleaseSignature.withKey(keys.public)) }

    @Test
    fun verifiesAPublishedUpstreamReleaseSignature() {
        // The yt-dlp 2026.12.06 checksum list and its detached signature, unchanged.
        fun resource(name: String) = checkNotNull(javaClass.getResourceAsStream("/yt-dlp-release/$name")).readBytes()
        val armored = File("src/engine/assets/yt-dlp-release-key.asc").readText()
        val signature = checkNotNull(ReleaseSignature.fromArmoredKey(armored, ReleaseSignature.YT_DLP_FINGERPRINT))
        val sums = resource("SHA2-256SUMS")
        val signed = resource("SHA2-256SUMS.sig")
        assertTrue(signature.verify(sums, signed))
        assertFalse(signature.verify(sums.copyOf().also { it[0] = (it[0] + 1).toByte() }, signed))
        assertFalse(signature.verify(sums, signed.copyOf().also { it[it.size - 1] = (it.last() + 1).toByte() }))
        assertFalse(signature.verify(sums, signed.copyOf(40)))
        assertFalse(signature.verify(sums, signed + 0))
        assertFalse(ReleaseSignature.withKey(keys.public).verify(sums, signed))
        assertNull(ReleaseSignature.fromArmoredKey(armored, "0".repeat(40)))
    }

    @Test
    fun versionsCompareNumerically() {
        assertTrue(EngineVersion.isNewer("2026.12.06", "2026.11.23"))
        assertTrue(EngineVersion.isNewer("2026.12.06.1", "2026.12.06"))
        assertFalse(EngineVersion.isNewer("2026.12.06", "2026.12.06"))
        assertFalse(EngineVersion.isValid("../2026.12.06"))
    }

    @Test
    fun rejectsUnauthenticOlderOrMislabelledReleases() {
        assertNull(store.inspect(release("2026.12.06"), "2026.12.06"))
        val unsigned = release("2026.12.07").also { File(it, EngineStore.SIGNATURE).writeBytes(ByteArray(64)) }
        assertEquals(EngineRejection.SIGNATURE, store.inspect(unsigned, "2026.12.07"))
        val swapped = release("2026.12.08").also { File(it, EngineStore.ENGINE).appendBytes(byteArrayOf(0)) }
        assertEquals(EngineRejection.DIGEST, store.inspect(swapped, "2026.12.08"))
        // A genuine older release served under a newer tag.
        assertEquals(EngineRejection.VERSION, store.inspect(release("2026.12.01"), "2026.12.09"))
        assertEquals(EngineRejection.NOT_NEWER, store.inspect(release(BUNDLED), BUNDLED))
        assertEquals(EngineRejection.CONTENTS, store.inspect(release("2026.12.10", ejs = false), "2026.12.10"))
        assertNull(store.activate(unsigned, "2026.12.07"))
        assertTrue(store.active().bundled)
    }

    @Test
    fun activatesRollsBackAndFallsBackFromDamage() {
        assertEquals("2026.12.06", store.activate(release("2026.12.06"), "2026.12.06")?.version)
        assertNull("no downgrade", store.activate(release("2026.12.01"), "2026.12.01"))
        val newest = checkNotNull(store.activate(release("2026.12.07"), "2026.12.07"))
        assertEquals(newest, store.active())

        // Damage to the active release uses the one before it.
        checkNotNull(newest.file).appendBytes(byteArrayOf(0))
        assertEquals("2026.12.06", store.active().version)

        assertNotNull(store.activate(release("2026.12.08"), "2026.12.08"))
        assertEquals("2026.12.06", store.rollback().version)
        assertTrue(store.rollback().bundled)
        assertTrue(store.rollback().bundled)
        assertEquals(BUNDLED, store.active().version)
    }

    @Test
    fun aChangedRuntimeRechecksADownloadedEngineOnce() {
        val checked = mutableListOf<String>()
        fun recheck(runtime: String, result: (String) -> Boolean = { true }) =
            store.recheck(runtime, { false }) { checked += it.version; result(it.version) }.version

        // The bundled engine has nothing to fall back to, so it is never rechecked.
        assertEquals(BUNDLED, recheck("webview 1"))
        store.activate(release("2026.12.06"), "2026.12.06")
        assertEquals("2026.12.06", recheck("webview 1"))
        assertEquals("2026.12.06", recheck("webview 1"))
        assertEquals("2026.12.06", recheck("webview 2"))
        // One failure that does not repeat keeps the engine.
        var failures = 1
        assertEquals("2026.12.06", recheck("webview 3") { failures-- <= 0 })
        assertEquals(List(4) { "2026.12.06" }, checked)
    }

    @Test
    fun aRecheckReplacesAnEngineOnlyWhenTheEarlierOnePasses() {
        store.activate(release("2026.12.06"), "2026.12.06")
        store.activate(release("2026.12.07"), "2026.12.07")

        // A runtime that fails every engine, or a cancelled check, changes nothing and is retried.
        assertEquals("2026.12.07", store.recheck("webview 2", { false }) { false }.version)
        var cancelled = false
        assertEquals("2026.12.07", store.recheck("webview 2", { cancelled }) { cancelled = true; false }.version)
        assertNull(store.checkedRuntime(store.active()))

        assertEquals("2026.12.06", store.recheck("webview 2", { false }) { it.version != "2026.12.07" }.version)
        assertEquals("2026.12.06", store.active().version)
        assertEquals("webview 2", store.checkedRuntime(store.active()))
        // The next failure falls back to the bundled engine.
        assertTrue(store.recheck("webview 3", { false }) { it.bundled }.bundled)
    }

    @Test
    fun anAbandonedDownloadLeavesTheActiveEngineAlone() {
        store.activate(release("2026.12.06"), "2026.12.06")
        val abandoned = store.newStaging().also { File(it, EngineStore.ENGINE).writeText("partial") }
        assertEquals("2026.12.06", store.active().version)
        store.newStaging()
        assertFalse(abandoned.exists())
    }

    @Test
    fun cancellationOrNetworkLossDuringAnUpdateLeavesTheActiveEngine() {
        store.activate(release("2026.12.06"), "2026.12.06")
        val source = release("2026.12.07")

        // Interrupted or cancelled while the engine file, the last and largest one, is arriving.
        for (cancel in listOf(false, true)) {
            var cancelled = false
            val outcome = store.install("2026.12.07", { cancelled }, { directory ->
                download(source, directory, { cancelled }) {
                    if (cancel) cancelled = true else throw IOException("Connection reset")
                }
            }) { error("an incomplete release must not be checked") }
            assertEquals(if (cancel) InstallOutcome.Cancelled else InstallOutcome.DownloadFailed, outcome)
            assertUnchanged()
        }

        // A connection that ends early without an error.
        val truncated = store.install("2026.12.07", { false }, { directory ->
            download(source, directory, { false }, truncate = true) {}
        }) { error("a truncated release must not be checked") }
        assertEquals(InstallOutcome.Rejected(EngineRejection.DIGEST), truncated)
        assertUnchanged()

        var cancelled = false
        val duringCheck = store.install("2026.12.07", { cancelled }, { download(source, it, { cancelled }) {} }) {
            cancelled = true
            false
        }
        assertEquals(InstallOutcome.Cancelled, duringCheck)
        assertUnchanged()

        val incompatible = store.install("2026.12.07", { false }, { download(source, it, { false }) {} }) { false }
        assertEquals(InstallOutcome.Incompatible, incompatible)
        assertUnchanged()

        val installed = store.install("2026.12.07", { false }, { download(source, it, { false }) {} }) { true }
        assertEquals(InstallOutcome.Installed(store.active()), installed)
        assertEquals("2026.12.07", store.active().version)
    }

    private fun assertUnchanged() {
        assertEquals("2026.12.06", store.active().version)
        val leftovers = File(folder.root, "engines").list().orEmpty().filter { it.startsWith("staging-") }
        assertEquals(emptyList<String>(), leftovers)
    }

    /** The real download code over fake connections. [midEngine] runs after the first engine bytes. */
    private fun download(
        source: File,
        target: File,
        cancelled: () -> Boolean,
        truncate: Boolean = false,
        midEngine: () -> Unit,
    ) = EngineReleases.download("2026.12.07", target, System.nanoTime() + 10_000_000_000L, cancelled) { url ->
        val name = url.path.substringAfterLast('/')
        val bytes = File(source, name).readBytes()
        val engine = name == EngineStore.ENGINE
        val body = if (engine && truncate) bytes.copyOf(bytes.size / 2) else bytes
        object : HttpURLConnection(url) {
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun getResponseCode() = HTTP_OK
            override fun getInputStream() = object : ByteArrayInputStream(body) {
                var reads = 0
                override fun read(buffer: ByteArray): Int {
                    if (engine && reads++ == 1) midEngine()
                    return super.read(buffer, 0, minOf(buffer.size, 64))
                }
            }
        }
    }

    @Test
    fun singleVideoLinksReduceToTheirId() {
        val id = "FaX-uawBMJw"
        listOf(
            "https://www.youtube.com/watch?v=$id", " https://youtube.com/watch?v=$id&list=PL1&t=3 ",
            "https://m.youtube.com/watch?app=desktop&v=$id", "https://youtu.be/$id?si=abc",
            "https://www.youtube.com/shorts/$id", "youtu.be/$id", "http://www.youtube.com/watch?v=$id",
        ).forEach { assertEquals(it, id, YouTubeUrl.videoId(it)) }
        listOf(
            "", id, "https://www.youtube.com/playlist?list=PL1", "https://www.youtube.com/watch?v=short",
            "https://www.youtube.com/watch?v=$id&v=$id", "https://evil.example/watch?v=$id",
            "https://youtube.com.evil.example/watch?v=$id", "https://user@www.youtube.com/watch?v=$id",
            "https://www.youtube.com:444/watch?v=$id", "ftp://youtu.be/$id", "https://youtu.be/$id/x", "not a link",
        ).forEach { assertNull(it, YouTubeUrl.videoId(it)) }
    }

    private fun release(version: String, ejs: Boolean = true): File {
        val directory = folder.newFolder()
        val archive = ByteArrayOutputStream().also { bytes ->
            bytes.write("#!/usr/bin/env python3\n".encodeToByteArray())
            ZipOutputStream(bytes).use { zip ->
                val names = listOf("yt_dlp/version.py") +
                    if (ejs) listOf("yt_dlp_ejs/yt/solver/core.min.js", "yt_dlp_ejs/yt/solver/lib.min.js") else emptyList()
                for (name in names) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write("__version__ = '$version'\n".encodeToByteArray())
                    zip.closeEntry()
                }
            }
        }.toByteArray()
        val digest = MessageDigest.getInstance("SHA-256").digest(archive).toHexString()
        val sums = "$digest  ${EngineStore.ENGINE}\n".encodeToByteArray()
        File(directory, EngineStore.ENGINE).writeBytes(archive)
        File(directory, EngineStore.SUMS).writeBytes(sums)
        File(directory, EngineStore.SIGNATURE).writeBytes(sign(sums, keys.private))
        return directory
    }

    /** A version 4 detached binary signature with SHA-512, framed as OpenPGP. */
    private fun sign(data: ByteArray, key: PrivateKey): ByteArray {
        val signed = byteArrayOf(4, 0, 1, 10, 0, 0)
        val signature = Signature.getInstance("SHA512withRSA").run {
            initSign(key)
            update(data)
            update(signed)
            update(byteArrayOf(4, -1))
            update(ByteBuffer.allocate(4).putInt(signed.size).array())
            sign()
        }
        val value = BigInteger(1, signature)
        val bytes = value.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
        val bits = value.bitLength()
        val body = signed + byteArrayOf(0, 0, 0, 0, (bits shr 8).toByte(), bits.toByte()) + bytes
        return byteArrayOf(0x89.toByte(), (body.size shr 8).toByte(), body.size.toByte()) + body
    }

    private companion object {
        const val BUNDLED = "2026.11.23"
    }
}
