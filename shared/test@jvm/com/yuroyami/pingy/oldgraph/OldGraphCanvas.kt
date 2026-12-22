package com.yuroyami.pingy.oldgraph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.i18n.Strings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.time.TimeSource

private const val PING_TIMEOUT_MS = 3_000
private const val BIRTH_MS = 220f
private const val BIRTH_OVERSHOOT = 0.06f
private const val BIRTH_BRIGHTEN = 0.35f
private val CHAMELEON_FADE_START_MS = PING_TIMEOUT_MS * 2f / 3f
private const val PEAK_DECAY_PER_SEC = 0.22f
private const val MAX_CANVAS_FONT_SCALE = 1.35f
private const val CONTROL_ROW_WIDTH_DP = 192

/** A held graph: the moment it stopped, and where the finger is. */
class OldScrub(val freezeMark: TimeSource.Monotonic.ValueTimeMark, val cursorX: Float)

/** What one graph shows, apart from its samples and its time. */
class OldLook(
    val style: GraphStyle,
    val roofVal: Int = 1_000,
    val angleOfAttackVal: Float = 15f,
    val timeframeMsVal: Long = 5_000,
    val ip: String = "1.1.1.1",
    val interFont: FontFamily,
    val s: Strings,
    val animateGraph: Boolean = true,
)

/**
 * The reference renderer: the draw code that the painters in `ui/graph` replace, copied as it was.
 *
 * The pixel tests draw the same samples with both. Do not improve this file.
 */
@Composable
fun OldGraphCanvas(
    pings: OldRing<OldPing>,
    now: () -> TimeSource.Monotonic.ValueTimeMark,
    panelEpoch: TimeSource.Monotonic.ValueTimeMark,
    look: OldLook,
    readoutText: String?,
    readoutColor: Color,
    modifier: Modifier = Modifier,
    scrub: OldScrub? = null,
    glideOffsetMs: Long = 0L,
) {
    val textMeasurer = rememberTextMeasurer()
    val frameTick = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameMillis { frameTick.longValue = it } }
    val painter = remember { OldGraphPainter() }
    Canvas(modifier.fillMaxSize()) {
        with(painter) {
            draw(
                pings, now, panelEpoch, look, readoutText, readoutColor, scrub, glideOffsetMs, textMeasurer,
                frameTick.longValue,
            )
        }
    }
}

