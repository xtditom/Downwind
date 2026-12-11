package me.ditom.downwind

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import me.ditom.downwind.engine.SharedLink
import me.ditom.downwind.ui.HistoryScreen
import me.ditom.downwind.ui.HomeScreen
import me.ditom.downwind.ui.QueueScreen
import me.ditom.downwind.ui.SettingsScreen

private val models = viewModelFactory {
    initializer { ShellViewModel(createSavedStateHandle()) }
    initializer { HomeViewModel(application(), createSavedStateHandle()) }
    initializer { LibraryViewModel(application()) }
    initializer { SettingsViewModel(application()) }
}

private fun CreationExtras.application() =
    checkNotNull(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY])

/** The activity's one instance of [T], kept across configuration changes. */
private inline fun <reified T : ViewModel> ComponentActivity.model(): T =
    ViewModelProvider(viewModelStore, models, defaultViewModelCreationExtras)[T::class.java]

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownwindContent(activity: ComponentActivity) {
    val shell = remember(activity) { activity.model<ShellViewModel>() }
    val home = remember(activity) { activity.model<HomeViewModel>() }
    val library = remember(activity) { activity.model<LibraryViewModel>() }
    val requests = remember(activity) { ViewModelProvider(activity)[LaunchRequests::class.java] }
    val snackbars = remember { SnackbarHostState() }
    val screens = rememberSaveableStateHolder()
    val destination = shell.destination

    // A share or a notification tap changes what is shown, and nothing else.
    LaunchedEffect(requests.pending) {
        val intent = requests.take() ?: return@LaunchedEffect
        when (intent.action) {
            LaunchRequests.SHOW_QUEUE -> shell.open(Destination.QUEUE)
            LaunchRequests.SHOW_HISTORY -> shell.open(Destination.HISTORY)
            else -> SharedLink.fromIntent(intent)?.let {
                home.receive(it)
                shell.open(Destination.HOME)
            }
        }
    }
    LaunchedEffect(library.report) {
        library.report?.let {
            snackbars.showSnackbar(it, withDismissAction = true)
            library.reportShown()
        }
    }
    BackHandler(enabled = destination != Destination.HOME) { shell.open(Destination.HOME) }

    // A rail when the window is wide or landscape, where a bottom bar would take scarce height.
    val window = LocalWindowInfo.current.containerSize
    val rail = with(LocalDensity.current) { window.width.toDp() >= 600.dp } || window.width > window.height
    val waiting = library.queue.items.size

    @Composable
    fun label(item: Destination) =
        Text(if (item == Destination.QUEUE && waiting > 0) "${item.label} ($waiting)" else item.label, maxLines = 1)

    @Composable
    fun icon(item: Destination) = Icon(painterResource(item.icon), contentDescription = null)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = { TopAppBar(title = { Text(destination.title) }) },
        snackbarHost = { SnackbarHost(snackbars) },
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.displayCutout),
        bottomBar = {
            if (!rail) NavigationBar {
                Destination.entries.forEach { item ->
                    NavigationBarItem(
                        selected = destination == item,
                        onClick = { shell.open(item) },
                        icon = { icon(item) },
                        label = { label(item) },
                    )
                }
            }
        },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            if (rail) NavigationRail {
                Destination.entries.forEach { item ->
                    NavigationRailItem(
                        selected = destination == item,
                        onClick = { shell.open(item) },
                        icon = { icon(item) },
                        label = { label(item) },
                    )
                }
            }
            Box(Modifier.weight(1f)) {
                // Each destination keeps its own scroll position while another is shown.
                screens.SaveableStateProvider(destination.name) {
                    when (destination) {
                        Destination.HOME -> HomeScreen(activity, home) { shell.open(Destination.QUEUE) }
                        Destination.QUEUE -> QueueScreen(library) { shell.open(Destination.HOME) }
                        Destination.HISTORY -> HistoryScreen(activity, library)
                        Destination.SETTINGS -> SettingsScreen(remember(activity) { activity.model<SettingsViewModel>() })
                    }
                }
            }
        }
    }
}
