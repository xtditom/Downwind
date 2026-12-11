package me.ditom.downwind

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel

internal enum class Destination(val label: String, val title: String, val icon: Int) {
    HOME("Home", "Downwind", R.drawable.ic_home),
    QUEUE("Queue", "Queue", R.drawable.ic_download),
    HISTORY("History", "History", R.drawable.ic_history),
    SETTINGS("Settings", "Settings", R.drawable.ic_settings),
}

internal class ShellViewModel(private val saved: SavedStateHandle) : ViewModel() {
    var destination by mutableStateOf(
        Destination.entries.firstOrNull { it.name == saved.get<String>(KEY) } ?: Destination.HOME,
    )
        private set

    fun open(next: Destination) {
        destination = next
        saved[KEY] = next.name
    }

    private companion object {
        const val KEY = "destination"
    }
}
