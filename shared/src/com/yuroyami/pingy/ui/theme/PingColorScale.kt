package com.yuroyami.pingy.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

/** The scale ends here. A slower reply has the colour of this one. */
const val PING_COLOR_MAX_MS = 2_000

/**
 * The colour of a round trip of [ms] milliseconds, everywhere in the app.
 *
 * Up to 10 ms ocean blue, 40 ms teal, 200 ms yellow-green, 650 ms orange, 1 s magenta, 2 s deep
 * purple. The hue follows log(ms), because people feel latency that way.
 */
fun pingColor(ms: Int): Color {
    val clamped = ms.coerceIn(0, PING_COLOR_MAX_MS)
    val t = if (clamped <= 1) 0.0
            else (log10(clamped.toDouble()) / log10(PING_COLOR_MAX_MS.toDouble())).coerceIn(0.0, 1.0)
    val hue = when {
        t <= 0.50 -> between(t, 0.00, 225.0, 0.50, 165.0)
        t <= 0.70 -> between(t, 0.50, 165.0, 0.70, 95.0)
        t <= 0.85 -> between(t, 0.70, 95.0, 0.85, 25.0)
        else -> between(t, 0.85, 25.0, 1.00, -60.0)
    }
    // Brightness peaks near yellow, so the warning zone never turns olive.
    val brightness = if (t <= 0.70) 0.65 + (t / 0.70) * 0.35 else 1.00 - ((t - 0.70) / 0.30) * 0.50
    return hsvColor((hue + 360.0) % 360.0, 0.88, brightness)
}

private fun between(x: Double, x0: Double, y0: Double, x1: Double, y1: Double): Double =
    y0 + (x - x0) / (x1 - x0) * (y1 - y0)

/** [hue] is in degrees, 0 until 360. [saturation] and [brightness] go from 0 to 1. */
private fun hsvColor(hue: Double, saturation: Double, brightness: Double): Color {
    val chroma = brightness * saturation
    val sector = hue / 60.0
    val second = chroma * (1.0 - abs(sector % 2.0 - 1.0))
    val base = brightness - chroma
    fun color(r: Double, g: Double, b: Double) = Color(
        red = (r + base).toFloat().coerceIn(0f, 1f),
        green = (g + base).toFloat().coerceIn(0f, 1f),
        blue = (b + base).toFloat().coerceIn(0f, 1f),
    )
    return when {
        sector < 1.0 -> color(chroma, second, 0.0)
        sector < 2.0 -> color(second, chroma, 0.0)
        sector < 3.0 -> color(0.0, chroma, second)
        sector < 4.0 -> color(0.0, second, chroma)
        sector < 5.0 -> color(second, 0.0, chroma)
        else -> color(chroma, 0.0, second)
    }
}

/** WCAG minimum for normal-size body text. */
private const val MIN_TEXT_CONTRAST = 4.5

/** WCAG relative luminance of an sRGB colour. */
internal fun luminance(c: Color): Double {
    fun channel(v: Float): Double {
        val d = v.toDouble()
        return if (d <= 0.04045) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
}

/** WCAG contrast ratio between two opaque colours, from 1 to 21. */
internal fun contrastRatio(a: Color, b: Color): Double {
    val la = luminance(a)
    val lb = luminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

/**
 * [pingColor], made just light enough to read as text on [surface].
 *
 * The scale is dark at both ends. That is right for bars and wrong for a number.
 */
internal fun readablePingColor(ms: Int, surface: Color = CockpitColors.statsDeck): Color {
    val base = pingColor(ms)
    if (contrastRatio(base, surface) >= MIN_TEXT_CONTRAST) return base
    var t = 0.05f
    while (t < 1f) {
        val candidate = lerp(base, Color.White, t)
        if (contrastRatio(candidate, surface) >= MIN_TEXT_CONTRAST) return candidate
        t += 0.05f
    }
    return Color.White
}

/** Packet loss on the latency scale: none is teal, 5% and more is magenta. */
internal fun lossColor(percent: Float): Color = readablePingColor(
    when {
        percent <= 0.05f -> 40
        percent < 1f -> 300
        percent < 5f -> 650
        else -> 1_200
    },
)
