package me.ditom.downwind.engine

import java.io.File
import java.io.IOException

internal sealed interface InstallOutcome {
    data class Installed(val engine: InstalledEngine) : InstallOutcome
    data class Rejected(val reason: EngineRejection) : InstallOutcome
    data object Cancelled : InstallOutcome
    data object DownloadFailed : InstallOutcome
    data object Incompatible : InstallOutcome
    data object ActivationFailed : InstallOutcome
}

/**
 * Download, authenticate, check, then switch the pointer. Every other way out leaves the active
 * engine untouched and removes the staged files.
 */
internal fun EngineStore.install(
    version: String,
    cancelled: () -> Boolean,
    download: (File) -> Unit,
    compatible: (engine: File) -> Boolean,
): InstallOutcome {
    var staging: File? = null
    try {
        val directory = newStaging().also { staging = it }
        download(directory)
        if (cancelled()) return InstallOutcome.Cancelled
        inspect(directory, version)?.let { return InstallOutcome.Rejected(it) }
        val passed = compatible(File(directory, EngineStore.ENGINE))
        // A cancelled check reports failure, so cancellation is decided first.
        if (cancelled()) return InstallOutcome.Cancelled
        if (!passed) return InstallOutcome.Incompatible
        val engine = activate(directory, version) ?: return InstallOutcome.ActivationFailed
        return InstallOutcome.Installed(engine)
    } catch (_: IOException) {
        return if (cancelled()) InstallOutcome.Cancelled else InstallOutcome.DownloadFailed
    } finally {
        staging?.deleteRecursively()
    }
}
