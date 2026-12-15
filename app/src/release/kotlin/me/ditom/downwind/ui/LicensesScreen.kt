package me.ditom.downwind.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import me.ditom.downwind.ui.theme.MinTouchTarget
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.ditom.downwind.R
import me.ditom.downwind.presentation.Notice
import me.ditom.downwind.presentation.NoticeSource
import me.ditom.downwind.presentation.NoticeText
import me.ditom.downwind.presentation.Notices
import me.ditom.downwind.ui.components.hairlineCard
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.Radii
import me.ditom.downwind.ui.components.ControlShapes
import me.ditom.downwind.ui.components.shapedToggleable

/**
 * What the project knows about the components in the app and their licenses, with the license texts the app package
 * itself carries. It says plainly that the review is not finished and keeps what is recorded apart from what is open.
 * Nothing here is a legal conclusion. The page is the same in every experience profile.
 */
@Composable
internal fun LicensesScreen(activity: ComponentActivity) {
    var failed by rememberSaveable { mutableStateOf(false) }
    val components = Notices.bundled
    val withText = components.count { it.texts.isNotEmpty() }
    DocumentPage(stringResource(R.string.about_license)) {
        InfoPanel {
            PillRow {
                TextPill(stringResource(R.string.document_in_development))
                TextPill(stringResource(R.string.licenses_review_status))
            }
            Text(stringResource(R.string.licenses_banner))
            Hint(stringResource(R.string.licenses_summary, components.size, withText, UNREVIEWED))
        }
        SettingsGroup(stringResource(R.string.about_license_heading)) {
            InfoPanel {
                TextPill(stringResource(R.string.about_license_status))
                Text(stringResource(R.string.about_license_text))
                val document = DocumentLinks.licenses
                if (document != null) {
                    OutlinedButton(onClick = { failed = !open(activity, document) }) {
                        Text(stringResource(R.string.licenses_open_document))
                    }
                    if (failed) Text(stringResource(R.string.about_no_browser))
                }
            }
        }
        SettingsGroup(stringResource(R.string.licenses_components_title)) {
            components.forEach { NoticeEntry(it) }
        }
        SettingsGroup(stringResource(R.string.licenses_unreviewed_title)) {
            Hint(stringResource(R.string.licenses_unreviewed_intro))
            InfoPanel(gap = Downwind.spacing.m) {
                Unreviewed(R.string.licenses_unreviewed_androidx_name, R.string.licenses_unreviewed_androidx)
                Unreviewed(R.string.licenses_unreviewed_logo_name, R.string.licenses_unreviewed_logo)
            }
        }
    }
}

/** The number of areas listed under "Not yet reviewed". */
private const val UNREVIEWED = 2

@Composable
private fun Unreviewed(name: Int, text: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(Downwind.spacing.xs)) {
        Text(stringResource(name), style = MaterialTheme.typography.titleSmall)
        TextPill(stringResource(R.string.licenses_unresolved))
        Text(stringResource(text))
    }
}

/** One component: name and version, the license identifier, whether its text is in the app, and the texts. */
@Composable
private fun NoticeEntry(notice: Notice) {
    InfoPanel(gap = Downwind.spacing.xs) {
        Row(horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s)) {
            Text(notice.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            notice.version?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        PillRow {
            TextPill(notice.identifier)
            TextPill(stringResource(if (notice.texts.isEmpty()) R.string.licenses_text_missing else R.string.licenses_text_included))
        }
        Hint(notice.license)
        notice.texts.forEach { NoticeTextView(notice, it) }
    }
}

/** A row that shows or hides one license text, read from the app package only while it is open. */
@Composable
private fun NoticeTextView(notice: Notice, text: NoticeText) {
    var open by rememberSaveable("${notice.name}/${text.label}") { mutableStateOf(false) }
    val label = stringResource(if (open) R.string.licenses_hide_text else R.string.licenses_show_text, text.label)
    val state = stringResource(if (open) R.string.state_expanded else R.string.state_collapsed)
    RowDivider()
    Row(
        Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
            .shapedToggleable(open, ControlShapes.small, role = Role.Button, onValueChange = { open = it })
            .semantics { contentDescription = "$label, ${notice.name}"; stateDescription = state },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Icon(painterResource(R.drawable.ic_expand), null, Modifier.rotate(if (open) 180f else 0f))
    }
    if (!open) return
    val context = LocalContext.current
    val content by produceState<String?>(null, text) { value = withContext(Dispatchers.IO) { readNotice(context, text.source) } }
    val shown = content
    Text(
        when {
            shown == null -> stringResource(R.string.licenses_loading)
            shown.isEmpty() -> stringResource(R.string.licenses_read_failed)
            else -> shown
        },
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
        modifier = Modifier.fillMaxWidth()
            .hairlineCard(RoundedCornerShape(Radii.small))
            .padding(Downwind.spacing.s),
    )
}

private const val LIMIT = 128 * 1024

/** The text, or an empty string when it cannot be read. Bounded, so a wrong file can not fill memory. */
internal fun readNotice(context: Context, source: NoticeSource): String = runCatching {
    when (source) {
        is NoticeSource.Asset -> context.assets.open(source.path).use { readLimited(it) }
        is NoticeSource.Wheel -> ZipInputStream(context.assets.open("python-wheels.zip")).use { zip ->
            generateSequence { zip.nextEntry }.firstOrNull { it.name == source.entry }?.let { readLimited(zip) } ?: ""
        }
    }
}.getOrDefault("")

private fun readLimited(input: InputStream): String {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (out.size() < LIMIT) {
        val read = input.read(buffer)
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toString(Charsets.UTF_8.name()).trim()
}
