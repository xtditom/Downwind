package me.ditom.downwind.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.R

/** Asked once. Choosing continues straight into the app; nothing else changes. */
@Composable
internal fun WelcomeScreen(onChoose: (ExperienceProfile) -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max = 560.dp)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.welcome_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.welcome_intro))
            ExperienceProfile.entries.forEach { profile ->
                Card(onClick = { onChoose(profile) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(profile.title), style = MaterialTheme.typography.titleMedium)
                        if (profile == ExperienceProfile.SIMPLE) {
                            Text(
                                stringResource(R.string.welcome_recommended),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Hint(stringResource(profile.detail))
                    }
                }
            }
            Hint(stringResource(R.string.welcome_change))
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
