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
 * Repeats the compatibility check of a downloaded engine when [runtime] differs from the one it passed
 * on, and returns the engine to use. Only strong evidence replaces it: two failures, then a pass by the
 * engine that would take its place, on the same runtime. A runtime that fails both changes nothing.
 */
internal fun EngineStore.recheck(
    runtime: String,
    cancelled: () -> Boolean,
    compatible: (InstalledEngine) -> Boolean,
): InstalledEngine {
    val current = active()
    if (current.bundled || checkedRuntime(current) == runtime) return current
    fun passes(engine: InstalledEngine) = !cancelled() && compatible(engine)
    if (passes(current) || passes(current)) {
        markChecked(current, runtime)
    } else if (passes(previous()) && !cancelled()) {
        return rollback().also { markChecked(it, runtime) }
    }
    return current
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
