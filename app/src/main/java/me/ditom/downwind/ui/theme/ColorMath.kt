package me.ditom.downwind.ui.theme

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Colour maths on opaque packed ARGB ints. It uses no Android or Compose classes, so JVM tests can check it. */
internal object ColorMath {
    const val BLACK = 0xFF000000.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()

    /** WCAG 2 minimums: body text, and icons and control borders. */
    const val TEXT_CONTRAST = 4.5
    const val COMPONENT_CONTRAST = 3.0

    fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    fun red(c: Int) = (c shr 16) and 0xFF
    fun green(c: Int) = (c shr 8) and 0xFF
    fun blue(c: Int) = c and 0xFF

    private fun channel(v: Int): Double {
        val s = v / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    /** Relative luminance, 0 (black) to 1 (white). */
    fun luminance(c: Int) = 0.2126 * channel(red(c)) + 0.7152 * channel(green(c)) + 0.0722 * channel(blue(c))

    /** Contrast ratio, 1 to 21, in either order. */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** [over] laid on [base] at [amount] (0 to 1). */
    fun mix(base: Int, over: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        fun m(a: Int, b: Int) = (a + (b - a) * t).roundToInt()
        return rgb(m(red(base), red(over)), m(green(base), green(over)), m(blue(base), blue(over)))
    }

    /** Black or white, whichever reads better on [background]. */
    fun readableOn(background: Int) = if (contrast(WHITE, background) >= contrast(BLACK, background)) WHITE else BLACK

    /** Hue 0..360, saturation and lightness 0..1. */
    class Hsl(val h: Float, val s: Float, val l: Float)

    fun toHsl(c: Int): Hsl {
        val r = red(c) / 255f
        val g = green(c) / 255f
        val b = blue(c) / 255f
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val l = (hi + lo) / 2f
        val d = hi - lo
        if (d == 0f) return Hsl(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        val h = when (hi) {
            r -> ((g - b) / d) % 6f
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        } * 60f
        return Hsl((h + 360f) % 360f, s.coerceIn(0f, 1f), l)
    }

    fun fromHsl(h: Float, s: Float, l: Float): Int {
        val hue = ((h % 360f) + 360f) % 360f
        val sat = s.coerceIn(0f, 1f)
        val lig = l.coerceIn(0f, 1f)
        val c = (1f - abs(2f * lig - 1f)) * sat
        val x = c * (1f - abs((hue / 60f) % 2f - 1f))
        val m = lig - c / 2f
        val (r, g, b) = when {
            hue < 60f -> Triple(c, x, 0f)
            hue < 120f -> Triple(x, c, 0f)
            hue < 180f -> Triple(0f, c, x)
            hue < 240f -> Triple(0f, x, c)
            hue < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return rgb(((r + m) * 255f).roundToInt(), ((g + m) * 255f).roundToInt(), ((b + m) * 255f).roundToInt())
    }

    /**
     * The colours of a hue strip, evenly spaced from hue 0 to 360 inclusive. The first and last are the same colour, so
     * the strip has no seam, and every stop uses the same saturation and lightness the hue slider applies.
     */
    fun hueRamp(stops: Int = 7, saturation: Float = 0.72f, lightness: Float = 0.5f): List<Int> =
        List(stops.coerceAtLeast(2)) { fromHsl(360f * it / (stops.coerceAtLeast(2) - 1), saturation, lightness) }

    fun withLightness(c: Int, lightness: Float): Int = toHsl(c).let { fromHsl(it.h, it.s, lightness) }

    fun shiftHue(c: Int, degrees: Float): Int = toHsl(c).let { fromHsl(it.h + degrees, it.s, it.l) }

    /**
     * [color] moved in lightness, the same hue and saturation, until it has at least [minimum] contrast against every
     * colour in [against]. It moves away from the lighter backgrounds toward black and from the darker ones toward white.
     */
    fun ensureContrast(color: Int, minimum: Double, vararg against: Int): Int {
        fun ok(c: Int) = against.all { contrast(c, it) >= minimum }
        if (ok(color)) return color
        val hsl = toHsl(color)
        val towardsBlack = against.map { luminance(it) }.average() > 0.18
        var l = hsl.l
        while (l in 0f..1f) {
            l += if (towardsBlack) -0.005f else 0.005f
            val candidate = fromHsl(hsl.h, hsl.s, l)
            if (ok(candidate)) return candidate
            if (l <= 0f || l >= 1f) break
        }
        return if (towardsBlack) BLACK else WHITE
    }

    /** Only a full six-digit `#RRGGBB` (the `#` is optional) is accepted; anything else is null. */
    fun parseHex(text: String?): Int? {
        val digits = text?.trim()?.removePrefix("#") ?: return null
        if (digits.length != 6 || digits.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
        return 0xFF000000.toInt() or digits.toInt(16)
    }

    fun toHex(c: Int) = "#%02X%02X%02X".format(red(c), green(c), blue(c))
}
