package me.ditom.downwind

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import me.ditom.downwind.engine.SharedLink
import me.ditom.downwind.presentation.DownloadsTab
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.activeJobCount
import me.ditom.downwind.presentation.statusLevel
import me.ditom.downwind.ui.AboutScreen
import me.ditom.downwind.ui.ActiveDownloadStrip
import me.ditom.downwind.ui.DownloadsScreen
import me.ditom.downwind.ui.ExtrasPanel
import me.ditom.downwind.ui.FloatingDock
import me.ditom.downwind.ui.HomeScreen
import me.ditom.downwind.ui.LocalExperience
import me.ditom.downwind.ui.SettingsScreen
import me.ditom.downwind.ui.SideDock
import me.ditom.downwind.ui.StatusButton
import me.ditom.downwind.ui.StatusDialog
import me.ditom.downwind.ui.WelcomeScreen
import me.ditom.downwind.ui.rememberExperience

private val models = viewModelFactory {
    initializer { ShellViewModel(createSavedStateHandle()) }
    initializer { HomeViewModel(application(), createSavedStateHandle()) }
    initializer { LibraryViewModel(application()) }
    initializer { EngineViewModel(application()) }
}

private fun CreationExtras.application() =
    checkNotNull(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY])

/** The activity's one instance of [T], kept across configuration changes. */
private inline fun <reified T : ViewModel> ComponentActivity.model(): T =
    ViewModelProvider(viewModelStore, models, defaultViewModelCreationExtras)[T::class.java]

