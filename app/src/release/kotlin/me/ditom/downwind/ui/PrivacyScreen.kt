package me.ditom.downwind.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.ditom.downwind.R
import me.ditom.downwind.ui.components.hairlineCard
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.Radii

/**
 * A provisional summary of what the app does with data, in plain facts that the code and the docs support. It is not a
 * privacy policy and says so. A link to a published document appears only when one exists ([DocumentLinks]).
 */
@Composable
internal fun PrivacyScreen(activity: ComponentActivity) {
    val spacing = Downwind.spacing
    var failed by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(spacing.l),
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Banner(stringResource(R.string.privacy_banner))
        SectionTitle(stringResource(R.string.privacy_device_title))
        Text(stringResource(R.string.privacy_device_text))
        SectionTitle(stringResource(R.string.privacy_network_title))
        Text(stringResource(R.string.privacy_network_intro))
        Bullets(R.string.privacy_net_youtube, R.string.privacy_net_images, R.string.privacy_net_github)
        SectionTitle(stringResource(R.string.privacy_stored_title))
        Bullets(
            R.string.privacy_stored_settings, R.string.privacy_stored_queue,
            R.string.privacy_stored_images, R.string.privacy_stored_files,
        )
        val document = DocumentLinks.privacyPolicy
        if (document == null) Hint(stringResource(R.string.privacy_document_missing))
        else OutlinedButton(onClick = { failed = !open(activity, document) }) { Text(stringResource(R.string.privacy_open_document)) }
        if (failed) Text(stringResource(R.string.about_no_browser))
    }
}

/** A notice that sets a page's status apart: a hairline panel, text in the normal colour, no alarm colour. */
@Composable
internal fun Banner(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.fillMaxWidth()
            .hairlineCard(RoundedCornerShape(Radii.medium))
            .padding(Downwind.spacing.m),
    )
}

@Composable
private fun Bullets(vararg lines: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(Downwind.spacing.s)) {
        lines.forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s)) {
                Text("•")
                Text(stringResource(line), Modifier.weight(1f))
            }
        }
    }
}
