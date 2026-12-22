package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.i18n.Strings
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.probe.SampleWindow
import com.yuroyami.pingy.ui.common.leftToRight
import com.yuroyami.pingy.ui.common.formatShortAge
import com.yuroyami.pingy.ui.theme.PingyColors

/** The line under the finger, the marked sample, and the chip that says what the sample was. */
internal class ScrubPainter(
    private val measurer: TextMeasurer,
    family: FontFamily,
    private val colors: PingyColors,
    private val table: PingColorTable,
    private val strings: Strings,
    textScale: Float,
    private val line: LayoutDirection,
) {
    private val style = TextStyle(color = colors.chipText, fontSize = (12 * textScale).sp, fontFamily = family)
    private var chip: TextLayoutResult? = null
    private var chipText = ""

    /** Draws nothing when [slot] is -1. */
    fun draw(scope: DrawScope, frame: GraphFrame, samples: SampleWindow, slot: Int, cursorX: Float) {
        if (slot < 0) return
        scope.drawMark(frame, slot, cursorX.coerceIn(0f, scope.size.width))
        val text = describe(frame, samples, slot)
        val layout = chip?.takeIf { text == chipText }
            ?: measurer.measure(AnnotatedString(text), style, layoutDirection = line).also {
                chip = it
                chipText = text
            }
        val outline = if (frame.height[slot] > 0f) table.readable(frame.levelMs[slot]) else colors.fault
        scope.drawChip(layout, outline, cursorX.coerceIn(0f, scope.size.width))
    }

    /** A bar is marked as a whole. A point of the ridge, and a slot without a bar, get a narrow mark. */
    private fun DrawScope.drawMark(frame: GraphFrame, slot: Int, cursorX: Float) {
        val hasBar = frame.height[slot] > 0f
        val height = if (hasBar) frame.height[slot] else size.height
        val whole = hasBar && frame.style == GraphStyle.PINGLETTES
        val left = if (whole) frame.startX[slot] else frame.startX[slot] - 2f
        val width = if (whole) (frame.endX[slot] - frame.startX[slot]).coerceAtLeast(1f) else 4f
        drawRect(
            color = colors.graphLine,
            topLeft = Offset(left, size.height - height),
            size = Size(width, height),
            alpha = if (hasBar) 0.28f else 0.20f,
        )
        drawLine(
            color = colors.graphLine,
            start = Offset(cursorX, 0f),
            end = Offset(cursorX, size.height),
            strokeWidth = 1.5f,
            alpha = 0.85f,
        )
    }

    private fun DrawScope.drawChip(text: TextLayoutResult, outline: Color, cursorX: Float) {
        val padX = 8.dp.toPx()
        val padY = 5.dp.toPx()
        val chipSize = Size(text.size.width + padX * 2, text.size.height + padY * 2)
        val corner = CornerRadius(8.dp.toPx())
        val topLeft = Offset(
            x = (cursorX - chipSize.width / 2f).coerceIn(4f, (size.width - chipSize.width - 4f).coerceAtLeast(4f)),
            y = 44.dp.toPx().coerceAtMost(size.height - chipSize.height - 4f),
        )
        drawRoundRect(colors.chip, topLeft, chipSize, corner)
        drawRoundRect(outline, topLeft, chipSize, corner, style = Stroke(width = 1.5f))
        drawText(text, topLeft = Offset(topLeft.x + padX, topLeft.y + padY))
    }

    internal fun describe(frame: GraphFrame, samples: SampleWindow, slot: Int): String {
        val outcome = samples.outcome(frame.sample[slot])
        val age = leftToRight(formatShortAge(frame.ageMs[slot].toLong()), line)
        return when (outcome.kind) {
            PingKind.REPLY -> "${leftToRight("${frame.levelMs[slot]} ms", line)} · $age"
            PingKind.PENDING -> "${strings.inspectInFlight} · $age"
            PingKind.TIMEOUT -> "${strings.inspectTimeout} · $age"
            PingKind.INTERRUPTED -> "${strings.inspectInterrupted} · $age"
            PingKind.LOCAL_FAULT -> "${outcome.fault?.message(strings) ?: strings.inspectInterrupted} · $age"
            PingKind.UNOBSERVED -> "${strings.inspectUnobserved} · $age"
        }
    }
}
