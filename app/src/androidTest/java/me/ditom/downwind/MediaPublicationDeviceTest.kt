package me.ditom.downwind

import android.net.Uri
import android.os.CancellationSignal
import android.provider.MediaStore.MediaColumns.DISPLAY_NAME
import android.provider.MediaStore.MediaColumns.IS_PENDING
import android.provider.MediaStore.MediaColumns.MIME_TYPE
import android.provider.MediaStore.MediaColumns.RELATIVE_PATH
import android.provider.MediaStore.MediaColumns.SIZE
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.FileNotFoundException
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import me.ditom.downwind.probe.OfflineTransferCase
import me.ditom.downwind.probe.PythonProbe
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.storage.PublicationResult
import me.ditom.downwind.transfer.TransferJob
import me.ditom.downwind.transfer.TransferRequest
import me.ditom.downwind.transfer.TransferResult
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MediaPublicationDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver

    @Test
    fun publicationDuplicatesCancellationAndRecovery(): Unit = ActivityScenario.launch(MainActivity::class.java).use {
        val owned = mutableSetOf<Uri>()
        val name = "Downwind-Check-${UUID.randomUUID()}.mp4"
        val publisher = MediaPublisher(resolver) { uri ->
            owned += uri
            openOutput(uri)
        }
        try {
            val (original, duplicate, sourceDigest) = stage().use { staged ->
                val digest = staged.file.inputStream().use(::digest)
                assertEquals(PublicationResult.Failure(PublicationFailure.INVALID_NAME), publisher.publish(staged, "../$name"))
                assertEquals(PublicationResult.Failure(PublicationFailure.CANCELLED),
                    publisher.publish(staged, name, CancellationSignal().apply { cancel() }))
                assertTrue(owned.isEmpty())

                val first = published(publisher.publish(staged, name))
                val second = published(publisher.publish(staged, name))
                verify(first, digest)
                verify(second, digest)
                assertEquals(name, first.displayName)
                assertNotEquals(first.uri, second.uri)
                assertNotEquals(first.displayName, second.displayName)
                Log.i(TAG, "Duplicate preserved ${first.displayName}; provider assigned ${second.displayName}")

                val signal = CancellationSignal()
                var partial = 0L
                val cancelled = publisher.publish(staged, name, signal) { bytes ->
                    partial = bytes
                    val uri = owned.last()
                    assertEquals(1, pending(uri))
                    assertFalse(exists(uri, "$IS_PENDING = 0"))
                    signal.cancel()
                }
                assertFailure(cancelled, PublicationFailure.CANCELLED, owned.last())
                assertTrue(partial in 1 until staged.media.bytes)
                assertOwnedSource(staged, digest)
                Log.i(TAG, "Cancellation removed pending row after $partial bytes; source retained")

                var written = 0
                val interrupted = faultPublisher(owned) { output ->
                    object : FilterOutputStream(output) {
                        override fun write(buffer: ByteArray, offset: Int, count: Int) {
                            if (written > 0) throw IOException("Simulated write failure")
                            out.write(buffer, offset, count)
                            written += count
                        }
                    }
                }.publish(staged, name)
                assertFailure(interrupted, PublicationFailure.COPY_FAILED, owned.last())
                assertTrue(written.toLong() in 1 until staged.media.bytes)
                assertOwnedSource(staged, digest)
                Log.i(TAG, "Simulated write failure removed pending row after $written bytes; source retained")

                val unavailable = MediaPublisher(resolver) { uri ->
                    owned += uri
                    throw FileNotFoundException("Simulated destination open failure")
                }.publish(staged, name)
                assertFailure(unavailable, PublicationFailure.COPY_FAILED, owned.last())
                assertOwnedSource(staged, digest)
                Log.i(TAG, "Simulated destination open failure removed pending row; source retained")

                val corrupted = faultPublisher(owned) { output ->
                    object : FilterOutputStream(output) {
                        override fun write(buffer: ByteArray, offset: Int, count: Int) {
                            val changed = buffer.copyOfRange(offset, offset + count)
                            changed[0] = (changed[0].toInt() xor 1).toByte()
                            out.write(changed)
                        }
                    }
                }.publish(staged, name)
                assertFailure(corrupted, PublicationFailure.VERIFICATION_FAILED, owned.last())
                assertOwnedSource(staged, digest)
                Log.i(TAG, "Same-length digest mismatch removed pending row; source retained")

                val afterCommit = CancellationSignal()
                val recovered = published(publisher.publish(staged, name, afterCommit))
                afterCommit.cancel()
                verify(recovered, digest)
                Log.i(TAG, "Recovery published a readable file; cancellation after commit preserved it")
                Triple(first, second, digest)
            }
            verify(original, sourceDigest)
            verify(duplicate, sourceDigest)
            Log.i(TAG, "Published originals remained readable after private staging cleanup")
        } finally {
            removeTestRows(owned)
        }
    }

    @Test
    fun leaveOneDemonstrationFile() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("downwindLeaveDemo") == "true")
        ActivityScenario.launch(MainActivity::class.java).use {
            val owned = mutableSetOf<Uri>()
            val publisher = MediaPublisher(resolver) { uri ->
                owned += uri
                openOutput(uri)
            }
            try {
                val (result, sourceDigest) = stage().use { staged ->
                    val digest = staged.file.inputStream().use(::digest)
                    published(publisher.publish(staged, "Downwind-Test.mp4")) to digest
                }
                assertEquals("Downwind-Test.mp4", result.displayName)
                verify(result, sourceDigest)
                assertEquals(setOf(result.uri), owned)
                Log.i(TAG, "Demo PASS uri=${result.uri} name=${result.displayName} mime=${result.mimeType} " +
                    "bytes=${result.bytes} sha256=$sourceDigest pending=${pending(result.uri)} path=${MediaPublisher.DESTINATION}")
                owned.remove(result.uri)
            } finally {
                removeTestRows(owned)
            }
        }
    }

    private fun stage(): TransferResult.Staged {
        val done = CountDownLatch(1)
        val job = TransferJob()
        var result: TransferResult? = null
        val request = TransferRequest("https://transfer.invalid/fixture.mp4", 32_768, 15_000)
        PythonProbe.runOfflineTransfer(context, request, OfflineTransferCase.VALID, job, {}) {
            result = it
            done.countDown()
        }
        if (!done.await(20, TimeUnit.SECONDS)) {
            job.cancel()
            throw AssertionError("Fixture staging timed out")
        }
        assertTrue("Fixture staging gave $result", result is TransferResult.Staged)
        return result as TransferResult.Staged
    }

    private fun assertFailure(result: PublicationResult, expected: PublicationFailure, uri: Uri) {
        assertEquals(PublicationResult.Failure(expected), result)
        assertFalse(exists(uri))
    }

    private fun assertOwnedSource(staged: TransferResult.Staged, expectedDigest: String) {
        assertEquals(expectedDigest, staged.file.inputStream().use(::digest))
    }

    private fun faultPublisher(owned: MutableSet<Uri>, wrap: (OutputStream) -> OutputStream) = MediaPublisher(resolver) { uri ->
        owned += uri
        wrap(openOutput(uri))
    }

    private fun openOutput(uri: Uri) = checkNotNull(resolver.openOutputStream(uri, "wt"))

    private fun published(result: PublicationResult): PublicationResult.Published {
        assertTrue("Expected published result, got $result", result is PublicationResult.Published)
        return result as PublicationResult.Published
    }

    private fun verify(result: PublicationResult.Published, expectedDigest: String) {
        assertEquals("video/mp4", result.mimeType)
        assertEquals(15_063L, result.bytes)
        checkNotNull(resolver.query(result.uri, arrayOf(DISPLAY_NAME, MIME_TYPE, RELATIVE_PATH, IS_PENDING, SIZE), null, null, null)).use {
            assertTrue(it.moveToFirst())
            assertEquals(result.displayName, it.getString(0))
            assertEquals(result.mimeType, it.getString(1))
            assertEquals(MediaPublisher.DESTINATION, it.getString(2))
            assertEquals(0, it.getInt(3))
            assertEquals(result.bytes, it.getLong(4))
        }
        assertEquals(expectedDigest, checkNotNull(resolver.openInputStream(result.uri)).use(::digest))
    }

    private fun pending(uri: Uri): Int = checkNotNull(resolver.query(uri, arrayOf(IS_PENDING), null, null, null)).use {
        assertTrue(it.moveToFirst())
        it.getInt(0)
    }

    private fun exists(uri: Uri, where: String? = null): Boolean =
        checkNotNull(resolver.query(uri, arrayOf(IS_PENDING), where, null, null)).use { it.moveToFirst() }

    private fun removeTestRows(owned: Set<Uri>) {
        owned.forEach { uri ->
            if (exists(uri)) resolver.delete(uri, null, null)
        }
        assertTrue("A test MediaStore row was retained", owned.none { exists(it) })
    }

    private fun digest(input: InputStream): String {
        val checksum = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            checksum.update(buffer, 0, count)
        }
        return checksum.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object { const val TAG = "DownwindPublicationTest" }
}
