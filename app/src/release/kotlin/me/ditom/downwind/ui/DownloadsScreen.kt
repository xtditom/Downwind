package me.ditom.downwind.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.ditom.downwind.LibraryViewModel
import me.ditom.downwind.R
import me.ditom.downwind.presentation.DownloadsTab
import me.ditom.downwind.presentation.defaultTab

/** Queue and History under two tabs. The tab is chosen on entry and then stays where the user puts it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadsScreen(
    activity: ComponentActivity,
    model: LibraryViewModel,
    tab: DownloadsTab?,
    onTab: (DownloadsTab) -> Unit,
    onHome: () -> Unit,
) {
    // Waits for the queue to load, so a cold start does not open History over a queue it has not read.
    LaunchedEffect(tab, model.queue.ready) {
        if (tab == null && model.queue.ready) onTab(defaultTab(model.queue))
    }
    val shown = tab ?: DownloadsTab.QUEUE
    val tabs = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = shown.ordinal) {
            DownloadsTab.entries.forEach { item ->
                Tab(
                    selected = shown == item,
                    onClick = { onTab(item) },
                    text = {
                        Text(stringResource(if (item == DownloadsTab.QUEUE) R.string.tab_queue else R.string.tab_history))
                    },
                )
            }
        }
        tabs.SaveableStateProvider(shown.name) {
            when (shown) {
                DownloadsTab.QUEUE -> QueueScreen(model, onHome)
                DownloadsTab.HISTORY -> HistoryScreen(activity, model)
            }
        }
    }
}
