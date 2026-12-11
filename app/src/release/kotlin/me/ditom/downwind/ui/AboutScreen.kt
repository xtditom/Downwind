package me.ditom.downwind.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import me.ditom.downwind.AboutSection
import me.ditom.downwind.R

private const val REPOSITORY = "https://github.com/xtditom/Downwind"

internal val AboutSection.title
    get() = when (this) {
        AboutSection.PRIVACY -> R.string.about_privacy
        AboutSection.LICENSE -> R.string.about_license
        AboutSection.SOURCE -> R.string.about_source
    }

@Composable
internal fun AboutScreen(activity: ComponentActivity, requested: AboutSection?, onShown: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(AboutSection.entries.map { it.name }) }
    var failed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(requested) {
        if (requested != null) {
            open = listOf(requested.name)
            onShown()
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionTitle(stringResource(R.string.product_name))
        Text(stringResource(R.string.extras_version, rememberVersion(activity)))
        Text(stringResource(R.string.about_status))
        Hint(stringResource(R.string.about_summary))
        AboutSection.entries.forEach { section ->
            val expanded = section.name in open
            ExpandableSection(
                stringResource(section.title), expanded,
                { open = if (expanded) open - section.name else open + section.name },
            ) {
                when (section) {
                    AboutSection.PRIVACY -> Text(stringResource(R.string.about_privacy_text))
                    AboutSection.LICENSE -> {
                        Text(stringResource(R.string.about_license_text))
                        Hint(stringResource(R.string.about_components))
                    }
                    AboutSection.SOURCE -> {
                        Text(stringResource(R.string.about_source_text))
                        Hint(REPOSITORY)
                        OutlinedButton(onClick = {
                            try {
                                activity.startActivity(Intent(Intent.ACTION_VIEW, REPOSITORY.toUri()))
                                failed = false
                            } catch (_: ActivityNotFoundException) {
                                failed = true
                            }
                        }) { Text(stringResource(R.string.about_open_source)) }
                        if (failed) Text(stringResource(R.string.about_no_browser))
                    }
                }
            }
        }
    }
}