/** What the reference renderer keeps from frame to frame. */
class OldGraphPainter {
    private val landMarksVal = listOf(25f, 50f, 100f, 200f, 500f)
    private val visibleBuf = ArrayList<OldPing>(256)
    private val peakHold = object { var fraction = 0f; var lastFrameMs = 0L }
    private val auraSmooth = object { var color: Color? = null }
    private val peakDash = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))

    fun DrawScope.draw(
        pings: OldRing<OldPing>,
        now: () -> TimeSource.Monotonic.ValueTimeMark,
        panelEpoch: TimeSource.Monotonic.ValueTimeMark,
        look: OldLook,
        readoutText: String?,
        readoutColor: Color,
        scrub: OldScrub?,
        glideOffsetMs: Long,
        textMeasurer: TextMeasurer,
        nowFrameMs: Long,
    ) {
        val style = look.style
        val roofVal = look.roofVal
        val angleOfAttackVal = look.angleOfAttackVal
        val timeframeMsVal = look.timeframeMsVal
        val ip = look.ip
        val interFont = look.interFont
        val s = look.s
        val animateGraph = look.animateGraph
        val canvasSp = (MAX_CANVAS_FONT_SCALE / fontScale).coerceAtMost(1f)
        val chipStyle = TextStyle(color = Color.White, fontSize = (12 * canvasSp).sp, fontFamily = interFont)
        val ambientMs = (now() - panelEpoch).inWholeMilliseconds
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color(0xFF161C2A),
                1f to Color(0xFF0A0D13),
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                0f to Color.Transparent,
                1f to Color(0x59000000),
                center = Offset(size.width / 2f, size.height / 2f),
                radius = size.width * 0.72f,
            )
        )
        run {
            val tickPxPerMs = size.width / timeframeMsVal.toFloat()
            val minor = timeframeMsVal <= 10_000L
            var tick = ambientMs % 1_000L
            var major = true
            val step = if (minor) 500L else 1_000L
            if (minor && tick >= 500L) { tick -= 500L; major = false }
            while (true) {
                val x = size.width - tick * tickPxPerMs
                if (x < 0f) break
                drawLine(
                    color = Color.White,
                    alpha = if (major) 0.08f else 0.035f,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 1f,
                )
                tick += step
                if (minor) major = !major
            }
        }

        for (y in landMarksVal) {
            val h = oldPingY(y.toInt(), size.height, roofVal.toFloat(), angleOfAttackVal)
            drawLine(
                start = Offset(0f, size.height - h),
                end = Offset(size.width, size.height - h),
                strokeWidth = 1f,
                color = Color.White,
                alpha = 0.30f
            )
        }

        val frameNow = now()
        val dtSec = ((nowFrameMs - peakHold.lastFrameMs).coerceIn(0L, 100L)) / 1000f
        peakHold.lastFrameMs = nowFrameMs

        val activeScrub = scrub
        val freezeOffsetMs = when {
            activeScrub != null -> (frameNow - activeScrub.freezeMark).inWholeMilliseconds
            else -> glideOffsetMs
        }

        val thresholdMs = timeframeMsVal.coerceAtLeast(PING_TIMEOUT_MS.toLong())
        val canvasW = size.width
        val canvasH = size.height
        val pxPerMs = canvasW / thresholdMs.toFloat()
        val minBarPx = 2.5.dp.toPx()

        oldGatherVisible(pings, frameNow, freezeOffsetMs, thresholdMs, visibleBuf)
        oldFoldColumns(visibleBuf) { p ->
            (canvasW - ((frameNow - p.timestamp).inWholeMilliseconds - freezeOffsetMs) * pxPerMs).toInt()
        }

        fun ageOf(p: OldPing): Long = (frameNow - p.timestamp).inWholeMilliseconds - freezeOffsetMs

        fun levelOf(p: OldPing, age: Long): Int? = when (p.kind) {
            OldPingKind.REPLY -> p.value
            OldPingKind.PENDING -> age.coerceIn(0L, PING_TIMEOUT_MS.toLong()).toInt()
            OldPingKind.TIMEOUT, OldPingKind.LOCAL_FAULT,
            OldPingKind.INTERRUPTED, OldPingKind.UNOBSERVED -> null
        }
        fun presenceOf(p: OldPing, age: Long): Float {
            if (p.kind != OldPingKind.PENDING) return 1f
            val ms = age.coerceAtMost(PING_TIMEOUT_MS.toLong()).toFloat()
            if (ms <= CHAMELEON_FADE_START_MS) return 1f
            return (1f - (ms - CHAMELEON_FADE_START_MS) / (PING_TIMEOUT_MS - CHAMELEON_FADE_START_MS))
                .coerceIn(0f, 1f)
        }

        val cursorAgeMs = activeScrub?.let { ((canvasW - it.cursorX) / pxPerMs).toLong() }
        var pickDiff = Long.MAX_VALUE
        var pickFound = false
        var pickLost = false
        var pickPending = false
        var pickKind = OldPingKind.REPLY
        var pickFault: String? = null
        var pickValue = 0
        var pickAgeMs = 0L
        var pickLeft = 0f
        var pickWidth = 0f
        var pickHeight = 0f

        var maxTopFraction = 0f
        var auraColor: Color? = null
        var auraPresence = 1f

        if (visibleBuf.isNotEmpty() && style == GraphStyle.MOUNTAIN_SLOPES) {
            val n = visibleBuf.size
            val crestPx = 2.dp.toPx()

            fun ridge(xFrom: Float, xTo: Float, yFrom: Float, yTo: Float, cFrom: Color, cTo: Color, alpha: Float) {
                if (alpha <= 0f || xTo <= xFrom + 0.5f || xTo <= 0f) return
                var xi = kotlin.math.ceil(xFrom.coerceAtLeast(0f)).toInt()
                val xEnd = kotlin.math.ceil(xTo.coerceAtMost(canvasW)).toInt()
                while (xi < xEnd) {
                    val t = (((xi + 0.5f) - xFrom) / (xTo - xFrom)).coerceIn(0f, 1f)
                    val h = yFrom + (yTo - yFrom) * t
                    if (h >= 1f) {
                        val col = lerp(cFrom, cTo, t)
                        drawRect(
                            color = col,
                            alpha = alpha,
                            topLeft = Offset(xi.toFloat(), canvasH - h),
                            size = Size(1f, h)
                        )
                        drawRect(
                            color = lerp(col, Color.White, 0.5f),
                            alpha = alpha,
                            topLeft = Offset(xi.toFloat(), canvasH - h),
                            size = Size(1f, h.coerceAtMost(crestPx))
                        )
                    }
                    xi++
                }
            }

            var prevShows = false
            var prevWasPending = false
            var prevX = 0f
            var prevY = 0f
            var prevC = Color.White
            var prevPresence = 1f

            for (index in 0 until n) {
                val ping = visibleBuf[index]
                val isPending = ping.kind == OldPingKind.PENDING
                val age = ageOf(ping)
                val x = canvasW - age * pxPerMs
                val level = levelOf(ping, age)

                if (level == null) {
                    if (cursorAgeMs != null) {
                        val diff = abs(age - cursorAgeMs)
                        if (diff < pickDiff) {
                            pickDiff = diff; pickFound = true; pickLost = true; pickPending = false
                            pickKind = ping.kind; pickFault = ping.fault
                            pickAgeMs = age; pickLeft = x - 2f; pickWidth = 4f; pickHeight = canvasH
                        }
                    }
                    prevShows = false
                    prevWasPending = false
                    continue
                }

                val presence = presenceOf(ping, age) * if (isPending) PENDING_ALPHA else 1f
                var y = oldPingY(level, canvasH, roofVal.toFloat(), angleOfAttackVal)
                    .coerceAtLeast(minBarPx)
                var c = if (isPending) oldPendingColor(level) else oldPingColor(level)
                if (animateGraph && ping.kind == OldPingKind.REPLY && activeScrub == null && age < BIRTH_MS) {
                    val life = age / BIRTH_MS
                    y = (y * (1f + BIRTH_OVERSHOOT * sin(PI * life).toFloat())).coerceAtMost(canvasH)
                    c = lerp(c, Color.White, BIRTH_BRIGHTEN * (1f - life))
                }

                if (prevShows && !isPending && !prevWasPending) {
                    ridge(prevX, x, prevY, y, prevC, c, minOf(prevPresence, presence))
                }
                val nextIsMeasured = oldFillsOwnSlot(visibleBuf, index) { p ->
                    levelOf(p, ageOf(p)) != null && p.kind != OldPingKind.PENDING
                }
                if (isPending || nextIsMeasured) {
                    val xEnd = canvasW - oldSlotEndAgeMs(visibleBuf, index) { ageOf(it) } * pxPerMs
                    ridge(x, xEnd, y, y, c, c, presence)
                }

                if (presence > 0f && y / canvasH > maxTopFraction) maxTopFraction = y / canvasH
                if (cursorAgeMs != null) {
                    val diff = abs(age - cursorAgeMs)
                    if (diff < pickDiff) {
                        pickDiff = diff; pickFound = true; pickLost = false
                        pickPending = ping.kind == OldPingKind.PENDING
                        pickKind = ping.kind; pickFault = null
                        pickAgeMs = age; pickLeft = x - 2f; pickWidth = 4f
                        pickHeight = y; pickValue = level
                    }
                }
                auraColor = c
                auraPresence = presence

                prevShows = true
                prevWasPending = isPending
                prevX = x
                prevY = y
                prevC = c
                prevPresence = presence
            }
        }

        if (visibleBuf.isNotEmpty() && style == GraphStyle.PINGLETTES) {
            val n = visibleBuf.size
            for (i in 0 until n) {
                val ping = visibleBuf[i]
                val age = ageOf(ping)
                val level = levelOf(ping, age)
                val rightAge = oldSlotEndAgeMs(visibleBuf, i) { ageOf(it) }
                val leftEdgePx = canvasW - age * pxPerMs
                val rightEdgePx = canvasW - rightAge * pxPerMs

                if (level == null) {
                    if (cursorAgeMs != null) {
                        val diff = abs(age - cursorAgeMs)
                        if (diff < pickDiff) {
                            pickDiff = diff; pickFound = true; pickLost = true; pickPending = false
                            pickKind = ping.kind; pickFault = ping.fault
                            pickAgeMs = age; pickLeft = leftEdgePx - 2f
                            pickWidth = 4f; pickHeight = canvasH
                        }
                    }
                    continue
                }
                if (rightEdgePx <= 0f) continue

                val isPending = ping.kind == OldPingKind.PENDING
                val presence = presenceOf(ping, age) * if (isPending) PENDING_ALPHA else 1f
                val widthPx = (rightEdgePx - leftEdgePx).coerceAtLeast(1f)
                var y = oldPingY(level, canvasH, roofVal.toFloat(), angleOfAttackVal)
                    .coerceAtLeast(minBarPx)
                var color = if (isPending) oldPendingColor(level) else oldPingColor(level)

                if (animateGraph && ping.kind == OldPingKind.REPLY && activeScrub == null && age < BIRTH_MS) {
                    val life = age / BIRTH_MS
                    y = (y * (1f + BIRTH_OVERSHOOT * sin(PI * life).toFloat())).coerceAtMost(canvasH)
                    color = lerp(color, Color.White, BIRTH_BRIGHTEN * (1f - life))
                }

                if (presence > 0f) {
                    drawRect(
                        color = color,
                        alpha = presence,
                        topLeft = Offset(leftEdgePx, canvasH - y),
                        size = Size(widthPx, y)
                    )
                    if (ping.kind == OldPingKind.REPLY && widthPx >= 3f) {
                        drawRect(
                            color = lerp(color, Color.White, 0.45f),
                            topLeft = Offset(leftEdgePx, canvasH - y),
                            size = Size(widthPx, y.coerceAtMost(3f))
                        )
                    }
                    if (y / canvasH > maxTopFraction) maxTopFraction = y / canvasH
                }

                if (cursorAgeMs != null) {
                    val diff = abs(age - cursorAgeMs)
                    if (diff < pickDiff) {
                        pickDiff = diff; pickFound = true; pickLost = false
                        pickPending = ping.kind == OldPingKind.PENDING
                        pickKind = ping.kind; pickFault = null
                        pickValue = level; pickAgeMs = age
                        pickLeft = leftEdgePx; pickWidth = widthPx; pickHeight = y
                    }
                }
                auraColor = color
                auraPresence = presence
            }
        }

        if (activeScrub == null) {
            auraColor?.let { target ->
                val chase = if (animateGraph) 1f - exp(-dtSec * 10f) else 1f
                val smoothed = auraSmooth.color?.let { lerp(it, target, chase) } ?: target
                auraSmooth.color = smoothed
                val auraW = 28.dp.toPx()
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Transparent,
                        1f to smoothed.copy(alpha = 0.13f * auraPresence),
                        startX = canvasW - auraW,
                        endX = canvasW,
                    ),
                    topLeft = Offset(canvasW - auraW, 0f),
                    size = Size(auraW, canvasH)
                )
            }
        }

        if (activeScrub == null) {
            peakHold.fraction = if (animateGraph) {
                maxOf(maxTopFraction, peakHold.fraction - PEAK_DECAY_PER_SEC * dtSec)
            } else {
                maxTopFraction
            }
        }
        if (peakHold.fraction > 0.02f) {
            val peakY = canvasH - peakHold.fraction * canvasH
            val presence = ((peakHold.fraction - 0.02f) / 0.05f).coerceIn(0f, 1f)
            drawLine(
                color = OldPeakColor,
                alpha = 0.75f * presence,
                start = Offset(0f, peakY),
                end = Offset(canvasW, peakY),
                strokeWidth = 2f,
                pathEffect = peakDash,
            )
        }

        for (y in landMarksVal) {
            if (y > roofVal) continue
            val h = oldPingY(y.toInt(), canvasH, roofVal.toFloat(), angleOfAttackVal)
            val axisStyle = TextStyle(fontSize = (8 * canvasSp).sp, color = Color(200, 200, 220, 170))
            val measured = textMeasurer.measure(AnnotatedString(y.toInt().toString()), axisStyle)
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(
                    x = canvasW - measured.size.width - 6.dp.toPx(),
                    y = (canvasH - h - measured.size.height / 2f)
                        .coerceIn(0f, canvasH - measured.size.height),
                ),
            )
        }

        if (readoutText != null) {
            val neonColor = readoutColor
            val neonText = readoutText
            val plateMaxWidth = (canvasW - CONTROL_ROW_WIDTH_DP.dp.toPx() - 20.dp.toPx())
                .coerceAtLeast(48.dp.toPx())
            val neon = textMeasurer.measure(
                buildAnnotatedString {
                    withStyle(
                        SpanStyle(
                            color = neonColor,
                            fontSize = (17 * canvasSp).sp,
                            fontWeight = FontWeight.Bold,
                            shadow = Shadow(color = neonColor, blurRadius = 14f),
                        )
                    ) { append(neonText) }
                    withStyle(
                        SpanStyle(color = OldLabelColor, fontSize = (11 * canvasSp).sp)
                    ) { append("   $ip") }
                },
                style = TextStyle(fontFamily = interFont),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = plateMaxWidth.toInt()),
            )
            val plateX = 10.dp.toPx()
            val plateY = 6.dp.toPx()
            val padX = 7.dp.toPx()
            val padY = 3.dp.toPx()
            drawRoundRect(
                color = Color(0xB3101010),
                topLeft = Offset(plateX, plateY),
                size = Size(neon.size.width + padX * 2, neon.size.height + padY * 2),
                cornerRadius = CornerRadius(9.dp.toPx())
            )
            drawText(neon, topLeft = Offset(plateX + padX, plateY + padY))
        }

        if (activeScrub != null && pickFound) {
            val cursorX = activeScrub.cursorX.coerceIn(0f, canvasW)
            drawRect(
                color = Color.White,
                alpha = if (pickLost) 0.20f else 0.28f,
                topLeft = Offset(pickLeft, canvasH - pickHeight),
                size = Size(pickWidth, pickHeight)
            )
            drawLine(
                color = Color.White,
                alpha = 0.85f,
                start = Offset(cursorX, 0f),
                end = Offset(cursorX, canvasH),
                strokeWidth = 1.5f,
            )
            val age = oldShortAge(pickAgeMs)
            val chipText = when (pickKind) {
                OldPingKind.REPLY -> "$pickValue ms · $age"
                OldPingKind.PENDING -> "${s.inspectInFlight} · $age"
                OldPingKind.TIMEOUT -> "${s.inspectTimeout} · $age"
                OldPingKind.INTERRUPTED -> "${s.inspectInterrupted} · $age"
                OldPingKind.LOCAL_FAULT -> "${pickFault ?: s.inspectInterrupted} · $age"
                OldPingKind.UNOBSERVED -> "${s.inspectUnobserved} · $age"
            }
            val chip = textMeasurer.measure(AnnotatedString(chipText), chipStyle)
            val padX = 8.dp.toPx()
            val padY = 5.dp.toPx()
            val chipW = chip.size.width + padX * 2
            val chipH = chip.size.height + padY * 2
            val chipLeft = (cursorX - chipW / 2f).coerceIn(4f, (canvasW - chipW - 4f).coerceAtLeast(4f))
            val chipTop = 44.dp.toPx().coerceAtMost(canvasH - chipH - 4f)
            val chipColor = if (pickLost) OldFaultColor else oldReadableColor(pickValue)
            drawRoundRect(
                color = Color(0xE6141414),
                topLeft = Offset(chipLeft, chipTop),
                size = Size(chipW, chipH),
                cornerRadius = CornerRadius(8.dp.toPx())
            )
            drawRoundRect(
                color = chipColor,
                topLeft = Offset(chipLeft, chipTop),
                size = Size(chipW, chipH),
                cornerRadius = CornerRadius(8.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f)
            )
            drawText(chip, topLeft = Offset(chipLeft + padX, chipTop + padY))
        }
    }
}
