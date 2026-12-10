package me.ditom.downwind

import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import me.ditom.downwind.engine.EngineRejection
import me.ditom.downwind.engine.EngineStore
import me.ditom.downwind.engine.EngineVersion
import me.ditom.downwind.engine.ReleaseSignature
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
        val armored = File("src/internal/assets/yt-dlp-release-key.asc").readText()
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
    fun anAbandonedDownloadLeavesTheActiveEngineAlone() {
        store.activate(release("2026.12.06"), "2026.12.06")
        val abandoned = store.newStaging().also { File(it, EngineStore.ENGINE).writeText("partial") }
        assertEquals("2026.12.06", store.active().version)
        store.newStaging()
        assertFalse(abandoned.exists())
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
