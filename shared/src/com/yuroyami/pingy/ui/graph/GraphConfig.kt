package com.yuroyami.pingy.ui.graph

import androidx.compose.runtime.Immutable
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.probe.Pacing

/** What the settings deck decides about one graph. */
@Immutable
internal data class GraphConfig(
    val style: GraphStyle,
    /** The latency at the top of the canvas. A slower reply has the full height. */
    val roofMs: Int,
    /** How much the height scale favours fast replies. 0 is a straight scale. */
    val curve: Float,
    val timeframeMs: Long,
) {
    /** The time across the canvas. A waiting probe always fits in it until its deadline. */
    val windowMs: Long get() = timeframeMs.coerceAtLeast(Pacing.TIMEOUT_MS.toLong())
}

/** Drawing rules that change pixels. Each one is off until its new picture is approved. */
@Immutable
internal data class GraphRules(
    /** Samples share a slot by the time they were sent, so groups do not change while they scroll. */
    val timeBuckets: Boolean = false,
    /** Heights use the measured latency and not whole milliseconds. */
    val floatLevel: Boolean = false,
    /** Positions use microseconds and not whole milliseconds. */
    val exactAges: Boolean = false,
    /** The finger picks the bar under it. When off, it picks the bar whose start is nearest. */
    val containmentPick: Boolean = true,
    /** A panel that opens while it is paused shows the statistics of its graph. When off, it shows dashes. */
    val pausedStats: Boolean = false,
)
