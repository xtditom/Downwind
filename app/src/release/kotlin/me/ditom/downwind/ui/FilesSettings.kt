package me.ditom.downwind.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.LibraryViewModel
import me.ditom.downwind.R
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.thumbnails.Thumbnails
import me.ditom.downwind.ui.components.RowAction

/**
 * Files &amp; History: where downloads go, how deleting one starts, the picture cache, what stopped downloads still hold and clearing History.
 * Nothing here deletes a saved file or a queue entry.
 */
@Composable
internal fun FilesSettings(preferences: AppPreferences, library: LibraryViewModel, onOpenQueue: () -> Unit) {
    val context = LocalContext.current
    val thumbnails = remember(context) { Thumbnails.get(context) }
    val scope = rememberCoroutineScope()
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(thumbnails) { cacheBytes = withContext(Dispatchers.IO) { thumbnails.cacheBytes() } }

    val queue = library.queue
    val unfinished = queue.items.filter { it.keptBytes > 0 && it.record.id != queue.active?.id }
    val entries = queue.history.size

    SettingsPage(stringResource(R.string.settings_files)) {
        SettingsGroup(stringResource(R.string.files_group_saved)) {
            InfoPanel {
                DetailRow(stringResource(R.string.files_location), MediaPublisher.FOLDER)
                Hint(profileText(R.string.files_location_hint_simple, R.string.files_location_hint))
            }
        }

        SettingsGroup(stringResource(R.string.files_group_delete)) {
            OptionRows(
                listOf(false, true), preferences.keepOnDelete,
                label = { stringResource(if (it) R.string.files_delete_keep else R.string.files_delete_remove) },
                onSelect = { preferences.keepOnDelete = it },
                detail = {
                    stringResource(if (it) R.string.files_delete_keep_hint else R.string.files_delete_remove_hint)
                },
            )
            Hint(profileText(R.string.files_delete_hint_simple, R.string.files_delete_hint))
        }

        SettingsGroup(stringResource(R.string.files_group_pictures)) {
            InfoPanel {
                DetailRow(
                    stringResource(R.string.files_pictures_size),
                    cacheBytes?.let { fileSize(it) } ?: stringResource(R.string.files_pictures_reading),
                )
                Hint(profileText(R.string.files_pictures_hint_simple, R.string.files_pictures_hint))
                val label = stringResource(R.string.files_pictures_clear)
                RowAction(label, label, {
                    clearing = true
                    scope.launch {
                        // Finished even if the page is left, so the cache is never half cleared.
                        cacheBytes = withContext(NonCancellable + Dispatchers.IO) {
                            thumbnails.clear()
                            thumbnails.cacheBytes()
                        }
                        clearing = false
                    }
                }, enabled = !clearing && (cacheBytes ?: 0) > 0)
            }
        }

        SettingsGroup(stringResource(R.string.files_group_unfinished)) {
            InfoPanel {
                val kept = fileSize(unfinished.sumOf { it.keptBytes })
                DetailRow(
                    stringResource(R.string.files_unfinished_kept),
                    if (unfinished.isEmpty()) stringResource(R.string.files_unfinished_none)
                    else pluralStringResource(R.plurals.files_unfinished_count, unfinished.size, unfinished.size, kept),
                )
                Hint(profileText(R.string.files_unfinished_hint_simple, R.string.files_unfinished_hint))
                val label = stringResource(R.string.files_open_queue)
                RowAction(label, label, onOpenQueue)
            }
        }

        SettingsGroup(stringResource(R.string.files_group_history)) {
            InfoPanel {
                DetailRow(
                    stringResource(R.string.files_history_entries),
                    pluralStringResource(R.plurals.files_history_count, entries, entries),
                )
                Hint(stringResource(R.string.files_history_hint))
                val label = stringResource(R.string.files_history_clear)
                RowAction(label, label, { confirm = true }, enabled = queue.ready && entries > 0, destructive = true)
            }
        }
    }

    if (confirm && entries > 0) ConfirmDialog(
        title = stringResource(R.string.files_history_clear_title),
        text = pluralStringResource(R.plurals.files_history_clear_text, entries, entries),
        confirm = stringResource(R.string.files_history_clear),
        onConfirm = {
            confirm = false
            library.clearHistory()
        },
        onDismiss = { confirm = false },
        dismiss = stringResource(R.string.custom_cancel),
        destructive = true,
    )
}
