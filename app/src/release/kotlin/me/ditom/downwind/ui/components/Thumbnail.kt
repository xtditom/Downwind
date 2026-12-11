package me.ditom.downwind.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import me.ditom.downwind.R
import me.ditom.downwind.engine.YouTubeThumbnails
import me.ditom.downwind.presentation.animates
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.thumbnails.Thumbnails
import me.ditom.downwind.ui.LocalExperience
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.theme.Radii

/** Whether the user allows video pictures. Screens leave the picture box out entirely when it is off. */
internal val LocalThumbnailsEnabled = staticCompositionLocalOf { true }

/**
 * A video's picture in a fixed 16:9 box. The placeholder is neutral and stays when there is no picture (offline, not
 * available, blocked); the picture fades in when it arrives. It is decorative: the title carries the meaning. The
 * image comes from the bounded store, only while this is composed.
 */
@Composable
internal fun Thumbnail(videoId: String?, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radii.small)
    val context = LocalContext.current
    val motion = LocalExperience.current.motion
    val source = YouTubeThumbnails.forVideo(videoId)
    val image by produceState(source?.let { Thumbnails.get(context).cached(it.key) }, source?.key) {
        if (source != null && value == null) value = Thumbnails.get(context).load(source)
    }
    val alpha by animateFloatAsState(
        if (image != null) 1f else 0f,
        if (motion.animates) tween(motionMillis(MotionTokens.METADATA_APPEAR, motion)) else snap(),
        label = "thumbnail",
    )
    Box(
        modifier.aspectRatio(16f / 9f).clip(shape).background(scheme.surfaceVariant)
            .border(Borders.hairline, Downwind.colors.hairline, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_download), null, Modifier.size(22.dp).alpha(0.35f), tint = scheme.onSurfaceVariant)
        image?.let {
            Image(
                it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().alpha(alpha),
            )
        }
    }
}
