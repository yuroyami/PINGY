package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.probe.SampleWindow
import com.yuroyami.pingy.probe.Pacing
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** How long a new bar springs and glows. */
private const val BIRTH_MS = 220f
private const val BIRTH_OVERSHOOT = 0.06f
private const val BIRTH_BRIGHTEN = 0.35f

/** A waiting bar is drawn softer than a measured one, and fades out before its deadline. */
private const val WAITING_PRESENCE = 0.75f
private const val FADE_START_MS = Pacing.TIMEOUT_MS * 2f / 3f

/**
 * Turns samples into the slots of one frame. It draws nothing and, once the arrays fit the canvas,
 * allocates nothing.
 *
 * Samples sent in the same time bucket share a slot. A loss wins over a waiting probe, a
 * waiting probe wins over a reply, and a slow reply wins over a fast one.
 */
internal class GraphProjector(
    private val colors: PingColorTable,
    private val rules: GraphRules = GraphRules(),
) {
    /**
     * Fills [out] with what is visible at [viewUs], the moment at the right edge.
     *
     * [minHeightPx] keeps a very fast reply visible. With [births] on, a new reply springs up.
     */
    fun project(
        samples: SampleWindow,
        viewUs: Long,
        scale: GraphScale,
        minHeightPx: Float,
        births: Boolean,
        out: GraphFrame,
    ) {
        out.style = scale.style
        out.count = 0
        group(samples, viewUs, scale, out)
        place(samples, viewUs, scale, minHeightPx, births, out)
    }

    private fun ageMs(sentAtUs: Long, viewUs: Long): Float =
        if (rules.exactAges) (viewUs - sentAtUs) / 1_000f else ((viewUs - sentAtUs) / 1_000).toFloat()

    /** Picks the sample that stands for each slot. The first one can be older than the window. */
    private fun group(samples: SampleWindow, viewUs: Long, scale: GraphScale, out: GraphFrame) {
        var end = samples.size
        while (end > 0 && samples.sentAtUs(end - 1) > viewUs) end--
        // Rounding down the age can admit a second bucket before the left edge.
        val windowUs = scale.windowMs * US_PER_MS
        val oldestUs = if (rules.timeBuckets || rules.exactAges) windowUs else windowUs + US_PER_MS - 1
        var start = end
        while (start > 0) {
            start--
            if (viewUs - samples.sentAtUs(start) > oldestUs) break
        }

        val columns = scale.widthPx.toInt().coerceAtLeast(1)
        val bucketUs = (windowUs + columns - 1) / columns
        // The window can straddle one extra bucket. Keep room for the preceding sample and the pause marker too.
        out.reserve(columns + 3)
        var count = 0
        var lastGroup = 0L
        for (index in start until end) {
            val sentAtUs = samples.sentAtUs(index)
            val group = if (rules.timeBuckets) sentAtUs.floorDiv(bucketUs)
                        else scale.xOf(ageMs(sentAtUs, viewUs)).toLong()
            // A pause ends the last bar at the right edge. It must not replace that bar.
            val pause = index == end - 1 && sentAtUs == viewUs && samples.outcome(index).kind == PingKind.UNOBSERVED
            if (count > 0 && group == lastGroup && !pause) {
                if (outranks(samples, index, out.sample[count - 1])) out.sample[count - 1] = index
            } else {
                if (count == out.capacity) break
                out.sample[count++] = index
                lastGroup = group
            }
        }
        out.count = count
    }

    private fun outranks(samples: SampleWindow, candidate: Int, kept: Int): Boolean {
        val new = samples.outcome(candidate)
        val old = samples.outcome(kept)
        val newRank = rank(new.kind)
        val oldRank = rank(old.kind)
        return if (newRank != oldRank) newRank > oldRank else newRank == REPLY_RANK && new.rttUs > old.rttUs
    }

    private fun rank(kind: PingKind): Int = when (kind) {
        PingKind.REPLY -> REPLY_RANK
        PingKind.PENDING, PingKind.INTERRUPTED, PingKind.UNOBSERVED -> 2
        PingKind.TIMEOUT, PingKind.LOCAL_FAULT -> 3
    }

    private fun place(
        samples: SampleWindow,
        viewUs: Long,
        scale: GraphScale,
        minHeightPx: Float,
        births: Boolean,
        out: GraphFrame,
    ) {
        out.peak = 0f
        out.newest = -1
        for (slot in 0 until out.count) {
            val index = out.sample[slot]
            val age = ageMs(samples.sentAtUs(index), viewUs)
            val outcome = samples.outcome(index)
            val kind = outcome.kind
            out.ageMs[slot] = age
            out.startX[slot] = scale.xOf(age)
            out.endX[slot] = if (slot + 1 == out.count) scale.widthPx
                             else scale.xOf(ageMs(samples.sentAtUs(out.sample[slot + 1]), viewUs))
            out.waiting[slot] = kind == PingKind.PENDING
            out.lost[slot] = kind == PingKind.TIMEOUT

            if (kind != PingKind.REPLY && kind != PingKind.PENDING) {
                out.height[slot] = 0f
                out.presence[slot] = 0f
                out.levelMs[slot] = 0
                continue
            }
            val exactLevel = if (kind == PingKind.REPLY) outcome.rttUs / 1_000f
                             else age.coerceIn(0f, Pacing.TIMEOUT_MS.toFloat())
            val level = if (kind == PingKind.REPLY) exactLevel.roundToInt() else exactLevel.toInt()
            out.levelMs[slot] = level

            var height = scale.heightOf(if (rules.floatLevel) exactLevel else level.toFloat())
                .coerceAtLeast(minHeightPx)
            if (births && kind == PingKind.REPLY && age < BIRTH_MS) {
                val life = age / BIRTH_MS
                height = (height * (1f + BIRTH_OVERSHOOT * sin(PI * life).toFloat())).coerceAtMost(scale.heightPx)
                putBirthColor(out, slot, level, BIRTH_BRIGHTEN * (1f - life))
            } else {
                putColor(out, slot, level)
            }
            out.height[slot] = height
            out.presence[slot] = if (kind == PingKind.PENDING) WAITING_PRESENCE * fade(age) else 1f
            val visible = out.presence[slot] > 0f && (scale.style == GraphStyle.MOUNTAIN_SLOPES || out.endX[slot] > 0f)
            if (visible) out.peak = maxOf(out.peak, height / scale.heightPx)
            out.newest = slot
        }
    }

    /** 1 until two thirds of the deadline, then down to 0 at the deadline. */
    private fun fade(ageMs: Float): Float =
        if (ageMs <= FADE_START_MS) 1f
        else (1f - (ageMs - FADE_START_MS) / (Pacing.TIMEOUT_MS - FADE_START_MS)).coerceIn(0f, 1f)

    private fun putColor(out: GraphFrame, slot: Int, level: Int) {
        out.argb[slot] = if (out.waiting[slot]) colors.waitingArgb(level) else colors.replyArgb(level)
        out.tipArgb[slot] = colors.tipArgb(level)
        out.labL[slot] = colors.labL(level)
        out.labA[slot] = colors.labA(level)
        out.labB[slot] = colors.labB(level)
    }

    private fun putBirthColor(out: GraphFrame, slot: Int, level: Int, glow: Float) {
        val color = lerp(Color(colors.replyArgb(level)), Color.White, glow)
        out.argb[slot] = color.toArgb()
        if (out.style == GraphStyle.PINGLETTES) {
            out.tipArgb[slot] = PingColorTable.tipOf(color).toArgb()
        } else {
            Oklab.fromArgb(out.argb[slot], out.labL, out.labA, out.labB, slot)
        }
    }

    private companion object {
        const val US_PER_MS = 1_000L
        const val REPLY_RANK = 1
    }
}
