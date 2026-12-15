package me.ditom.downwind.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.ditom.downwind.R
import me.ditom.downwind.ui.components.PrimaryButton
import me.ditom.downwind.ui.theme.Downwind

/**
 * Shown once, before the first use ([me.ditom.downwind.presentation.AlphaNotice]). Plain text only, the same in every
 * experience profile, with one button and no option to hide it: it is an acknowledgement, not a setting. It lists every
 * place the app connects to, so it says the same as the Privacy Policy page.
 */
@Composable
internal fun AlphaNoticeScreen(onAccept: () -> Unit) {
    val spacing = Downwind.spacing
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 560.dp).fillMaxSize()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = spacing.xl, vertical = spacing.xl),
                verticalArrangement = Arrangement.spacedBy(spacing.m),
            ) {
                Text(
                    stringResource(R.string.alpha_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Text(stringResource(R.string.alpha_intro))
                Text(stringResource(R.string.alpha_data))
                Text(stringResource(R.string.alpha_rights))
                Hint(stringResource(R.string.alpha_more))
            }
            PrimaryButton(
                stringResource(R.string.alpha_accept),
                onClick = onAccept,
                modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.xl).padding(bottom = spacing.l),
            )
        }
    }
}
