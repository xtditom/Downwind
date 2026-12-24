package me.ditom.downwind

import android.app.Application
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import me.ditom.downwind.R
import me.ditom.downwind.background.Downloads
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.engine.InstalledEngine
import me.ditom.downwind.engine.UpdateCheck
import me.ditom.downwind.engine.UpdateInstall
import me.ditom.downwind.engine.YouTubeEngine
import me.ditom.downwind.presentation.CheckOutcome
import me.ditom.downwind.presentation.NetworkSnapshot
import me.ditom.downwind.presentation.automaticCheckDue
import me.ditom.downwind.presentation.UpdateCheckRecord

/**
 * Engine versions, update and rollback, shared by Settings and the Status Center. Creating it starts nothing:
 * the engine files are read only when [refresh] is called.
 */
internal class EngineViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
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
    /** True only while an update check is running; reading the engine version is not an update check. */
    val updateChecking get() = checkingUpdate
    private var reading by mutableStateOf(false)
    private var checkingUpdate by mutableStateOf(false)

    init {
        stopObserving = downloads.observe { queue = it }
    }

    /**
     * A lookup can fall back to an earlier engine, so this is read again each time the app is shown. It reads local
     * files only. Only the first read counts as "checking", so a later read never makes the status indicator flicker.
     */
    fun refresh() {
        if (installedEngine == null) reading = true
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
        // The result is shown by the Download Engine page itself (its status line), so no separate message is kept.
        busy = true
        message = null
        checkingUpdate = true
        checks.attemptedAtMillis = System.currentTimeMillis()
        engine.checkForUpdate { outcome ->
            onMain {
                busy = false
                checkingUpdate = false
                found(outcome)
            }
        }
    }

    /**
     * The check made on opening the app, where the user chose that; see [automaticCheckDue]. It installs nothing and
     * shows no progress, and a failure changes nothing on screen.
     */
    fun checkOnOpen(choice: UpdateCheckChoice, network: NetworkSnapshot) {
        val now = System.currentTimeMillis()
        val engineBusy = busy || queue.changingEngine
        if (!automaticCheckDue(choice, network, engineBusy, checks.attemptedAtMillis, now)) return
        checks.attemptedAtMillis = now
        engine.checkForUpdateAside { outcome ->
            // Anything the user started meanwhile has the newer word.
            onMain { if (!busy && outcome != UpdateCheck.Failed) found(outcome) }
        }
    }

    private fun found(outcome: UpdateCheck) {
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
    }

    fun installUpdate() {
        val version = availableUpdate ?: return
        if (busy || !beginChange()) return
        start(app.getString(R.string.engine_installing, version))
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
                        app.getString(R.string.engine_updated, outcome.engine.version)
                    }
                    is UpdateInstall.Failed -> outcome.message
                }
            }
        }
    }

    fun cancelUpdate() {
        val running = installation ?: return
        cancellable = false
        message = app.getString(R.string.engine_cancelling)
        running.cancel()
    }

    fun rollback() {
        if (busy || !beginChange()) return
        start(app.getString(R.string.engine_restoring))
        engine.rollbackEngine { restored ->
            endChange()
            onMain {
                busy = false
                installedEngine = restored
                availableUpdate = null
                remember(null)
                message = app.getString(R.string.engine_using, restored.version)
            }
        }
    }

    private fun remember(record: UpdateCheckRecord?) {
        lastCheck = record
        checks.write(record)
    }

    private fun beginChange(): Boolean {
        if (!downloads.beginEngineChange()) {
            message = app.getString(
                if (downloads.state.installingUpdate) R.string.engine_wait_app_update else R.string.engine_wait_download,
            )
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
