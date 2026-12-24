package me.ditom.downwind.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import kotlin.math.roundToInt
import me.ditom.downwind.AboutSection
import me.ditom.downwind.R
import me.ditom.downwind.presentation.travels
import me.ditom.downwind.ui.components.hairlineCard
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.Radii

internal val AboutSection.title
    get() = when (this) {
        AboutSection.PRIVACY -> R.string.about_privacy
        AboutSection.LICENSE -> R.string.about_license
        AboutSection.SOURCE -> R.string.about_source
    }

/**
 * The project and the app, the same in every experience profile: the product identity, the two transparency pages
 * (Privacy Policy, Licenses), the license position and the link to the public source. No logo here; the logo lives in
 * Extras only. Nothing on this page reads the profile.
 */
@Composable
internal fun AboutScreen(
    activity: ComponentActivity,
    requested: AboutSection?,
    onShown: () -> Unit,
    onPrivacy: () -> Unit,
    onLicenses: () -> Unit,
    onUpdates: () -> Unit,
) {
    var failed by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val motion = LocalExperience.current.motion
    // Where the source row is, measured from the header, so scrolling to it does not depend on the screen size.
    var headerY by remember { mutableFloatStateOf(0f) }
    var sourceY by remember { mutableFloatStateOf(0f) }
    val sourceFocus = remember { FocusRequester() }
    // Source code from Extras scrolls to the link and moves accessibility focus to it.
    LaunchedEffect(requested) {
        if (requested == null) return@LaunchedEffect
        withFrameNanos { }
        if (requested == AboutSection.SOURCE) {
            val target = (sourceY - headerY).roundToInt().coerceAtLeast(0)
            if (motion.travels) scroll.animateScrollTo(target) else scroll.scrollTo(target)
            runCatching { sourceFocus.requestFocus() }
        }
        onShown()
    }
    DocumentPage(stringResource(R.string.nav_about), scroll) {
        IdentityHeader(
            version = rememberVersion(activity),
            released = rememberReleaseDate(activity),
            modifier = Modifier.onGloballyPositioned { headerY = it.positionInWindow().y },
        )
        RowGroup {
            val updates = stringResource(R.string.update_title)
            LinkRow(
                icon = R.drawable.ic_status_app, title = updates,
                text = stringResource(R.string.update_about_hint),
                description = updates, trailing = R.drawable.ic_chevron_right,
                onClick = onUpdates,
            )
        }
        SettingsGroup(stringResource(R.string.about_group_transparency)) {
            RowGroup {
                val privacy = stringResource(R.string.about_privacy)
                val privacyStatus = stringResource(R.string.about_privacy_status)
                LinkRow(
                    icon = R.drawable.ic_about_privacy, title = privacy,
                    text = stringResource(R.string.about_privacy_hint),
                    description = "$privacy, $privacyStatus", trailing = R.drawable.ic_chevron_right,
                    onClick = onPrivacy, status = privacyStatus,
                )
                RowDivider()
                val licenses = stringResource(R.string.about_license)
                val licensesStatus = stringResource(R.string.about_licenses_status)
                LinkRow(
                    icon = R.drawable.ic_about_licenses, title = licenses,
                    text = stringResource(R.string.about_licenses_hint),
                    description = "$licenses, $licensesStatus", trailing = R.drawable.ic_chevron_right,
                    onClick = onLicenses, status = licensesStatus,
                )
            }
        }
        SettingsGroup(stringResource(R.string.about_group_project)) {
            InfoPanel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s)) {
                    Text(
                        stringResource(R.string.about_license_heading), style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    TextPill(stringResource(R.string.about_license_status))
                }
                Text(stringResource(R.string.about_license_text))
            }
            RowGroup {
                val source = stringResource(R.string.about_source)
                val repository = DocumentLinks.REPOSITORY.removePrefix("https://github.com/")
                LinkRow(
                    icon = R.drawable.ic_about_source, title = source, text = repository,
                    description = stringResource(R.string.about_source_description, source, repository),
                    trailing = R.drawable.ic_open_external,
                    onClick = { failed = !open(activity, DocumentLinks.REPOSITORY) },
                    modifier = Modifier.focusRequester(sourceFocus)
                        .onGloballyPositioned { sourceY = it.positionInWindow().y },
                )
            }
            if (failed) Text(stringResource(R.string.about_no_browser))
        }
    }
}

/**
 * The name set in two weights, Downwind over Media Downloader, on a hairline panel with a few wind lines at its edge. The
 * heading reads as the full product name for a screen reader. The lines are decoration: they carry no meaning and are drawn
 * faint enough that the text keeps its contrast over them.
 */
@Composable
private fun IdentityHeader(version: String, released: String?, modifier: Modifier = Modifier) {
    val spacing = Downwind.spacing
    val brand = stringResource(R.string.brand_wordmark)
    val product = stringResource(R.string.product_name)
    val tail = product.removePrefix(brand).trim()
    val accent = Downwind.colors.accentStrong
    val shape = RoundedCornerShape(Radii.large)
    Box(modifier.fillMaxWidth().hairlineCard(shape)) {
        WindLines(accent, Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().padding(spacing.l), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
            Column(
                Modifier.semantics(mergeDescendants = true) { heading(); contentDescription = product },
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    brand, style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = (-0.5).sp),
                    modifier = Modifier.clearAndSetSemantics { },
                )
                Text(
                    tail, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Normal, letterSpacing = 1.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
            PillRow {
                TextPill(stringResource(R.string.extras_version, version))
                TextPill(stringResource(R.string.about_status).trimEnd('.'))
                if (released != null) TextPill(stringResource(R.string.about_released, released))
            }
            Text(stringResource(R.string.about_summary), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Three flowing strokes that fade out toward the left, behind the identity text. Decoration only. */
@Composable
private fun WindLines(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = 2.dp.toPx()
        listOf(0.22f to 0.45f, 0.34f to 0.30f, 0.46f to 0.18f).forEachIndexed { index, (y, alpha) ->
            val top = h * y
            val path = Path().apply {
                moveTo(w * 0.60f, top + index * 6.dp.toPx())
                cubicTo(w * 0.72f, top - 14.dp.toPx(), w * 0.85f, top + 22.dp.toPx(), w * 1.02f, top - 6.dp.toPx())
            }
            drawPath(path, color.copy(alpha = alpha), style = Stroke(width = stroke, cap = StrokeCap.Round))
            // A small curl at the end of the strongest line, as a gust turning over.
            if (index == 0) drawCircle(
                color.copy(alpha = alpha), radius = 3.dp.toPx(), center = Offset(w * 0.93f, top + 6.dp.toPx()),
                style = Stroke(width = stroke),
            )
        }
    }
}

/** Opens a web address in the user's browser; false when no app can. */
internal fun open(activity: ComponentActivity, address: String): Boolean = try {
    activity.startActivity(Intent(Intent.ACTION_VIEW, address.toUri()))
    true
} catch (_: ActivityNotFoundException) {
    false
}
