package com.yuroyami.pingy.ui.graph

import com.yuroyami.pingy.GraphStyle
import kotlin.math.abs

/**
 * What one frame of the graph shows: one slot per group of samples, oldest first.
 *
 * The arrays are written by [GraphProjector] and read by the painters. They are reused, so a frame
 * holds only until the next projection.
 */
internal class GraphFrame {
    var count = 0
    var style = GraphStyle.PINGLETTES

    /** Where the slot starts and ends, in pixels. The first slot can start left of the canvas. */
    var startX = FloatArray(0)
    var endX = FloatArray(0)

    /** Height in pixels. 0 means that there is nothing to draw, for example for a timeout. */
    var height = FloatArray(0)

    /** Opacity, 0 to 1. */
    var presence = FloatArray(0)
    var argb = IntArray(0)
    var tipArgb = IntArray(0)

    /** The colour in Oklab, for the slopes of the ridge style. */
    var labL = FloatArray(0)
    var labA = FloatArray(0)
    var labB = FloatArray(0)

    /** The sample that stands for the slot, as an index into the projected window. */
    var sample = IntArray(0)
    var ageMs = FloatArray(0)

    /** The latency of a reply, or the time that a probe has waited so far. */
    var levelMs = IntArray(0)

    /** True while the probe waits for its reply. */
    var waiting = BooleanArray(0)

    /** True when the probe got no answer. A fault on this device is no loss. */
    var lost = BooleanArray(0)

    /** The highest bar, as a share of the canvas height. */
    var peak = 0f

    /** The newest bar, or -1 when no slot has a height. */
    var newest = -1

    val capacity: Int get() = startX.size

    /** Makes room for [slots]. It allocates only when the canvas grows. */
    fun reserve(slots: Int) {
        if (slots <= capacity) return
        startX = FloatArray(slots)
        endX = FloatArray(slots)
        height = FloatArray(slots)
        presence = FloatArray(slots)
        argb = IntArray(slots)
        tipArgb = IntArray(slots)
        labL = FloatArray(slots)
        labA = FloatArray(slots)
        labB = FloatArray(slots)
        sample = IntArray(slots)
        ageMs = FloatArray(slots)
        levelMs = IntArray(slots)
        waiting = BooleanArray(slots)
        lost = BooleanArray(slots)
    }

    /** True when the ridge draws a slope from [slot] to the next one, and not a level line. */
    fun slopes(slot: Int): Boolean =
        slot >= 0 && slot + 1 < count && isMeasured(slot) && isMeasured(slot + 1)

    private fun isMeasured(slot: Int): Boolean = height[slot] > 0f && !waiting[slot]

    /**
     * The slot under [x], or -1 when there is none.
     *
     * On a slope the nearer end counts, because the line belongs to both of its samples.
     */
    fun pick(x: Float): Int {
        var low = 0
        var high = count - 1
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (startX[middle] <= x) low = middle else high = middle - 1
        }
        if (count == 0 || x < startX[low]) return -1
        val nearerNext = style == GraphStyle.MOUNTAIN_SLOPES && slopes(low) && endX[low] - x < x - startX[low]
        return if (nearerNext) low + 1 else low
    }

    /** The slot whose sample is nearest to [atAgeMs]. The older one wins a tie. */
    fun pickNearest(atAgeMs: Long): Int {
        var best = -1
        var bestDistance = Float.MAX_VALUE
        for (slot in 0 until count) {
            if (height[slot] > 0f && style == GraphStyle.PINGLETTES && endX[slot] <= 0f) continue
            val distance = abs(ageMs[slot] - atAgeMs)
            if (distance < bestDistance) {
                bestDistance = distance
                best = slot
            }
        }
        return best
    }
}
