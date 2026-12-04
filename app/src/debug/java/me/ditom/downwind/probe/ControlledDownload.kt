package me.ditom.downwind.probe

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.net.URI
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import me.ditom.downwind.download.DownloadCoordinator
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.transfer.TransferException
import me.ditom.downwind.transfer.TransferFailure
import me.ditom.downwind.transfer.TransferRequest

internal object ControlledDownload {
    const val FILE_NAME = "flower.mp4"
    private const val TAG = "DownwindDownload"
    private val reference = URI("https", "developer.mozilla.org", "/shared-assets/videos/$FILE_NAME", null)
    private val request = TransferRequest(reference.toASCIIString(), 1_128_375, 30_000)
    private var coordinator: DownloadCoordinator? = null

    private fun marker(context: Context) = File(context.noBackupFilesDir, "controlled-download-1.2D.4.used")

    fun used(context: Context) = marker(context).exists()

    @Synchronized
    private fun coordinator(context: Context): DownloadCoordinator = coordinator
        ?: PythonProbe.downloadCoordinator(MediaPublisher(context.contentResolver)).also { coordinator = it }

    fun start(context: Context, onUpdate: (DownloadUpdate) -> Unit, onResult: (DownloadResult) -> Unit) =
        with(context.applicationContext) {
            val start = SystemClock.elapsedRealtime()
            val stager = PythonProbe.controlledDownload(this, request) {
                try {
                    Files.createFile(marker(this).toPath())
                } catch (_: FileAlreadyExistsException) {
                    throw TransferException(TransferFailure.POLICY_DENIED)
                }
            }
            var stage: DownloadStage? = null
            var firstProgressAt = -1L
            var transferEvents = 0
            var bytes = 0L
            coordinator(this).start(FILE_NAME, stager, { update ->
                val elapsed = SystemClock.elapsedRealtime() - start
                if (stage != update.stage) {
                    stage = update.stage
                    Log.i(TAG, "Controlled stage=$stage elapsed_ms=$elapsed")
                }
                if (update.stage == DownloadStage.TRANSFERRING) {
                    update.progress?.let { progress ->
                        if (firstProgressAt < 0) firstProgressAt = elapsed
                        transferEvents++
                        bytes = progress.downloadedBytes
                    }
                }
                onUpdate(update)
            }, { result ->
                val elapsed = SystemClock.elapsedRealtime() - start
                Log.i(TAG, "Controlled done elapsed_ms=$elapsed first_progress_ms=$firstProgressAt " +
                    "progress_events=$transferEvents transferred=$bytes result=$result")
                onResult(result)
            })
        }
}
