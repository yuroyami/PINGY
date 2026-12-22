package com.yuroyami.pingy.ui.graph

import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Turns packed sRGB into Oklab and back, without an object per colour.
 *
 * Oklab is the colour space in which Compose mixes two colours. White is (1, 0, 0) in it.
 */
internal object Oklab {
    /** Enough steps for an error below one of 255, also in the darkest channel. */
    private const val STEPS = 4_096

    private val linear = FloatArray(256) {
        val encoded = it / 255.0
        (if (encoded <= 0.04045) encoded / 12.92 else ((encoded + 0.055) / 1.055).pow(2.4)).toFloat()
    }

    private val encoded = IntArray(STEPS + 1) {
        val linear = it.toDouble() / STEPS
        val encoded = if (linear <= 0.0031308) linear * 12.92 else 1.055 * linear.pow(1 / 2.4) - 0.055
        (encoded * 255).roundToInt()
    }

    /** Writes the three coordinates of [argb] into [l], [a] and [b] at [index]. */
    fun fromArgb(argb: Int, l: FloatArray, a: FloatArray, b: FloatArray, index: Int) {
        val red = linear[argb shr 16 and 0xFF]
        val green = linear[argb shr 8 and 0xFF]
        val blue = linear[argb and 0xFF]
        val long = cbrt(0.41222146f * red + 0.53633255f * green + 0.051445995f * blue)
        val medium = cbrt(0.2119035f * red + 0.6806995f * green + 0.10739696f * blue)
        val short = cbrt(0.08830246f * red + 0.28171885f * green + 0.6299787f * blue)
        l[index] = 0.21045426f * long + 0.7936178f * medium - 0.004072047f * short
        a[index] = 1.9779985f * long - 2.4285922f * medium + 0.4505937f * short
        b[index] = 0.025904037f * long + 0.78277177f * medium - 0.80867577f * short
    }

    /** The opaque colour at ([l], [a], [b]). */
    fun toArgb(l: Float, a: Float, b: Float): Int {
        val longRoot = l + 0.39633778f * a + 0.21580376f * b
        val mediumRoot = l - 0.105561346f * a - 0.06385417f * b
        val shortRoot = l - 0.08948418f * a - 1.2914855f * b
        val long = longRoot * longRoot * longRoot
        val medium = mediumRoot * mediumRoot * mediumRoot
        val short = shortRoot * shortRoot * shortRoot
        val red = encode(4.0767417f * long - 3.3077116f * medium + 0.23096993f * short)
        val green = encode(-1.268438f * long + 2.6097574f * medium - 0.34131938f * short)
        val blue = encode(-0.0041960863f * long - 0.7034186f * medium + 1.7076147f * short)
        return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
    }

    private fun encode(linear: Float): Int = encoded[(linear.coerceIn(0f, 1f) * STEPS + 0.5f).toInt()]
}
