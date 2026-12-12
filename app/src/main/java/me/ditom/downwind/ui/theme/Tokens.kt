package me.ditom.downwind.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.ditom.downwind.DensityChoice
import kotlin.math.roundToInt

/** An interactive target never gets smaller than this, whatever the density. */
internal val MinTouchTarget = 48.dp

/** Density scales visual gaps only. Rounded to whole dp so edges stay crisp. */
internal fun DensityChoice.factor() = when (this) {
    DensityChoice.COMPACT -> 0.85f
    DensityChoice.BALANCED -> 1f
    DensityChoice.SPACIOUS -> 1.15f
}

/** A 4 dp grid. Provisional until reviewed on a device. */
internal class Spacing(private val density: DensityChoice) {
    private fun scaled(base: Int) = (base * density.factor()).roundToInt().dp
    val xs: Dp = scaled(4)
    val s: Dp = scaled(8)
    val m: Dp = scaled(12)
    val l: Dp = scaled(16)
    val xl: Dp = scaled(24)
    val xxl: Dp = scaled(32)

    /*
     * Settings layout, set by density rather than scaled: three clearly different rhythms. Margin around a page,
     * gap between groups, and the extra gap added between rows inside a group. Targets are not affected.
     */
    val page: Dp = when (density) { DensityChoice.COMPACT -> 12.dp; DensityChoice.BALANCED -> 16.dp; DensityChoice.SPACIOUS -> 20.dp }
    val group: Dp = when (density) { DensityChoice.COMPACT -> 12.dp; DensityChoice.BALANCED -> 20.dp; DensityChoice.SPACIOUS -> 28.dp }
    val rowExtra: Dp = when (density) { DensityChoice.COMPACT -> 0.dp; DensityChoice.BALANCED -> 4.dp; DensityChoice.SPACIOUS -> 8.dp }
}

/** Corner radii. Restrained: nothing is a large rounded container. */
internal object Radii {
    val small = 8.dp
    val medium = 12.dp
    val large = 16.dp
    val dock = 24.dp
}

internal object Borders {
    /** Hairline separators and card edges, in place of shadows. */
    val hairline = 1.dp
    /** Control borders and focus rings. */
    val control = 1.dp
    val focus = 2.dp
}

/** Flat by default. Only floating surfaces (dock, panels, popups) carry a soft shadow. */
internal object Elevations {
    val none = 0.dp
    val floating = 4.dp
}
