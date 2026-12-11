package me.ditom.downwind

import android.app.Application
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import me.ditom.downwind.background.Downloads
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.engine.InstalledEngine
import me.ditom.downwind.engine.UpdateCheck
import me.ditom.downwind.engine.UpdateInstall
import me.ditom.downwind.engine.YouTubeEngine
import me.ditom.downwind.presentation.CheckOutcome
import me.ditom.downwind.presentation.UpdateCheckRecord

/**
 * Engine versions, update and rollback, shared by Settings and the Status Center. Creating it starts nothing:
 * the engine files are read only when [refresh] is called.
 */
internal class EngineViewModel(application: Application) : AndroidViewModel(application) {
    private val engine = YouTubeEngine.get(application)
    private val downloads = Downloads.manager(application)
    private val runner = Downloads.runner(application)
    private val checks = UpdateCheckStore(application)
    private val main = Handler(Looper.getMainLooper())
    private var closed = false
    private var installation: CancellationSignal? = null
    private val stopObserving: () -> Unit

    var queue by mutableStateOf(QueueState())
        private set
    var installedEngine by mutableStateOf<InstalledEngine?>(null)
        private set
    var bundledVersion by mutableStateOf<String?>(null)
        private set
    var availableUpdate by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    /** True while an update is downloading and can still be cancelled. */
    var cancellable by mutableStateOf(false)
        private set
    var lastCheck by mutableStateOf(checks.read())
        private set
    /** True while the engine version is being read or an update check is running. */
    val checking get() = reading || checkingUpdate
    private var reading by mutableStateOf(false)
    private var checkingUpdate by mutableStateOf(false)

    init {
        stopObserving = downloads.observe { queue = it }
    }

    /** A lookup can fall back to an earlier engine, so this is read again each time it is shown. */
    fun refresh() {
        reading = true
        engine.engineStatus { active, bundled ->
            onMain {
                reading = false
                installedEngine = active
                bundledVersion = bundled
            }
        }
    }

    fun checkForUpdate() {
        if (busy) return
        start("Checking for an engine update…")
        checkingUpdate = true
        engine.checkForUpdate { outcome ->
            onMain {
                busy = false
                checkingUpdate = false
                availableUpdate = (outcome as? UpdateCheck.Available)?.version
                remember(
                    UpdateCheckRecord(
                        System.currentTimeMillis(),
                        when (outcome) {
                            is UpdateCheck.Available -> CheckOutcome.NEWER_AVAILABLE
                            UpdateCheck.UpToDate -> CheckOutcome.NO_NEWER
                            UpdateCheck.Failed -> CheckOutcome.FAILED
                        },
                        availableUpdate,
                    ),
                )
                message = when (outcome) {
                    is UpdateCheck.Available -> "yt-dlp ${outcome.version} is available."
                    UpdateCheck.UpToDate -> "No newer engine version was found."
                    UpdateCheck.Failed -> "Could not check for updates. Check your connection and try again."
                }
            }
        }
    }

    fun installUpdate() {
        val version = availableUpdate ?: return
        if (busy || !beginChange()) return
        start("Downloading and checking yt-dlp $version…")
        val cancellation = CancellationSignal()
        installation = cancellation
        cancellable = true
        engine.installUpdate(version, cancellation) { outcome ->
            endChange()
            onMain {
                installation = null
                cancellable = false
                busy = false
                message = when (outcome) {
                    is UpdateInstall.Installed -> {
                        installedEngine = outcome.engine
                        availableUpdate = null
                        // What the last check found was about the engine this one replaced.
                        remember(null)
                        "Updated to yt-dlp ${outcome.engine.version}."
                    }
                    is UpdateInstall.Failed -> outcome.message
                }
            }
        }
    }

    fun cancelUpdate() {
        val running = installation ?: return
        cancellable = false
        message = "Cancelling…"
        running.cancel()
    }

    fun rollback() {
        if (busy || !beginChange()) return
        start("Restoring the earlier engine…")
        engine.rollbackEngine { restored ->
            endChange()
            onMain {
                busy = false
                installedEngine = restored
                availableUpdate = null
                remember(null)
                message = "Using yt-dlp ${restored.version}."
            }
        }
    }

    private fun remember(record: UpdateCheckRecord?) {
        lastCheck = record
        checks.write(record)
    }

    private fun beginChange(): Boolean {
        if (!downloads.beginEngineChange()) {
            message = "Wait for the running download, or pause it, before changing the engine."
            return false
        }
        // A listing belongs to the engine that produced it.
        runner.forgetListings()
        return true
    }

    /** Runs even when this screen has closed, so the queue is never left held. */
    private fun endChange() {
        main.post { downloads.endEngineChange() }
    }

    private fun start(status: String) {
        busy = true
        message = status
    }

    private fun onMain(action: () -> Unit) {
        main.post { if (!closed) action() }
    }

    override fun onCleared() {
        closed = true
        stopObserving()
        installation?.cancel()
    }
}
