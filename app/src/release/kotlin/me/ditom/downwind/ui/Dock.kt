package me.ditom.downwind.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.ditom.downwind.Primary
import me.ditom.downwind.R
import me.ditom.downwind.background.describe
import me.ditom.downwind.download.ActiveDownload
import me.ditom.downwind.download.StopKind

/** Home, Downloads in the middle, and Extras. [jobs] is how many are running or waiting. */
@Composable
internal fun FloatingDock(
    selected: Primary, jobs: Int, onHome: () -> Unit, onDownloads: () -> Unit, onExtras: () -> Unit,
) {
    Surface(
        Modifier.padding(horizontal = 24.dp, vertical = 8.dp).widthIn(max = 420.dp).fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
    ) {
        Row {
            val item = Modifier.weight(1f)
            DockItem(
                item, stringResource(R.string.nav_home), stringResource(R.string.nav_home), R.drawable.ic_home,
                selected == Primary.HOME, 0, onHome,
            )
            val downloads = stringResource(R.string.nav_downloads)
            DockItem(
                item, downloads,
                if (jobs > 0) pluralStringResource(R.plurals.nav_downloads_jobs, jobs, jobs) else downloads,
                R.drawable.ic_download, selected == Primary.DOWNLOADS, jobs, onDownloads,
            )
            // Extras opens a panel; it is never the selected destination.
            DockItem(
                item, stringResource(R.string.nav_extras), stringResource(R.string.nav_extras),
                R.drawable.ic_extras, null, 0, onExtras,
            )
        }
    }
}

@Composable
private fun DockItem(
    modifier: Modifier, label: String, description: String, icon: Int, selected: Boolean?, jobs: Int,
    onClick: () -> Unit,
) {
    val color = if (selected == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val action = if (selected == null) Modifier.clickable(role = Role.Button, onClick = onClick)
    else Modifier.selectable(selected = selected, role = Role.Tab, onClick = onClick)
    Column(
        modifier.then(action).semantics(mergeDescendants = true) { contentDescription = description }
            .heightIn(min = 56.dp).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(Modifier.clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
            // The selected destination has a filled shape behind its icon, so colour is not the only mark.
            val mark = if (selected == true) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
            Box(Modifier.background(mark, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 2.dp)) {
                NavigationIcon(icon, jobs)
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
        }
    }
}

@Composable
private fun NavigationIcon(icon: Int, jobs: Int) {
    BadgedBox(badge = { if (jobs > 0) Badge { Text("$jobs") } }) {
        Icon(painterResource(icon), contentDescription = null)
    }
}

/** The same three items for wide and landscape windows. */
@Composable
internal fun SideDock(
    selected: Primary, jobs: Int, onHome: () -> Unit, onDownloads: () -> Unit, onExtras: () -> Unit,
) {
    NavigationRail {
        NavigationRailItem(
            selected = selected == Primary.HOME,
            onClick = onHome,
            icon = { NavigationIcon(R.drawable.ic_home, 0) },
            label = { Text(stringResource(R.string.nav_home)) },
        )
        val downloads = if (jobs > 0) pluralStringResource(R.plurals.nav_downloads_jobs, jobs, jobs)
        else stringResource(R.string.nav_downloads)
        NavigationRailItem(
            selected = selected == Primary.DOWNLOADS,
            onClick = onDownloads,
            modifier = Modifier.semantics { contentDescription = downloads },
            icon = { NavigationIcon(R.drawable.ic_download, jobs) },
            label = { Text(stringResource(R.string.nav_downloads), maxLines = 1) },
        )
        NavigationRailItem(
            selected = false,
            onClick = onExtras,
            icon = { NavigationIcon(R.drawable.ic_extras, 0) },
            label = { Text(stringResource(R.string.nav_extras)) },
        )
    }
}

/** The running job in two lines. Shown only while there is one; it opens the queue. */
@Composable
internal fun ActiveDownloadStrip(active: ActiveDownload, onOpen: () -> Unit) {
    val progress = active.describe(LocalContext.current)
    val text = when (active.stopping) {
        null -> progress.text
        StopKind.PAUSE -> stringResource(R.string.strip_pausing)
        else -> stringResource(R.string.strip_cancelling)
    }
    Surface(
        Modifier.padding(horizontal = 24.dp).widthIn(max = 420.dp).fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 2.dp,
    ) {
        Column(
            Modifier.clickable(onClickLabel = stringResource(R.string.strip_open), onClick = onOpen)
                .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(active.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val fraction = progress.fraction?.takeIf { active.stopping == null }
            if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        }
    }
}
