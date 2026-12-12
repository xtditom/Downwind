package me.ditom.downwind.ui

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.ditom.downwind.R
import me.ditom.downwind.presentation.ORDINARY_NOTICE_MILLIS
import me.ditom.downwind.presentation.TimedNotice
import me.ditom.downwind.presentation.noticeMillis
import me.ditom.downwind.presentation.showsCountdown
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.Radii

/**
 * A short, passing notice above the dock and the active-download strip, with a thin line that runs down as its time
 * does. It lasts [ORDINARY_NOTICE_MILLIS] or what the user's accessibility timeout asks for, whichever is longer; an
 * important notice has no time and waits for Dismiss. With animations off the line is not drawn and the time simply
 * runs out. It is announced politely and never takes focus.
 */
@Composable
internal fun NoticeBar(notice: TimedNotice?, onEnded: (Long) -> Unit, modifier: Modifier = Modifier) {
    if (notice == null) return
    val context = LocalContext.current
    val motion = LocalExperience.current.motion
    val recommended = remember(context) {
        context.getSystemService(AccessibilityManager::class.java)
            ?.getRecommendedTimeoutMillis(ORDINARY_NOTICE_MILLIS.toInt(), AccessibilityManager.FLAG_CONTENT_TEXT)?.toLong()
    }
    val millis = noticeMillis(notice.kind, recommended)
    val remaining = remember(notice.serial) { Animatable(1f) }
    val countdown = showsCountdown(motion)
    LaunchedEffect(notice.serial, countdown) {
        if (millis == null) return@LaunchedEffect
        if (countdown) remaining.animateTo(0f, tween(millis.toInt(), easing = LinearEasing)) else delay(millis)
        onEnded(notice.serial)
    }
    val shape = RoundedCornerShape(Radii.medium)
    Box(modifier.fillMaxWidth().padding(horizontal = Downwind.spacing.l, vertical = Downwind.spacing.s)) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
                .border(Borders.hairline, Downwind.colors.hairline, shape),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = Downwind.spacing.l, end = Downwind.spacing.xs),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.s),
            ) {
                Text(
                    notice.text, Modifier.weight(1f).padding(vertical = Downwind.spacing.s).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { onEnded(notice.serial) }) {
                    Text(stringResource(R.string.home_notice_dismiss), color = Downwind.colors.accentStrong)
                }
            }
            if (millis != null && countdown) {
                Box(Modifier.fillMaxWidth().height(2.dp)) {
                    Box(Modifier.fillMaxWidth(remaining.value).height(2.dp).background(Downwind.colors.accentStrong))
                }
            }
        }
    }
}
