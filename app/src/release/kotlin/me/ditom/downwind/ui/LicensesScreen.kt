package me.ditom.downwind.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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

/**
 * What the project knows about the components in the app and their licenses, with the license texts the app package
 * itself carries. It says plainly that the review is not finished. Nothing here is a legal conclusion.
 */
@Composable
internal fun LicensesScreen(activity: ComponentActivity) {
    val spacing = Downwind.spacing
    var failed by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(spacing.l),
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Banner(stringResource(R.string.licenses_banner))
        SectionTitle(stringResource(R.string.licenses_project_title))
        Text(stringResource(R.string.about_license_text))
        val document = DocumentLinks.licenses
        if (document != null) {
            OutlinedButton(onClick = { failed = !open(activity, document) }) { Text(stringResource(R.string.licenses_open_document)) }
            if (failed) Text(stringResource(R.string.about_no_browser))
        }
        HorizontalDivider(color = Downwind.colors.hairline)
        SectionTitle(stringResource(R.string.licenses_components_title))
        Notices.bundled.forEach { NoticeEntry(it) }
        HorizontalDivider(color = Downwind.colors.hairline)
        SectionTitle(stringResource(R.string.licenses_unreviewed_title))
        Text(stringResource(R.string.licenses_unreviewed_androidx))
        Text(stringResource(R.string.licenses_unreviewed_logo))
    }
}

@Composable
private fun NoticeEntry(notice: Notice) {
    val spacing = Downwind.spacing
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(notice.name, style = MaterialTheme.typography.titleSmall)
        notice.version?.let { Hint(stringResource(R.string.licenses_version, it)) }
        Text(notice.license)
        if (notice.texts.isEmpty()) Hint(stringResource(R.string.licenses_no_text))
        notice.texts.forEach { NoticeTextView(notice, it) }
    }
}

/** A button that shows or hides one license text, read from the app package only while it is open. */
@Composable
private fun NoticeTextView(notice: Notice, text: NoticeText) {
    var open by rememberSaveable("${notice.name}/${text.label}") { mutableStateOf(false) }
    val label = stringResource(if (open) R.string.licenses_hide_text else R.string.licenses_show_text, text.label)
    TextButton(
        onClick = { open = !open },
        contentPadding = PaddingValues(horizontal = 0.dp),
        modifier = Modifier.semantics { contentDescription = "$label, ${notice.name}" },
    ) { Text(label) }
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
