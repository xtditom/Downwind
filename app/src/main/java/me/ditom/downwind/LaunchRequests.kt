package me.ditom.downwind

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

/**
 * Intents the screens have not acted on yet. Each one is offered once and taken once, so recreating the
 * activity does not repeat it. Acting on one only ever changes what is shown.
 */
class LaunchRequests : ViewModel() {
    var pending by mutableStateOf<Intent?>(null)
        private set

    fun offer(intent: Intent) {
        pending = intent
    }

    fun take(): Intent? = pending.also { pending = null }

    companion object {
        /** Actions of the explicit intents that notifications send to [MainActivity]. */
        const val SHOW_QUEUE = "me.ditom.downwind.action.SHOW_QUEUE"
        const val SHOW_HISTORY = "me.ditom.downwind.action.SHOW_HISTORY"
    }
}
