package me.ditom.downwind.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.net.toUri
import kotlin.math.roundToInt
import me.ditom.downwind.AboutSection
import me.ditom.downwind.R
import me.ditom.downwind.presentation.travels
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget

internal val AboutSection.title
    get() = when (this) {
        AboutSection.PRIVACY -> R.string.about_privacy
        AboutSection.LICENSE -> R.string.about_license
        AboutSection.SOURCE -> R.string.about_source
    }

/**
 * The project and the app, plainly: name, version, status, the license position, two pages of their own (Privacy
 * Policy, Licenses) and the link to the public source. No logo here; the logo lives in Extras only.
 */
@Composable
internal fun AboutScreen(
    activity: ComponentActivity,
    requested: AboutSection?,
    onShown: () -> Unit,
    onPrivacy: () -> Unit,
    onLicenses: () -> Unit,
) {
    val spacing = Downwind.spacing
    var failed by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val motion = LocalExperience.current.motion
    var sourceTop by remember { mutableIntStateOf(0) }
    val sourceFocus = remember { FocusRequester() }
    // Source code from Extras scrolls to the link and moves accessibility focus to its heading.
    LaunchedEffect(requested) {
        if (requested == null) return@LaunchedEffect
        withFrameNanos { }
        if (requested == AboutSection.SOURCE) {
            if (motion.travels) scroll.animateScrollTo(sourceTop) else scroll.scrollTo(sourceTop)
            runCatching { sourceFocus.requestFocus() }
        }
        onShown()
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(spacing.l),
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Text(
            stringResource(R.string.product_name), style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(stringResource(R.string.extras_version, rememberVersion(activity)))
            Text(stringResource(R.string.about_status))
        }
        Hint(stringResource(R.string.about_summary))
        HorizontalDivider(color = Downwind.colors.hairline)
        AboutRow(stringResource(R.string.about_privacy), stringResource(R.string.about_privacy_hint), onPrivacy)
        AboutRow(stringResource(R.string.about_license), stringResource(R.string.about_licenses_hint), onLicenses)
        HorizontalDivider(color = Downwind.colors.hairline)
        SectionTitle(stringResource(R.string.about_license_heading))
        Text(stringResource(R.string.about_license_text))
        HorizontalDivider(color = Downwind.colors.hairline)
        Column(
            Modifier.onGloballyPositioned { sourceTop = it.positionInParent().y.roundToInt() },
            verticalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            Text(
                stringResource(R.string.about_source), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.focusRequester(sourceFocus).focusable().semantics { heading() },
            )
            Text(stringResource(R.string.about_source_text))
            Hint(DocumentLinks.REPOSITORY)
            OutlinedButton(onClick = {
                failed = !open(activity, DocumentLinks.REPOSITORY)
            }) { Text(stringResource(R.string.about_open_source)) }
            if (failed) Text(stringResource(R.string.about_no_browser))
        }
    }
}

/** A row that opens a page of its own: the title, one line about it and a chevron. At least 48 dp tall. */
@Composable
private fun AboutRow(title: String, hint: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.m),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Downwind.spacing.xs)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Hint(hint)
        }
        Icon(painterResource(R.drawable.ic_expand), null, Modifier.rotate(-90f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Opens a web address in the user's browser; false when no app can. */
internal fun open(activity: ComponentActivity, address: String): Boolean = try {
    activity.startActivity(Intent(Intent.ACTION_VIEW, address.toUri()))
    true
} catch (_: ActivityNotFoundException) {
    false
}
