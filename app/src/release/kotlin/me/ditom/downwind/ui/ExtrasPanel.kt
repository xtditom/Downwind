package me.ditom.downwind.ui

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import me.ditom.downwind.SettingsCategory
import me.ditom.downwind.presentation.MotionLevel

/**
 * A panel from the left over the current destination. It is built on its own transitions, so that the motion
 * setting controls every part of opening and closing it.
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
    val fade = if (motion == MotionLevel.NONE) EnterTransition.None else fadeIn(tween(150))
    val fadeAway = if (motion == MotionLevel.NONE) ExitTransition.None else fadeOut(tween(150))
    val slide = motion == MotionLevel.FULL
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(open, enter = fade, exit = fadeAway) {
            val close = stringResource(R.string.extras_close)
            Box(
                Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f))
                    .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                    .semantics { contentDescription = close },
            )
        }
        AnimatedVisibility(
            open,
            enter = if (slide) fade + slideInHorizontally(tween(200)) { -it } else fade,
            exit = if (slide) fadeAway + slideOutHorizontally(tween(200)) { -it } else fadeAway,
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
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    Surface(
        Modifier.fillMaxHeight().fillMaxWidth(0.85f).widthIn(max = 360.dp).semantics { paneTitle = title },
        tonalElevation = 3.dp,
        shadowElevation = 8.dp,
    ) {
        Column(
            Modifier.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
            ).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // The pictorial logo appears only here, in its own colours: it is never tinted by the accent.
                Image(painterResource(R.drawable.brand_logo), contentDescription = null, modifier = Modifier.size(64.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        stringResource(R.string.brand_wordmark),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    Hint(stringResource(R.string.extras_version, rememberVersion(activity)))
                }
                IconButton(onClick = onDismiss) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.extras_close))
                }
            }
            SectionTitle(stringResource(R.string.profile_title))
            ChoiceGroup(
                ExperienceProfile.entries, preferences.profile ?: ExperienceProfile.SIMPLE,
                label = { stringResource(it.title) },
                onSelect = { preferences.profile = it },
            )
            HorizontalDivider()
            val settings = stringResource(R.string.nav_settings)
            OpenOrExpandRow(
                settings, settingsOpen,
                stringResource(if (settingsOpen) R.string.extras_hide else R.string.extras_show, settings),
                onOpen = { onSettings(null) },
                onToggle = { settingsOpen = !settingsOpen },
            )
            if (settingsOpen) SettingsCategory.entries.forEach { category ->
                TextButton(onClick = { onSettings(category) }) { Text(stringResource(category.title)) }
            }
            val about = stringResource(R.string.nav_about)
            OpenOrExpandRow(
                about, aboutOpen,
                stringResource(if (aboutOpen) R.string.extras_hide else R.string.extras_show, about),
                onOpen = { onAbout(null) },
                onToggle = { aboutOpen = !aboutOpen },
            )
            if (aboutOpen) AboutSection.entries.forEach { section ->
                TextButton(onClick = { onAbout(section) }) { Text(stringResource(section.title)) }
            }
        }
    }
}
