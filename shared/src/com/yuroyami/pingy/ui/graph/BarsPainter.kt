package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint

/** The height of the lighter tip, and the narrowest bar that has one, in pixels. */
private const val TIP_PX = 3f

/** One bar per slot. The tip of a measured bar is lighter. */
internal class BarsPainter {
    private val paint = Paint()

    fun draw(canvas: Canvas, frame: GraphFrame, scale: GraphScale) {
        val floor = scale.heightPx
        for (slot in 0 until frame.count) {
            val presence = frame.presence[slot]
            val end = frame.endX[slot]
            if (presence <= 0f || end <= 0f) continue
            val start = frame.startX[slot]
            val width = (end - start).coerceAtLeast(1f)
            val height = frame.height[slot]
            val top = floor - height
            // The first bar can start far left of the canvas, so only its visible part is drawn.
            val left = start.coerceAtLeast(0f)

            paint.color = Color(frame.argb[slot]).copy(alpha = presence)
            canvas.drawRect(left, top, start + width, top + height, paint)
            if (!frame.waiting[slot] && width >= TIP_PX) {
                paint.color = Color(frame.tipArgb[slot])
                canvas.drawRect(left, top, start + width, top + height.coerceAtMost(TIP_PX), paint)
            }
        }
    }
}
