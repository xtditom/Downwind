package me.ditom.downwind

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import me.ditom.downwind.AfterAddChoice
import me.ditom.downwind.NavLabelChoice
import me.ditom.downwind.UpdateCheckChoice
import me.ditom.downwind.presentation.NetworkState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import me.ditom.downwind.engine.SharedLink
import me.ditom.downwind.presentation.DownloadsTab
import me.ditom.downwind.presentation.SettingsCategory
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.activeJobCount
import me.ditom.downwind.presentation.defaultTab
import me.ditom.downwind.presentation.movesToHistory
import me.ditom.downwind.presentation.startsOnDownloads
import me.ditom.downwind.presentation.animates
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.presentation.StatusDestination
import me.ditom.downwind.presentation.statusReport
import me.ditom.downwind.presentation.stripVisible
import me.ditom.downwind.ui.components.Feedback
import me.ditom.downwind.ui.components.FeedbackRipple
import me.ditom.downwind.appupdate.AppUpdates
import me.ditom.downwind.appupdate.appUpdateStatus
import me.ditom.downwind.ui.AboutScreen
import me.ditom.downwind.ui.AppUpdateScreen
import me.ditom.downwind.ui.ActiveDownloadStrip
import me.ditom.downwind.ui.DockActions
import me.ditom.downwind.ui.DownloadsScreen
import me.ditom.downwind.ui.LicensesScreen
import me.ditom.downwind.ui.PrivacyScreen
import me.ditom.downwind.ui.ExtrasPanel
import me.ditom.downwind.ui.FloatingDock
import me.ditom.downwind.ui.HomeScreen
import me.ditom.downwind.ui.HomeWordmark
import me.ditom.downwind.ui.LocalExperience
import me.ditom.downwind.ui.NoticeBar
import me.ditom.downwind.ui.SettingsBarActions
import me.ditom.downwind.ui.SettingsScreen
import me.ditom.downwind.ui.title
import me.ditom.downwind.ui.SideDock
import me.ditom.downwind.ui.StatusButton
import me.ditom.downwind.ui.IssuesDialog
import me.ditom.downwind.ui.StatusDialog
import me.ditom.downwind.ui.openConnectivity
import me.ditom.downwind.presentation.AlphaNotice
import me.ditom.downwind.ui.AlphaNoticeScreen
import me.ditom.downwind.ui.WelcomeScreen
import me.ditom.downwind.ui.components.LocalHaptics
import me.ditom.downwind.ui.components.LocalThumbnailsEnabled
import me.ditom.downwind.ui.components.rememberHaptics
import me.ditom.downwind.ui.rememberExperience
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.theme.Radii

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
    val preferences = remember(activity) { AppPreferences.get(activity) }
    val shell = remember(activity) {
        activity.model<ShellViewModel>().also {
            it.start(startsOnDownloads(preferences.navigation.start, preferences.lastScreen))
        }
    }
    val home = remember(activity) { activity.model<HomeViewModel>() }
    val library = remember(activity) { activity.model<LibraryViewModel>() }
    val requests = remember(activity) { ViewModelProvider(activity)[LaunchRequests::class.java] }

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

    CompositionLocalProvider(
        // One interaction feedback for the whole app, see Feedback: Material's own press, hover and focus layers are off.
        LocalIndication provides Feedback(),
        LocalRippleConfiguration provides FeedbackRipple,
        LocalExperience provides rememberExperience(activity, preferences),
        LocalHaptics provides rememberHaptics(preferences.haptics),
        LocalThumbnailsEnabled provides preferences.thumbnails,
    ) {
        // The Alpha acknowledgement comes first and only once; the profile choice follows on a fresh installation.
        if (AlphaNotice.due(preferences.alphaNoticeAccepted)) AlphaNoticeScreen { preferences.alphaNoticeAccepted = AlphaNotice.CURRENT }
        else if (preferences.profile == null) WelcomeScreen { preferences.profile = it }
        else Shell(activity, shell, home, library, preferences)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    // One for the process. Creating it reads what was kept and settles an unfinished install; it sends no request.
    val updates = remember(activity) { AppUpdates.get(activity) }
    val snackbars = remember { SnackbarHostState() }
    val screens = rememberSaveableStateHolder()
    val experience = LocalExperience.current
    val focus = LocalFocusManager.current

    // The network is observed through Android's own callbacks while the app is started, and the engine's local files are
    // read again on resume. Nothing here polls, starts Python or makes a request.
    val connectivity = remember(activity) { ConnectivityMonitor(activity) }
    var started by remember { mutableStateOf(false) }
    DisposableEffect(activity, connectivity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) started = true
            if (event == Lifecycle.Event.ON_STOP) started = false
            when (event) {
                Lifecycle.Event.ON_START -> connectivity.start()
                Lifecycle.Event.ON_RESUME -> {
                    connectivity.refresh()
                    engine.refresh()
                    updates.onResume(activity)
                }
                Lifecycle.Event.ON_PAUSE -> updates.onPause(activity)
                Lifecycle.Event.ON_STOP -> connectivity.stop()
                else -> Unit
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            connectivity.stop()
        }
    }
    // Where the user chose it, each time the app comes forward it looks once for a newer engine, as soon as there is a
    // validated network and the engine is free. The view model keeps it to once a day.
    LaunchedEffect(started) {
        if (started && preferences.updateCheck == UpdateCheckChoice.ON_OPEN) {
            snapshotFlow {
                connectivity.snapshot.state == NetworkState.VALIDATED && !engine.busy && !engine.queue.changingEngine
            }.first { it }
            engine.checkOnOpen(preferences.updateCheck, connectivity.snapshot)
        }
    }
    // The same for the app itself, which the user can turn off on the App updates page.
    LaunchedEffect(started) {
        if (started && preferences.appUpdateCheck) {
            snapshotFlow { connectivity.snapshot.state == NetworkState.VALIDATED }.first { it }
            updates.checkOnOpen(preferences.appUpdateCheck, connectivity.snapshot)
        }
    }
    // One report feeds both the Home indicator and the Status Center. It is rebuilt only when a fact it uses changes,
    // and readers recompose only when the report itself differs.
    val report by remember(engine, connectivity) {
        derivedStateOf {
            statusReport(
                connectivity.snapshot, engine.checking, engine.queue.changingEngine,
                engine.installedEngine?.version, engine.lastCheck,
                appUpdateStatus(updates.knowledge, updates.checking),
            )
        }
    }
    var panel by rememberSaveable { mutableStateOf(StatusPanel.NONE) }
    // The Settings page whose Reset confirmation is open, if any. Saved, so a rotation keeps the dialog.
    var resetFor by rememberSaveable { mutableStateOf<String?>(null) }
    val statusFocus = remember { FocusRequester() }
    // Closing the Status Center or its issues returns focus to the indicator, unless it led somewhere else.
    val closeStatus = {
        panel = StatusPanel.NONE
        runCatching { statusFocus.requestFocus() }
        Unit
    }
    val openStatusDestination: (StatusDestination) -> Unit = { destination ->
        panel = StatusPanel.NONE
        when (destination) {
            StatusDestination.CONNECTIVITY -> openConnectivity(activity)
            StatusDestination.ENGINE_SETTINGS -> shell.openSettings(SettingsCategory.ENGINE)
            StatusDestination.ABOUT -> shell.openAbout()
        }
    }

    LaunchedEffect(library.report) {
        library.report?.let {
            snackbars.showSnackbar(it, withDismissAction = true)
            library.reportShown()
        }
    }
    LaunchedEffect(shell.extrasOpen) { if (shell.extrasOpen) focus.clearFocus() }
    // The picture store follows the setting at once (a switch-off cancels fetches in flight) and rests while away.
    val thumbnails = remember(activity) { me.ditom.downwind.thumbnails.Thumbnails.get(activity) }
    LaunchedEffect(preferences.thumbnails) { thumbnails.setEnabled(preferences.thumbnails) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> thumbnails.resume()
                Lifecycle.Event.ON_STOP -> thumbnails.trimMemory()
                else -> Unit
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    // Settings and About start complete each time they are opened, not as they were last left.
    LaunchedEffect(shell.overlay) {
        if (shell.overlay == Overlay.NONE) {
            screens.removeState(Overlay.SETTINGS.name)
            screens.removeState(Overlay.ABOUT.name)
            screens.removeState(Overlay.PRIVACY.name)
            screens.removeState(Overlay.LICENSES.name)
            screens.removeState(Overlay.APP_UPDATE.name)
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
    // After Start the app stays on Home and says so; View opens the queue.
    val scope = rememberCoroutineScope()
    val addedText = stringResource(R.string.home_added)
    val viewText = stringResource(R.string.home_view)
    val navigation = preferences.navigation
    val added: () -> Unit = {
        val opens = preferences.navigation.afterAdd == AfterAddChoice.OPEN_QUEUE
        if (opens) openQueue()
        scope.launch {
            snackbars.currentSnackbarData?.dismiss()
            val action = viewText.takeUnless { opens }
            if (snackbars.showSnackbar(addedText, actionLabel = action, duration = SnackbarDuration.Short) ==
                SnackbarResult.ActionPerformed
            ) openQueue()
        }
    }
    // Remembered for "Start on: Last used".
    LaunchedEffect(shell.primary) { preferences.lastScreen = shell.primary.name }
    // The one path from the preference to the queue, so Reset preferences reaches it too. It stops nothing that runs.
    LaunchedEffect(preferences.concurrentDownloads) { library.applyLimit(preferences.concurrentDownloads) }
    val extrasFocus = remember { FocusRequester() }
    val dock = DockActions(shell::openHome, { shell.openDownloads() }, shell::openExtras, extrasFocus)
    // The strip points at the queue, so it is hidden while the queue itself is what is on screen.
    val queueShown = shell.primary == Primary.DOWNLOADS &&
        (shell.tab ?: defaultTab(library.queue, navigation.downloadsTab)) == DownloadsTab.QUEUE
    val stripOff = shell.primary == Primary.HOME && !navigation.strip
    // The last download finished while the Queue was in front: go to where it now is, unless the user opens on Queue.
    LaunchedEffect(library.drained) {
        if (!library.drained) return@LaunchedEffect
        if (movesToHistory(primaryShown && queueShown, navigation.downloadsTab)) shell.selectTab(DownloadsTab.HISTORY)
        library.drainedShown()
    }
    val strip = active?.takeIf { stripVisible(true, primaryShown, queueShown, stripOff) }
    val labels = navigation.labels == NavLabelChoice.ICONS_AND_LABELS
    val stripMerges = library.queue.items.any { it.record.id == strip?.id && it.record.streams.size > 1 }
    // The strip shows the job that has run longest; a count says how many others run beside it.
    val stripOthers = (library.queue.activeJobs.size - 1).coerceAtLeast(0)
    // The dock gives way to the keyboard so the link field and its button stay in view.
    val keyboard = WindowInsets.isImeVisible
    // Closing Extras by itself puts focus back on the dock's Extras item.
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(shell.extrasOpen) {
        if (wasOpen && !shell.extrasOpen && shell.overlay == Overlay.NONE) runCatching { extrasFocus.requestFocus() }
        wasOpen = shell.extrasOpen
    }

    Box(Modifier.fillMaxSize()) {
        // The bar is placed before the Scaffold, so keyboard focus meets its controls (Back, Status) first, as the eye does.
        Column(
            // While the panel is over it, the screen behind is not offered to accessibility services.
            Modifier.fillMaxSize().then(if (shell.extrasOpen) Modifier.clearAndSetSemantics {} else Modifier),
        ) {
            when {
                shell.overlay != Overlay.NONE -> TopAppBar(
                    title = {
                        Text(
                            stringResource(
                                when (shell.overlay) {
                                    Overlay.SETTINGS -> shell.settings.page?.title ?: R.string.nav_settings
                                    Overlay.PRIVACY -> R.string.about_privacy
                                    Overlay.LICENSES -> R.string.about_license
                                    Overlay.APP_UPDATE -> R.string.update_title
                                    else -> R.string.nav_about
                                },
                            ),
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = shell::closeOverlay) {
                            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.nav_back))
                        }
                    },
                    actions = {
                        if (shell.overlay == Overlay.SETTINGS) SettingsBarActions(shell.settings.page) {
                            resetFor = shell.settings.page?.name
                        }
                    },
                    colors = barColors(),
                )
                // The bar keeps the Status Center at the top right. The wordmark lives with the link field on Home until
                // there is a result; then it moves up here, level with that icon.
                shell.primary == Primary.HOME -> CenterAlignedTopAppBar(
                    title = {
                        val millis = if (experience.motion.animates) {
                            motionMillis(MotionTokens.SCREEN_TRANSITION, experience.motion)
                        } else 0
                        AnimatedVisibility(
                            visible = home.lookup is Lookup.Ready,
                            enter = fadeIn(tween(millis)), exit = fadeOut(tween(millis)),
                        ) { HomeWordmark() }
                    },
                    actions = { StatusButton(report.level, Modifier.focusRequester(statusFocus)) { panel = StatusPanel.POPUP } },
                    colors = barColors(),
                )
                else -> TopAppBar(
                    title = { Text(stringResource(R.string.nav_downloads)) },
                    colors = barColors(),
                )
            }
            Scaffold(
                modifier = Modifier.fillMaxWidth().weight(1f),
                snackbarHost = {
                    SnackbarHost(snackbars) { data ->
                        Snackbar(
                            data,
                            shape = RoundedCornerShape(Radii.medium),
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            actionColor = Downwind.colors.accentStrong,
                            dismissActionContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                // The bar above has taken the top inset.
                contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                bottomBar = {
                    val showDock = !rail && primaryShown && !keyboard
                    if (showDock || (!rail && home.notice != null)) Column(
                        Modifier.fillMaxWidth().windowInsetsPadding(
                            WindowInsets.navigationBars.union(WindowInsets.displayCutout)
                                .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                        ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // A passing notice sits above the strip and the dock; with the keyboard up it rides above the keyboard.
                        NoticeBar(home.notice, home::noticeEnded, if (keyboard) Modifier.imePadding() else Modifier)
                        if (showDock) {
                            strip?.let { ActiveDownloadStrip(it, stripMerges, stripOthers, openQueue) }
                            FloatingDock(shell.primary, jobs, dock, labels)
                        }
                    }
                },
            ) { padding ->
                Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                    if (rail && primaryShown) {
                        SideDock(shell.primary, jobs, dock, labels)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        // One key per screen, so no two states of the fade ever share saved state.
                        Crossfade(
                            targetState = if (primaryShown) shell.primary.name else shell.overlay.name,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            animationSpec = if (experience.motion == MotionLevel.NONE) snap()
                            else tween(motionMillis(MotionTokens.SCREEN_TRANSITION, experience.motion)),
                            label = "screen",
                        ) { screen ->
                            // Each screen keeps its own scroll position while another is shown.
                            screens.SaveableStateProvider(screen) {
                                when (screen) {
                                    Overlay.SETTINGS.name ->
                                        SettingsScreen(
                                            engine, preferences, shell.settings.page, shell::openSettingsPage,
                                            resetFor = SettingsCategory.entries.firstOrNull { it.name == resetFor },
                                            onResetClosed = { resetFor = null },
                                            library = library,
                                            onOpenQueue = openQueue,
                                            onOpenUpdates = { shell.openLegal(Overlay.APP_UPDATE) },
                                            // The activity reads the size as it is built, so it is built again.
                                            onTextSizeChanged = activity::recreate,
                                            activity = activity, status = report, network = connectivity.snapshot,
                                        )
                                    Overlay.ABOUT.name -> AboutScreen(
                                        activity, shell.section, shell::sectionShown,
                                        onPrivacy = { shell.openLegal(Overlay.PRIVACY) },
                                        onLicenses = { shell.openLegal(Overlay.LICENSES) },
                                        onUpdates = { shell.openLegal(Overlay.APP_UPDATE) },
                                    )
                                    Overlay.APP_UPDATE.name -> AppUpdateScreen(
                                        activity, updates, preferences, connectivity.snapshot, library.queue, openQueue,
                                    )
                                    Overlay.PRIVACY.name -> PrivacyScreen(activity)
                                    Overlay.LICENSES.name -> LicensesScreen(activity)
                                    Primary.HOME.name ->
                                        HomeScreen(activity, home, preferences, onAdded = added)
                                    else -> DownloadsScreen(
                                        activity, library, shell.tab, shell::selectTab, onHome = shell::openHome,
                                        opensOn = navigation.downloadsTab,
                                        onRedownload = { entry ->
                                            // The link is checked and reviewed on Home like any other; nothing downloads before the user confirms.
                                            if (home.redownload(entry)) shell.openHome()
                                        },
                                    )
                                }
                            }
                        }
                        // With a side rail the notice and the strip sit under the content, where a bottom dock would have had them.
                        if (rail) {
                            NoticeBar(home.notice, home::noticeEnded)
                            strip?.let { ActiveDownloadStrip(it, stripMerges, stripOthers, openQueue) }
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
    when (panel) {
        StatusPanel.NONE -> Unit
        StatusPanel.POPUP -> StatusDialog(
            report, experience.profile,
            onOpen = openStatusDestination,
            onReview = { panel = StatusPanel.ISSUES },
            onRefresh = {
                connectivity.refresh()
                engine.refresh()
            },
            onDismiss = closeStatus,
        )
        StatusPanel.ISSUES -> IssuesDialog(report.issues, openStatusDestination, closeStatus)
    }
}

/** Which part of the Status Center is open. Saved, so a rotation keeps it. */
private enum class StatusPanel { NONE, POPUP, ISSUES }

/** Bars share the screen's background, so no lighter band shows above the content. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun barColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.background,
    scrolledContainerColor = MaterialTheme.colorScheme.background,
)
