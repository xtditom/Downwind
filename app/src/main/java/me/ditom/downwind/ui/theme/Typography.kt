package me.ditom.downwind.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import me.ditom.downwind.R
import me.ditom.downwind.TypographyChoice

/**
 * The system type scale: Android's own font with firmer weights for hierarchy. Every size is in sp, so the user's
 * font scale applies.
 */
internal val SystemTypography = Typography().let {
    it.copy(
        headlineSmall = it.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = it.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = it.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    )
}

/**
 * Manrope (SIL Open Font License 1.1) from the bundled variable font, one weight axis. Android 8 and later read the
 * axis, which covers this app's minimum of Android 10.
 */
@OptIn(ExperimentalTextApi::class)
private val Manrope = FontFamily(
    listOf(FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(
            R.font.manrope, weight,
            variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
        )
    },
)

/** Downwind type: Manrope for the wordmark, headings and labels; body text stays in the system font. */
private val DownwindTypography = SystemTypography.let {
    it.copy(
        headlineMedium = it.headlineMedium.copy(fontFamily = Manrope, fontWeight = FontWeight.Bold),
        headlineSmall = it.headlineSmall.copy(fontFamily = Manrope, fontWeight = FontWeight.Bold),
        titleLarge = it.titleLarge.copy(fontFamily = Manrope, fontWeight = FontWeight.Bold),
        titleMedium = it.titleMedium.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
        titleSmall = it.titleSmall.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
        labelLarge = it.labelLarge.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
        labelMedium = it.labelMedium.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
    )
}

/**
 * Manrope for body text too. A family of its own, with a regular weight, so that the Downwind choice keeps resolving
 * its weights as before. Characters the bundled subset lacks fall back to the system font.
 */
@OptIn(ExperimentalTextApi::class)
private val ManropeText = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(R.font.manrope, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    },
)

private val ManropeTypography = DownwindTypography.let {
    fun androidx.compose.ui.text.TextStyle.manrope() = copy(fontFamily = ManropeText)
    Typography(
        displayLarge = it.displayLarge.manrope(), displayMedium = it.displayMedium.manrope(),
        displaySmall = it.displaySmall.manrope(), headlineLarge = it.headlineLarge.manrope(),
        headlineMedium = it.headlineMedium.manrope(), headlineSmall = it.headlineSmall.manrope(),
        titleLarge = it.titleLarge.manrope(), titleMedium = it.titleMedium.manrope(),
        titleSmall = it.titleSmall.manrope(), bodyLarge = it.bodyLarge.manrope(),
        bodyMedium = it.bodyMedium.manrope(), bodySmall = it.bodySmall.manrope(),
        labelLarge = it.labelLarge.manrope(), labelMedium = it.labelMedium.manrope(),
        labelSmall = it.labelSmall.manrope(),
    )
}

internal fun typography(choice: TypographyChoice): Typography = when (choice) {
    TypographyChoice.DOWNWIND -> DownwindTypography
    TypographyChoice.MANROPE -> ManropeTypography
    TypographyChoice.SYSTEM -> SystemTypography
}