@Composable
internal fun DownwindContent(activity: ComponentActivity) {
    val shell = remember(activity) { activity.model<ShellViewModel>() }
    val home = remember(activity) { activity.model<HomeViewModel>() }
    val library = remember(activity) { activity.model<LibraryViewModel>() }
    val requests = remember(activity) { ViewModelProvider(activity)[LaunchRequests::class.java] }
    val preferences = remember(activity) { AppPreferences.get(activity) }

    // A share or a notification tap changes what is shown, and nothing else. This also runs behind the
    // welcome screen, so a link shared to a fresh installation is waiting after the choice.
    LaunchedEffect(requests.pending) {
        val intent = requests.take() ?: return@LaunchedEffect
        when (intent.action) {
            LaunchRequests.SHOW_QUEUE -> shell.openDownloads(DownloadsTab.QUEUE)
            LaunchRequests.SHOW_HISTORY -> shell.openDownloads(DownloadsTab.HISTORY)
            else -> SharedLink.fromIntent(intent)?.let {
                home.receive(it)
                shell.openHome()
            }
        }
    }

    if (preferences.profile == null) {
        WelcomeScreen { preferences.profile = it }
        return
    }
    CompositionLocalProvider(LocalExperience provides rememberExperience(activity, preferences)) {
        Shell(activity, shell, home, library, preferences)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Shell(
    activity: ComponentActivity,
    shell: ShellViewModel,
    home: HomeViewModel,
    library: LibraryViewModel,
    preferences: AppPreferences,
) {
    // Creating this reads nothing about the engine; Settings and the Status Center ask for that.
    val engine = remember(activity) { activity.model<EngineViewModel>() }
    val snackbars = remember { SnackbarHostState() }
    val screens = rememberSaveableStateHolder()
    val experience = LocalExperience.current
    val focus = LocalFocusManager.current

    var network by remember { mutableStateOf(networkState(activity)) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) network = networkState(activity)
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    var status by rememberSaveable { mutableStateOf(false) }
    val level = statusLevel(
        network, engine.checking, engine.queue.changingEngine, engine.installedEngine?.version, engine.lastCheck,
    )

    LaunchedEffect(library.report) {
        library.report?.let {
            snackbars.showSnackbar(it, withDismissAction = true)
            library.reportShown()
        }
    }
    LaunchedEffect(shell.extrasOpen) { if (shell.extrasOpen) focus.clearFocus() }
    // Settings and About start complete each time they are opened, not as they were last left.
    LaunchedEffect(shell.overlay) {
        if (shell.overlay == Overlay.NONE) {
            screens.removeState(Overlay.SETTINGS.name)
            screens.removeState(Overlay.ABOUT.name)
        }
    }
    BackHandler(
        enabled = shell.extrasOpen || shell.overlay != Overlay.NONE || shell.primary == Primary.DOWNLOADS,
    ) {
        when {
            shell.extrasOpen -> shell.closeExtras()
            shell.overlay != Overlay.NONE -> shell.closeOverlay()
            else -> shell.openHome()
        }
    }

    // A rail when the window is wide or landscape, where a bottom dock would take scarce height.
    val window = LocalWindowInfo.current.containerSize
    val rail = with(LocalDensity.current) { window.width.toDp() >= 600.dp } || window.width > window.height
    val primaryShown = shell.overlay == Overlay.NONE
    val jobs = activeJobCount(library.queue)
    val active = library.queue.active
    val openQueue = { shell.openDownloads(DownloadsTab.QUEUE) }
    val openDownloads = { shell.openDownloads() }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            // While the panel is over it, the screen behind is not offered to accessibility services.
            modifier = Modifier.fillMaxSize()
                .then(if (shell.extrasOpen) Modifier.clearAndSetSemantics {} else Modifier),
            topBar = {
                when {
                    shell.overlay != Overlay.NONE -> TopAppBar(
                        title = {
                            Text(
                                stringResource(
                                    if (shell.overlay == Overlay.SETTINGS) R.string.nav_settings
                                    else R.string.nav_about,
                                ),
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = shell::closeOverlay) {
                                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.nav_back))
                            }
                        },
                    )
                    shell.primary == Primary.HOME -> CenterAlignedTopAppBar(
                        title = { Text(stringResource(R.string.brand_wordmark)) },
                        actions = { StatusButton(level) { status = true } },
                    )
                    else -> TopAppBar(title = { Text(stringResource(R.string.nav_downloads)) })
                }
            },
            snackbarHost = { SnackbarHost(snackbars) },
            contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.displayCutout),
            bottomBar = {
                if (!rail && primaryShown) Column(
                    Modifier.fillMaxWidth().windowInsetsPadding(
                        WindowInsets.navigationBars.union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    active?.let { ActiveDownloadStrip(it, openQueue) }
                    FloatingDock(shell.primary, jobs, shell::openHome, openDownloads, shell::openExtras)
                }
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                if (rail && primaryShown) {
                    SideDock(shell.primary, jobs, shell::openHome, openDownloads, shell::openExtras)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (rail && primaryShown) active?.let { ActiveDownloadStrip(it, openQueue) }
                    // One key per screen, so no two states of the fade ever share saved state.
                    Crossfade(
                        targetState = if (primaryShown) shell.primary.name else shell.overlay.name,
                        animationSpec = if (experience.motion == MotionLevel.FULL) tween(150) else snap(),
                        label = "screen",
                    ) { screen ->
                        // Each screen keeps its own scroll position while another is shown.
                        screens.SaveableStateProvider(screen) {
                            when (screen) {
                                Overlay.SETTINGS.name ->
                                    SettingsScreen(engine, preferences, shell.category, shell::categoryShown)
                                Overlay.ABOUT.name -> AboutScreen(activity, shell.section, shell::sectionShown)
                                Primary.HOME.name ->
                                    HomeScreen(activity, home, preferences, onAdded = openQueue)
                                else -> DownloadsScreen(
                                    activity, library, shell.tab, shell::selectTab, onHome = shell::openHome,
                                )
                            }
                        }
                    }
                }
            }
        }
        ExtrasPanel(
            activity, shell.extrasOpen, preferences,
            onDismiss = shell::closeExtras,
            onSettings = shell::openSettings,
            onAbout = shell::openAbout,
        )
    }
    if (status) {
        StatusDialog(
            activity, engine, level, network,
            onRefresh = { network = networkState(activity) },
            onManage = {
                status = false
                shell.openSettings(SettingsCategory.ENGINE)
            },
            onDismiss = { status = false },
        )
    }
}
