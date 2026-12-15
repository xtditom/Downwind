package me.ditom.downwind.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import me.ditom.downwind.Primary
import me.ditom.downwind.R
import me.ditom.downwind.download.ActiveDownload
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.StopKind
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.animates
import me.ditom.downwind.presentation.progressFacts
import me.ditom.downwind.presentation.ProgressPart
import me.ditom.downwind.presentation.progressParts
import me.ditom.downwind.presentation.queueBadge
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.presentation.travels
import me.ditom.downwind.ui.components.frosted
import me.ditom.downwind.ui.components.hairlineCard
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.theme.Radii
import me.ditom.downwind.ui.components.ControlShapes
import me.ditom.downwind.ui.components.Feedback
import me.ditom.downwind.ui.components.shapedClickable

private val RailItemHeight = 72.dp
private const val DESTINATIONS = 3

/** What the dock does. Extras opens a panel and is never the selected destination. */
internal class DockActions(
    val onHome: () -> Unit,
    val onDownloads: () -> Unit,
    val onExtras: () -> Unit,
    /** Where focus returns when the Extras panel closes. */
    val extrasFocus: FocusRequester,
)

/**
 * The AeroFlow dock: a translucent floating surface whose selection marker stretches toward the chosen destination
 * (its far edge leads, its near edge follows) and settles, while the icon lifts. [jobs] is how many downloads are
 * running or waiting.
 */
@Composable
internal fun FloatingDock(selected: Primary, jobs: Int, actions: DockActions, labels: Boolean) {
    DockBody(
        horizontal = true, selected = selected, jobs = jobs, actions = actions, labels = labels,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).widthIn(max = 420.dp).fillMaxWidth()
            .frosted(RoundedCornerShape(Radii.dock)),
    )
}

/** The same dock, upright, for wide and landscape windows. */
@Composable
internal fun SideDock(selected: Primary, jobs: Int, actions: DockActions, labels: Boolean) {
    DockBody(
        horizontal = false, selected = selected, jobs = jobs, actions = actions, labels = labels,
        modifier = Modifier.padding(8.dp).width(80.dp).frosted(RoundedCornerShape(Radii.dock)),
    )
}

@Composable
private fun DockBody(
    horizontal: Boolean, selected: Primary, jobs: Int, actions: DockActions, labels: Boolean, modifier: Modifier,
) {
    val motion = LocalExperience.current.motion
    val scheme = MaterialTheme.colorScheme
    val colors = Downwind.colors
    val index = selected.ordinal
    // The marker's two ends move on different springs; which one leads depends on the direction of travel.
    val start = remember { Animatable(index.toFloat()) }
    val end = remember { Animatable(index + 1f) }
    LaunchedEffect(index, motion.travels) {
        if (!motion.travels) {
            start.snapTo(index.toFloat())
            end.snapTo(index + 1f)
        } else {
            val forward = index + 1f > end.value
            val quick = spring<Float>(dampingRatio = 0.85f, stiffness = 1000f)
            val slow = spring<Float>(dampingRatio = 0.8f, stiffness = 420f)
            coroutineScope {
                launch { start.animateTo(index.toFloat(), if (forward) slow else quick) }
                launch { end.animateTo(index + 1f, if (forward) quick else slow) }
            }
        }
    }
    // Reduced motion fades the marker in place; with motion off it simply changes.
    val fade = DESTINATIONS.let { count ->
        List(count) { slot ->
            animateFloatAsState(
                if (slot == index) 1f else 0f,
                if (motion == MotionLevel.REDUCED) tween(motionMillis(MotionTokens.NAVIGATION_INDICATOR, motion)) else snap(),
                label = "dockFade",
            )
        }
    }
    val marker: DrawScope.() -> Unit = {
        val along = (if (horizontal) size.width else size.height) / DESTINATIONS
        val inset = 6.dp.toPx()
        fun draw(from: Float, to: Float, alpha: Float) {
            if (alpha <= 0f) return
            val topLeft = if (horizontal) Offset(from * along + inset, inset) else Offset(inset, from * along + inset)
            val length = (to - from) * along - 2 * inset
            val box = if (horizontal) Size(length, size.height - 2 * inset) else Size(size.width - 2 * inset, length)
            val corner = CornerRadius(Radii.large.toPx())
            // A neutral lift, a touch of accent from the top when gradients are on, and an accent hairline.
            drawRoundRect(scheme.onSurface.copy(alpha = 0.09f), topLeft, box, corner, alpha = alpha)
            if (colors.gradients) {
                drawRoundRect(
                    Brush.verticalGradient(
                        listOf(scheme.primary.copy(alpha = 0.22f), colors.accentGradientEnd.copy(alpha = 0f)),
                        startY = topLeft.y, endY = topLeft.y + box.height,
                    ),
                    topLeft, box, corner, alpha = alpha,
                )
            }
            drawRoundRect(scheme.primary.copy(alpha = 0.55f), topLeft, box, corner, style = Stroke(1.dp.toPx()), alpha = alpha)
        }
        if (motion.travels) draw(start.value, end.value, 1f)
        else fade.forEachIndexed { slot, alpha -> draw(slot.toFloat(), slot + 1f, alpha.value) }
    }
    // Very large text leaves no room for the words; spoken names are there either way.
    val labelled = labels && LocalDensity.current.fontScale < 1.5f
    val items: @Composable (Modifier) -> Unit = { slot ->
        val home = stringResource(R.string.nav_home)
        val downloads = stringResource(R.string.nav_downloads)
        DockItem(slot, home, home, R.drawable.ic_home, selected == Primary.HOME, 0, labelled, null, actions.onHome)
        DockItem(
            slot, downloads,
            if (jobs > 0) pluralStringResource(R.plurals.nav_downloads_jobs, jobs, jobs) else downloads,
            R.drawable.ic_download, selected == Primary.DOWNLOADS, jobs, labelled, null, actions.onDownloads,
        )
        val extras = stringResource(R.string.nav_extras)
        DockItem(slot, extras, extras, R.drawable.ic_extras, null, 0, labelled, actions.extrasFocus, actions.onExtras)
    }
    if (horizontal) Row(modifier.drawBehind(marker)) { items(Modifier.weight(1f)) }
    else Column(modifier.drawBehind(marker)) { items(Modifier.fillMaxWidth().height(RailItemHeight)) }
}

