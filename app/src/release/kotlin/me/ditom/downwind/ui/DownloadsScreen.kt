package me.ditom.downwind.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.ditom.downwind.DownloadsTabChoice
import me.ditom.downwind.LibraryViewModel
import me.ditom.downwind.R
import me.ditom.downwind.download.HistoryEntry
import me.ditom.downwind.presentation.DownloadsTab
import me.ditom.downwind.presentation.defaultTab
import me.ditom.downwind.ui.components.SegmentedControl
import me.ditom.downwind.ui.theme.Downwind

/** Queue and History under two tabs. The tab is chosen on entry and then stays where the user puts it. */
@Composable
internal fun DownloadsScreen(
    activity: ComponentActivity,
    model: LibraryViewModel,
    tab: DownloadsTab?,
    onTab: (DownloadsTab) -> Unit,
    onHome: () -> Unit,
    onRedownload: (HistoryEntry) -> Unit,
    opensOn: DownloadsTabChoice,
) {
    // Waits for the queue to load, so a cold start does not open History over a queue it has not read.
    LaunchedEffect(tab, model.queue.ready) {
        if (tab == null && model.queue.ready) onTab(defaultTab(model.queue, opensOn))
    }
    val shown = tab ?: if (opensOn == DownloadsTabChoice.HISTORY) DownloadsTab.HISTORY else DownloadsTab.QUEUE
    val tabs = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        SegmentedControl(
            DownloadsTab.entries, shown,
            label = { stringResource(if (it == DownloadsTab.QUEUE) R.string.tab_queue else R.string.tab_history) },
            onSelect = onTab,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Downwind.spacing.l, vertical = Downwind.spacing.s),
        )
        tabs.SaveableStateProvider(shown.name) {
            when (shown) {
                DownloadsTab.QUEUE -> QueueScreen(model, onHome)
                DownloadsTab.HISTORY -> HistoryScreen(activity, model, onRedownload)
            }
        }
    }
}
