package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.yuroyami.pingy.ui.theme.PING_COLOR_MAX_MS
import com.yuroyami.pingy.ui.theme.PingyColors
import com.yuroyami.pingy.ui.theme.pingColor
import com.yuroyami.pingy.ui.theme.readablePingColor

/** How far a waiting bar is pulled off the latency scale toward the neutral. */
private const val PENDING_WASH = 0.45f

/** How much lighter the tip of a bar is. */
private const val TIP_BRIGHTEN = 0.45f

/** Every colour of the latency scale, worked out once. All graphs share one table. */
internal class PingColorTable(private val colors: PingyColors) {
    private val reply = IntArray(SIZE)
    private val replyTip = IntArray(SIZE)
    private val waiting = IntArray(SIZE)
    private val lightness = FloatArray(SIZE)
    private val greenRed = FloatArray(SIZE)
    private val blueYellow = FloatArray(SIZE)
    private val readable = IntArray(SIZE)

    init {
        for (ms in 0 until SIZE) {
            val color = pingColor(ms)
            reply[ms] = color.toArgb()
            replyTip[ms] = tipOf(color).toArgb()
            waiting[ms] = lerp(color, colors.pending, PENDING_WASH).toArgb()
            Oklab.fromArgb(reply[ms], lightness, greenRed, blueYellow, ms)
        }
    }

    fun replyArgb(ms: Int): Int = reply[slot(ms)]

    fun tipArgb(ms: Int): Int = replyTip[slot(ms)]

    fun waitingArgb(ms: Int): Int = waiting[slot(ms)]

    fun labL(ms: Int): Float = lightness[slot(ms)]

    fun labA(ms: Int): Float = greenRed[slot(ms)]

    fun labB(ms: Int): Float = blueYellow[slot(ms)]

    /** The colour of a number that says [ms], light enough to read on a dark surface. */
    fun readable(ms: Int): Color {
        val slot = slot(ms)
        if (readable[slot] == 0) readable[slot] = readablePingColor(slot, colors.statsDeck).toArgb()
        return Color(readable[slot])
    }

    private fun slot(ms: Int): Int = ms.coerceIn(0, SIZE - 1)

    companion object {
        private const val SIZE = PING_COLOR_MAX_MS + 1

        fun tipOf(color: Color): Color = lerp(color, Color.White, TIP_BRIGHTEN)
    }
}
