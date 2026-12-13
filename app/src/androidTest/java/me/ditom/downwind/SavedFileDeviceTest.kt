package me.ditom.downwind

import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.MessageDigest
import java.util.UUID
import me.ditom.downwind.storage.FileState
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.storage.MediaStoreSavedFiles
import me.ditom.downwind.storage.Removal
import me.ditom.downwind.storage.SavedFile
import me.ditom.downwind.storage.removeSavedFile
import me.ditom.downwind.storage.savedFileState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The saved-file rules against the real MediaStore, with changes made by the shell as another app would make them. It
 * needs no engine and no network, and removes only the uniquely named fixtures it creates.
 */
@RunWith(AndroidJUnit4::class)
class SavedFileDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val resolver = instrumentation.targetContext.contentResolver
    private val files = MediaStoreSavedFiles(resolver)
    private val tag = "Downwind-fixture-" + UUID.randomUUID().toString().take(8)
    private val folder = "/sdcard/Download/Downwind"
    private val elsewhere = "/sdcard/Download/$tag"
    private val outside = "/sdcard/Movies/$tag"
    private val rows = mutableListOf<Uri>()
    private val paths = mutableSetOf<String>()

    @After
    fun removeFixtures() {
        rows.forEach { runCatching { resolver.delete(it, null, null) } }
        paths.forEach { shell("rm -f $it") }
        shell("rmdir $elsewhere $outside")
    }

    /** No shell syntax is interpreted: one program and its arguments. */
    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes().decodeToString() }

    private fun path(directory: String, name: String) = "$directory/$tag-$name.mp4".also { paths += it }

    private fun published(name: String, bytes: Int = 1000): SavedFile {
        path(folder, name)
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$tag-$name.mp4")
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, MediaPublisher.DESTINATION)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }))
        rows += uri
        checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(ByteArray(bytes) { 7 }) }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        val sha256 = MessageDigest.getInstance("SHA-256").digest(ByteArray(bytes) { 7 }).joinToString("") { "%02x".format(it) }
        return SavedFile(uri.toString(), "$tag-$name.mp4", MediaPublisher.DESTINATION, bytes.toLong(), sha256)
    }

    private fun move(from: String, to: String) = shell("mv -f $from $to")

    private fun size(path: String) = shell("stat -c %s $path").trim()

    private fun assertState(expected: FileState, saved: SavedFile) = assertEquals(expected, savedFileState(files, saved))

    @Test
    fun anUntouchedFileIsAvailableAndDeletedByItsIdentity() {
        val saved = published("plain")
        assertState(FileState.AVAILABLE, saved)
        assertEquals(Removal.Removed, removeSavedFile(files, saved))
        assertState(FileState.UNAVAILABLE, saved)
        assertEquals(Removal.NotVisible, removeSavedFile(files, saved))
    }

    @Test
    fun aReplacementWithTheSameNameAndSizeIsToldApartByItsContent() {
        val saved = published("h")
        published("donor", 999)
        val replacement = path(folder, "donor")
        shell("truncate -s 1000 $replacement")
        move(replacement, path(folder, "h"))
        // Identity, name, folder and size are all as saved; only the content is not. The list does not read content.
        assertState(FileState.AVAILABLE, saved)
        assertEquals(Removal.NotSavedFile, removeSavedFile(files, saved))
        assertEquals("1000", size(path(folder, "h")))
    }

    @Test
    fun aFileOfAnEntryWithoutAFingerprintIsLeftAlone() {
        val saved = published("i")
        assertEquals(Removal.NoFingerprint, removeSavedFile(files, saved.copy(sha256 = null)))
        assertEquals("1000", size(path(folder, "i")))
    }

    @Test
    fun readingAndDeletingAFreshlySavedFileIsNeverSpuriouslyRefused() {
        repeat(40) { n ->
            val saved = published("s$n", 250_000)
            assertEquals("read $n", saved.sha256, files.sha256(saved.uri))
            assertEquals("delete $n", Removal.Removed, removeSavedFile(files, saved))
        }
    }

    @Test
    fun aLargeFileIsReadWhole() {
        val saved = published("j", 5_000_000)
        assertEquals(saved.sha256, files.sha256(saved.uri))
        assertEquals(Removal.Removed, removeSavedFile(files, saved))
    }

    @Test
    fun aRenamedOrMovedFileIsChangedAndKeptAndComesBackWhenReturned() {
        val saved = published("a")
        val original = path(folder, "a")
        shell("mkdir -p $elsewhere $outside")
        var at = original
        for (next in listOf(path(folder, "a-renamed"), path(elsewhere, "a"), path(outside, "a"))) {
            move(at, next)
            at = next
            assertState(FileState.CHANGED, saved)
            assertEquals(Removal.NotSavedFile, removeSavedFile(files, saved))
            assertEquals("1000", size(at))
        }
        move(at, original)
        assertState(FileState.AVAILABLE, saved)
    }

    @Test
    fun aFileDeletedByAnotherAppIsUnavailable() {
        val saved = published("b")
        shell("rm ${path(folder, "b")}")
        assertState(FileState.UNAVAILABLE, saved)
        assertEquals(Removal.NotVisible, removeSavedFile(files, saved))
    }

    @Test
    fun aFileWrittenOverIsChangedAndNeverDeleted() {
        val saved = published("c")
        published("donor", 2500)
        shell("cp ${path(folder, "donor")} ${path(folder, "c")}")
        assertState(FileState.CHANGED, saved)
        assertEquals(Removal.NotSavedFile, removeSavedFile(files, saved))
        assertEquals("2500", size(path(folder, "c")))
    }

    @Test
    fun anotherFileMovedOntoTheSavedNameIsNeverDeleted() {
        val saved = published("e")
        published("donor", 2500)
        move(path(folder, "donor"), path(folder, "e"))
        assertState(FileState.CHANGED, saved)
        assertEquals(Removal.NotSavedFile, removeSavedFile(files, saved))
        assertEquals("2500", size(path(folder, "e")))
    }

    @Test
    fun aReplacementCreatedByAnotherAppIsNotTheSavedFile() {
        val saved = published("d")
        published("donor", 2500)
        shell("rm ${path(folder, "d")}")
        shell("cp ${path(folder, "donor")} ${path(folder, "d")}")
        assertState(FileState.UNAVAILABLE, saved)
        assertEquals(Removal.NotVisible, removeSavedFile(files, saved))
        assertEquals("2500", size(path(folder, "d")))
    }

    @Test
    fun aCopyWithTheSameNameElsewhereIsLeftAlone() {
        val saved = published("g")
        shell("mkdir -p $elsewhere")
        shell("cp ${path(folder, "g")} ${path(elsewhere, "g")}")
        assertState(FileState.AVAILABLE, saved)
        assertEquals(Removal.Removed, removeSavedFile(files, saved))
        assertEquals("1000", size(path(elsewhere, "g")))
    }

    @Test
    fun aFileInTheBinIsUnavailableUntilRestored() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        val saved = published("f")
        val uri = Uri.parse(saved.uri)
        fun trash(value: Int) = resolver.update(uri, ContentValues().apply { put("is_trashed", value) }, null, null)
        trash(1)
        assertState(FileState.UNAVAILABLE, saved)
        trash(0)
        assertState(FileState.AVAILABLE, saved)
    }
}