@Composable
private fun DockItem(
    modifier: Modifier,
    label: String,
    description: String,
    icon: Int,
    selected: Boolean?,
    jobs: Int,
    showLabel: Boolean,
    focus: FocusRequester?,
    onClick: () -> Unit,
) {
    val motion = LocalExperience.current.motion
    val scheme = MaterialTheme.colorScheme
    val tint = if (selected == true) scheme.onSurface else scheme.onSurfaceVariant
    val lift by animateFloatAsState(
        if (selected == true && motion.travels) 1f else 0f,
        if (motion.travels) tween(motionMillis(MotionTokens.NAVIGATION_INDICATOR, motion)) else snap(),
        label = "lift",
    )
    // A new download nudges the Downloads icon down once; it never loops.
    val nudge = remember { Animatable(0f) }
    var seen by remember { mutableIntStateOf(jobs) }
    LaunchedEffect(jobs) {
        if (jobs > seen && motion.travels) {
            nudge.animateTo(1f, tween(110))
            nudge.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = 380f))
        }
        seen = jobs
    }
    // The press and focus feedback is the marker's own shape (its inset and corner), so the dock never shows a rectangle.
    val source = remember { MutableInteractionSource() }
    val feedback = Feedback(ControlShapes.large, inset = 6.dp)
    val action = if (selected == null) {
        Modifier.clickable(interactionSource = source, indication = feedback, role = Role.Button, onClick = onClick)
    } else {
        Modifier.selectable(selected = selected, interactionSource = source, indication = feedback, role = Role.Tab, onClick = onClick)
    }
    Column(
        // The size comes first, so the touch area and the semantics bounds are the whole 56 dp cell.
        modifier.heightIn(min = 56.dp)
            .then(if (focus != null) Modifier.focusRequester(focus).focusable(interactionSource = source) else Modifier)
            .then(action)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(Modifier.clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.graphicsLayer { translationY = (-2.dp.toPx() * lift) + (5.dp.toPx() * nudge.value) },
            ) {
                Icon(painterResource(icon), contentDescription = null, tint = tint)
                if (jobs > 0) Badge(jobs, Modifier.align(Alignment.TopEnd).graphicsLayer { translationX = 10.dp.toPx(); translationY = -6.dp.toPx() })
            }
            if (showLabel) Text(
                label, style = MaterialTheme.typography.labelMedium, color = tint,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
            )
        }
    }
}

/** The count of running or waiting downloads: the accent fill with its label colour, a number as well as a mark. */
@Composable
private fun Badge(count: Int, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier.heightIn(min = 18.dp).widthIn(min = 18.dp)
            .drawBehind { drawRoundRect(scheme.primary, cornerRadius = CornerRadius(size.height / 2)) }
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (count > 99) "99+" else "$count",
            style = MaterialTheme.typography.labelSmall, color = scheme.onPrimary, maxLines = 1,
        )
    }
}

/**
 * The running job: its title, what it is doing and its real progress. Shown only while there is one and the queue itself
 * is not on screen. The figures follow the profile exactly as the queue card's progress line does. [merging] is whether
 * the job joins two streams.
 */
@Composable
internal fun ActiveDownloadStrip(active: ActiveDownload, merging: Boolean, others: Int, onOpen: () -> Unit) {
    val progress = progressFacts(active)
    val text = when (active.stopping) {
        null -> {
            val badge = queueBadge(JobPhase.QUEUED, running = true, stopping = false, active.update?.stage, merging)
            // The badge already names the stage, so the strip leaves it out of the figures.
            val parts = progressParts(progress, LocalExperience.current.profile).filter { it != ProgressPart.STAGE }
            val figures = progressText(parts, progress, merging)
            listOf(stringResource(badge.label), figures).filter { it.isNotEmpty() }.joinToString(" · ")
        }
        StopKind.PAUSE -> stringResource(R.string.strip_pausing)
        else -> stringResource(R.string.strip_cancelling)
    }
    Column(
        Modifier.padding(horizontal = 24.dp, vertical = 4.dp).widthIn(max = 420.dp).fillMaxWidth()
            .hairlineCard(RoundedCornerShape(Radii.large))
            .shapedClickable(ControlShapes.large, onClickLabel = stringResource(R.string.strip_open), onClick = onOpen)
            .heightIn(min = MinTouchTarget).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                active.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (others > 0) {
                // The strip shows the job that has run longest; the count says that others run too.
                val more = pluralStringResource(R.plurals.strip_more_running, others, others)
                Text(
                    "+$others", style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = more },
                )
            }
        }
        Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val fraction = progress.fraction?.takeIf { active.stopping == null }
        if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    }
}
