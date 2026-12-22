package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.lerp
import kotlin.math.ceil

/**
 * A filled ridge: a slope between two replies, and a level line where the next slot has no reply.
 *
 * Slopes are drawn one pixel column at a time, because the colour changes along the slope. A level
 * line has one colour, so it is one rectangle.
 */
internal class RidgePainter {
    private val paint = Paint()

    fun draw(canvas: Canvas, frame: GraphFrame, scale: GraphScale, crestPx: Float) {
        for (slot in 0 until frame.count) {
            val from = frame.startX[slot]
            val to = frame.endX[slot]
            if (frame.presence[slot] <= 0f || to <= from + 0.5f || to <= 0f) continue
            // Edges on whole columns, so that two neighbours never blend.
            val firstColumn = ceil(from.coerceAtLeast(0f)).toInt()
            val endColumn = ceil(to.coerceAtMost(scale.widthPx)).toInt()
            if (firstColumn >= endColumn) continue
            if (frame.slopes(slot)) {
                drawSlope(canvas, frame, slot, firstColumn, endColumn, scale.heightPx, crestPx)
            } else {
                drawLevel(canvas, frame, slot, firstColumn, endColumn, scale.heightPx, crestPx)
            }
        }
    }

    private fun drawLevel(
        canvas: Canvas, frame: GraphFrame, slot: Int, firstColumn: Int, endColumn: Int, floor: Float, crestPx: Float,
    ) {
        val height = frame.height[slot]
        if (height < 1f) return
        val color = Color(frame.argb[slot])
        val presence = frame.presence[slot]
        val top = floor - height
        paint.color = color.copy(alpha = presence)
        canvas.drawRect(firstColumn.toFloat(), top, endColumn.toFloat(), top + height, paint)
        paint.color = lerp(color, Color.White, 0.5f).copy(alpha = presence)
        canvas.drawRect(firstColumn.toFloat(), top, endColumn.toFloat(), top + height.coerceAtMost(crestPx), paint)
    }

    private fun drawSlope(
        canvas: Canvas, frame: GraphFrame, slot: Int, firstColumn: Int, endColumn: Int, floor: Float, crestPx: Float,
    ) {
        val next = slot + 1
        val from = frame.startX[slot]
        val length = frame.endX[slot] - from
        val fromHeight = frame.height[slot]
        val rise = frame.height[next] - fromHeight
        val fromL = frame.labL[slot]
        val fromA = frame.labA[slot]
        val fromB = frame.labB[slot]
        val stepL = frame.labL[next] - fromL
        val stepA = frame.labA[next] - fromA
        val stepB = frame.labB[next] - fromB
        for (column in firstColumn until endColumn) {
            val t = ((column + 0.5f - from) / length).coerceIn(0f, 1f)
            val height = fromHeight + rise * t
            if (height < 1f) continue
            val l = fromL + stepL * t
            val a = fromA + stepA * t
            val b = fromB + stepB * t
            val left = column.toFloat()
            val top = floor - height
            paint.color = Color(Oklab.toArgb(l, a, b))
            canvas.drawRect(left, top, left + 1f, top + height, paint)
            // The crest is half way to white, which is (1, 0, 0) in Oklab.
            paint.color = Color(Oklab.toArgb((l + 1f) / 2f, a / 2f, b / 2f))
            canvas.drawRect(left, top, left + 1f, top + height.coerceAtMost(crestPx), paint)
        }
    }
}
