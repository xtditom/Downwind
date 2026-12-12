package me.ditom.downwind.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.R
import me.ditom.downwind.presentation.animates
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.presentation.travels
import me.ditom.downwind.ui.components.PrimaryButton
import me.ditom.downwind.ui.components.SelectionMark
import me.ditom.downwind.ui.components.choiceRow
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens

/**
 * Asked once. A card only selects; Continue commits, so a mis-tap costs nothing. The three profiles are compared in
 * plain text, with no illustration. Simple is selected first and marked as the recommended start.
 */
@Composable
internal fun WelcomeScreen(onChoose: (ExperienceProfile) -> Unit) {
    val experience = LocalExperience.current
    val spacing = Downwind.spacing
    var selected by rememberSaveable { mutableStateOf(ExperienceProfile.SIMPLE) }
    // The entrance is a short fade with a small rise; with reduced motion it is the fade alone.
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val progress by animateFloatAsState(
        if (entered || !experience.motion.animates) 1f else 0f,
        tween(motionMillis(MotionTokens.WELCOME_ENTRANCE, experience.motion)),
        label = "welcome",
    )
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 560.dp).fillMaxSize()
                .graphicsLayer {
                    alpha = progress
                    if (experience.motion.travels) translationY = (1f - progress) * 16.dp.toPx()
                },
        ) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = spacing.xl, vertical = spacing.xl),
                verticalArrangement = Arrangement.spacedBy(spacing.m),
            ) {
                Text(
                    stringResource(R.string.welcome_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Text(stringResource(R.string.welcome_intro), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(spacing.s)) {
                    ExperienceProfile.entries.forEach { profile ->
                        ProfileCard(profile, profile == selected) { selected = profile }
                    }
                }
                Hint(stringResource(R.string.welcome_change))
            }
            PrimaryButton(
                stringResource(R.string.welcome_continue),
                onClick = { onChoose(selected) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.xl).padding(bottom = spacing.l),
            )
        }
    }
}

@Composable
internal fun ProfileCard(profile: ExperienceProfile, selected: Boolean, onSelect: () -> Unit) {
    val spacing = Downwind.spacing
    Column(
        Modifier.fillMaxWidth()
            .choiceRow(selected)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(spacing.l),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
            SelectionMark(selected)
            Text(stringResource(profile.title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (profile == ExperienceProfile.SIMPLE) {
                Text(
                    stringResource(R.string.format_recommended),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        profile.lines.forEach { line ->
            Row(
                Modifier.padding(start = 34.dp, top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                Box(
                    Modifier.padding(top = 8.dp).size(4.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant),
                )
                Text(stringResource(line), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

internal val ExperienceProfile.title
    get() = when (this) {
        ExperienceProfile.SIMPLE -> R.string.profile_simple
        ExperienceProfile.ADVANCED -> R.string.profile_advanced
        ExperienceProfile.FULL -> R.string.profile_full
    }

internal val ExperienceProfile.detail
    get() = when (this) {
        ExperienceProfile.SIMPLE -> R.string.profile_simple_detail
        ExperienceProfile.ADVANCED -> R.string.profile_advanced_detail
        ExperienceProfile.FULL -> R.string.profile_full_detail
    }

/** The three-line comparison shown on the Welcome screen. */
private val ExperienceProfile.lines
    get() = when (this) {
        ExperienceProfile.SIMPLE -> listOf(R.string.profile_simple_1, R.string.profile_simple_2, R.string.profile_simple_3)
        ExperienceProfile.ADVANCED -> listOf(R.string.profile_advanced_1, R.string.profile_advanced_2, R.string.profile_advanced_3)
        ExperienceProfile.FULL -> listOf(R.string.profile_full_1, R.string.profile_full_2, R.string.profile_full_3)
    }
