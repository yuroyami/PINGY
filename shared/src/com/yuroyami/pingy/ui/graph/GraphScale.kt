package com.yuroyami.pingy.ui.graph

import com.yuroyami.pingy.GraphStyle
import kotlin.math.pow

/** Turns age and latency into pixels, for one canvas size and one [GraphConfig]. */
internal class GraphScale(config: GraphConfig, val widthPx: Float, val heightPx: Float) {
    val style: GraphStyle = config.style
    val windowMs: Long = config.windowMs
    val roofMs: Int = config.roofMs
    val pxPerMs: Float = widthPx / windowMs.toFloat()

    private val roof = config.roofMs.toFloat().toDouble()
    private val bend = config.curve.toDouble()
    private val straight = config.curve <= 0.001f
    private val fullBend = 1.0 - 2.0.pow(-bend)
    private val pxPerRoofMs = heightPx.toDouble() / roof

    fun xOf(ageMs: Float): Float = widthPx - ageMs * pxPerMs

    /** The height of [ms] above the bottom edge: y = roof * (1 - 2^(-x * curve / roof)), scaled to fit. */
    fun heightOf(ms: Float): Float {
        val x = ms.toDouble().coerceIn(0.0, roof)
        val y = if (straight) x else roof * ((1.0 - 2.0.pow(-x * bend / roof)) / fullBend)
        return (y * pxPerRoofMs).toFloat()
    }
}
