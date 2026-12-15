package me.ditom.downwind.ui

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.ditom.downwind.AboutSection
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.R
import me.ditom.downwind.presentation.SettingsCategory
import me.ditom.downwind.ThemeChoice
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.ui.components.BranchItem
import me.ditom.downwind.ui.components.BranchTree
import me.ditom.downwind.ui.components.SegmentedControl
import me.ditom.downwind.ui.components.frosted
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.theme.Radii

/**
 * A frosted panel from the left over the current destination. It is built on its own transitions, so that the motion
 * setting controls every part of opening and closing it. While it is open, focus stays inside it.
 */
@Composable
internal fun ExtrasPanel(
    activity: ComponentActivity,
    open: Boolean,
    preferences: AppPreferences,
    onDismiss: () -> Unit,
    onSettings: (SettingsCategory?) -> Unit,
    onAbout: (AboutSection?) -> Unit,
) {
    val motion = LocalExperience.current.motion
    val millis = motionMillis(MotionTokens.EXTRAS_SLIDE, motion)
    val fade = if (motion == MotionLevel.NONE) EnterTransition.None else fadeIn(tween(millis))
    val fadeAway = if (motion == MotionLevel.NONE) ExitTransition.None else fadeOut(tween(millis))
    val slide = motion == MotionLevel.FULL
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(open, enter = fade, exit = fadeAway) {
            val close = stringResource(R.string.extras_close)
            Box(
                Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f))
                    // Touch and a screen reader can dismiss from here; keyboard focus stays inside the panel.
                    .focusProperties { canFocus = false }
                    .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                    .semantics { contentDescription = close },
            )
        }
        AnimatedVisibility(
            open,
            enter = if (slide) fade + slideInHorizontally(tween(millis, easing = FastOutSlowInEasing)) { -it } else fade,
            exit = if (slide) fadeAway + slideOutHorizontally(tween(millis, easing = FastOutSlowInEasing)) { -it } else fadeAway,
        ) {
            Panel(activity, preferences, onDismiss, onSettings, onAbout)
        }
    }
}

@Composable
private fun Panel(
    activity: ComponentActivity,
    preferences: AppPreferences,
    onDismiss: () -> Unit,
    onSettings: (SettingsCategory?) -> Unit,
    onAbout: (AboutSection?) -> Unit,
) {
    val title = stringResource(R.string.extras_title)
    val spacing = Downwind.spacing
    val first = remember { FocusRequester() }
    // Focus starts at the first control, so a keyboard or switch user lands inside the panel.
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    val shape = RoundedCornerShape(topEnd = Radii.dock, bottomEnd = Radii.dock)
    // Most of a narrow window, but never wider than 360 dp, however wide the window is. A wide, short window
    // (landscape) gets three columns instead, so the whole panel is in view without scrolling.
    val window = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val widthDp = with(density) { window.width.toDp() }
    val heightDp = with(density) { window.height.toDp() }
    val columns = widthDp >= 640.dp && heightDp < 520.dp && density.fontScale < 1.3f
    val panelWidth = if (columns) minOf(widthDp * 0.85f, 720.dp) else minOf(widthDp * 0.85f, 360.dp)

    val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // The pictorial logo appears only here, in its own colours: it is never tinted by the accent.
            Image(painterResource(R.drawable.brand_logo), contentDescription = null, modifier = Modifier.size(64.dp))
            Column(Modifier.weight(1f).padding(start = spacing.m)) {
                Text(
                    stringResource(R.string.brand_wordmark),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Hint(stringResource(R.string.extras_version, rememberVersion(activity)))
                Hint(stringResource(R.string.about_status))
            }
            IconButton(onClick = onDismiss, modifier = Modifier.focusRequester(first)) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.extras_close))
            }
        }
    }
    val profile: @Composable () -> Unit = {
        SectionTitle(stringResource(R.string.profile_title))
        SegmentedControl(
            ExperienceProfile.entries, preferences.profile ?: ExperienceProfile.SIMPLE,
            label = { stringResource(it.title) },
            onSelect = { preferences.profile = it },
        )
    }
    val theme: @Composable () -> Unit = {
        val chosen = preferences.appearance.theme
        SectionTitle(stringResource(R.string.settings_theme))
        // OLED is chosen in Appearance settings only. While it is active nothing here is selected, and Dark is not
        // claimed; picking one of these three replaces it.
        SegmentedControl(
            listOf(ThemeChoice.SYSTEM, ThemeChoice.DARK, ThemeChoice.LIGHT), chosen.takeIf { it != ThemeChoice.OLED },
            label = {
                stringResource(
                    when (it) {
                        ThemeChoice.SYSTEM -> R.string.theme_system_short
                        ThemeChoice.DARK -> R.string.theme_dark
                        else -> R.string.theme_light
                    },
                )
            },
            icon = {
                when (it) {
                    ThemeChoice.SYSTEM -> R.drawable.ic_theme_system
                    ThemeChoice.DARK -> R.drawable.ic_theme_dark
                    else -> R.drawable.ic_theme_light
                }
            },
            onSelect = { preferences.theme = it },
        )
        if (chosen == ThemeChoice.OLED) Hint(stringResource(R.string.theme_oled_active))
    }
    val settingsTree: @Composable () -> Unit = {
        val settings = stringResource(R.string.nav_settings)
        BranchTree(
            title = settings, description = settings, icon = R.drawable.ic_nav_settings, onOpen = { onSettings(null) },
            children = SettingsCategory.entries.filter { it.inExtras }.map { category ->
                val name = stringResource(category.title)
                BranchItem(name, stringResource(R.string.tree_child_in, name, settings)) { onSettings(category) }
            },
        )
    }
    val aboutTree: @Composable () -> Unit = {
        val about = stringResource(R.string.nav_about)
        BranchTree(
            title = about, description = about, icon = R.drawable.ic_nav_about, onOpen = { onAbout(null) },
            children = AboutSection.entries.map { section ->
                val name = stringResource(section.title)
                BranchItem(name, stringResource(R.string.tree_child_in, name, about)) { onAbout(section) }
            },
        )
    }
    Column(
        Modifier.fillMaxHeight().width(panelWidth)
            .semantics { paneTitle = title }
            .frosted(shape, opacity = 0.985f, clipped = false)
            // Focus can move around inside the panel, never out to the screen behind it.
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
            .verticalScroll(rememberScrollState())
            .padding(spacing.l),
        verticalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        if (columns) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.l)) {
                Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(spacing.s)) {
                    header()
                    Spacer(Modifier.height(spacing.xs))
                    profile()
                    theme()
                }
                Column(Modifier.weight(1f)) { settingsTree() }
                Column(Modifier.weight(1f)) { aboutTree() }
            }
        } else {
            header()
            Spacer(Modifier.height(spacing.xs))
            profile()
            theme()
            HorizontalDivider(Modifier.padding(vertical = spacing.s), color = Downwind.colors.hairline)
            settingsTree()
            aboutTree()
        }
    }
}
