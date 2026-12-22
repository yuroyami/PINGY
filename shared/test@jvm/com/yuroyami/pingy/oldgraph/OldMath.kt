package com.yuroyami.pingy.oldgraph

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.time.TimeSource

// Geometry, folding and colours of the reference renderer, copied as they were.

fun oldGatherVisible(
    pings: OldRing<OldPing>,
    frameNow: TimeSource.Monotonic.ValueTimeMark,
    freezeOffsetMs: Long,
    thresholdMs: Long,
    out: ArrayList<OldPing>,
) {
    out.clear()
    var prevAge = Long.MIN_VALUE
    pings.forEachNewestFirst { p ->
        val age = (frameNow - p.timestamp).inWholeMilliseconds - freezeOffsetMs
        when {
            age < prevAge -> false
            age > thresholdMs -> { out.add(p); false }
            else -> {
                if (age >= 0) out.add(p)
                prevAge = age
                true
            }
        }
    }
    out.reverse()
}

fun oldFoldColumns(buf: ArrayList<OldPing>, columnOf: (OldPing) -> Int) {
    if (buf.size <= 1) return
    var write = 1
    var keptCol = columnOf(buf[0])
    for (read in 1 until buf.size) {
        val p = buf[read]
        val col = columnOf(p)
        if (col == keptCol) {
            val kept = buf[write - 1]
            if (oldOutranks(p, kept)) buf[write - 1] = p
        } else {
            buf[write] = p
            write++
            keptCol = col
        }
    }
    while (buf.size > write) buf.removeAt(buf.lastIndex)
}

private fun oldOutranks(candidate: OldPing, kept: OldPing): Boolean {
    val c = oldRank(candidate)
    val k = oldRank(kept)
    if (c != k) return c > k
    return c == 1 && (candidate.rttMs ?: 0.0) > (kept.rttMs ?: 0.0)
}

private fun oldRank(p: OldPing): Int = when (p.kind) {
    OldPingKind.REPLY -> 1
    OldPingKind.PENDING, OldPingKind.INTERRUPTED, OldPingKind.UNOBSERVED -> 2
    OldPingKind.TIMEOUT, OldPingKind.LOCAL_FAULT -> 3
}

fun oldFillsOwnSlot(visible: List<OldPing>, index: Int, shows: (OldPing) -> Boolean): Boolean =
    index + 1 >= visible.size || !shows(visible[index + 1])

fun oldSlotEndAgeMs(visible: List<OldPing>, index: Int, ageOf: (OldPing) -> Long): Long =
    if (index + 1 < visible.size) ageOf(visible[index + 1]) else 0L

private fun oldExponentialize(x: Float, f: Float, zoomFactor: Float): Double {
    val xc = x.toDouble().coerceIn(0.0, f.toDouble())
    if (zoomFactor <= 0.001f) return xc
    val z = zoomFactor.toDouble()
    val curved = 1.0 - 2.0.pow(-xc * z / f.toDouble())
    val fullScale = 1.0 - 2.0.pow(-z)
    return f.toDouble() * (curved / fullScale)
}

fun oldPingY(ping: Int, panelHeight: Float, pingMaxVal: Float, zoomFactor: Float): Float =
    (oldExponentialize(ping.toFloat(), pingMaxVal, zoomFactor) * (panelHeight.toDouble() / pingMaxVal)).toFloat()

fun oldShortAge(ms: Long): String = if (ms < 60_000) {
    val tenths = (ms / 100).coerceAtLeast(0)
    "${tenths / 10}.${tenths % 10}s"
} else {
    val totalSec = ms / 1000
    val s = totalSec % 60
    if (s == 0L) "${totalSec / 60}m" else "${totalSec / 60}m ${s}s"
}

val OldFaultColor = Color(0xFFFF5252)
val OldLabelColor = Color(0xFF8A95A3)
val OldPeakColor = Color(0xFFE2E8EF)
private val OldPendingWash = Color(0xFF8A95A3)
private val OldDeckColor = Color(0xFF14181E)

const val PENDING_ALPHA = 0.75f

fun oldPendingColor(level: Int): Color = lerp(oldPingColor(level), OldPendingWash, 0.45f)

fun oldReadableColor(ping: Int): Color {
    val base = oldPingColor(ping)
    if (oldContrast(base, OldDeckColor) >= 4.5) return base
    var t = 0.05f
    while (t < 1f) {
        val candidate = lerp(base, Color.White, t)
        if (oldContrast(candidate, OldDeckColor) >= 4.5) return candidate
        t += 0.05f
    }
    return Color.White
}

private fun oldLuminance(c: Color): Double {
    fun channel(v: Float): Double {
        val d = v.toDouble()
        return if (d <= 0.04045) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
}

private fun oldContrast(a: Color, b: Color): Double {
    val la = oldLuminance(a)
    val lb = oldLuminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

fun oldPingColor(ping: Int): Color {
    val clamped = ping.coerceAtLeast(0).coerceAtMost(2000)
    val t = if (clamped <= 1) 0.0
            else (log10(clamped.toDouble()) / log10(2000.0)).coerceIn(0.0, 1.0)

    val hueDeg = oldPiecewise(
        t,
        0.00, 225.0,
        0.50, 165.0,
        0.70, 95.0,
        0.85, 25.0,
        1.00, -60.0,
    ).let { ((it % 360.0) + 360.0) % 360.0 }

    val v = if (t <= 0.70) 0.65 + (t / 0.70) * 0.35
            else           1.00 - ((t - 0.70) / 0.30) * 0.50

    return oldHsv(hueDeg, 0.88, v)
}

private fun oldPiecewise(x: Double, vararg xy: Double): Double {
    val n = xy.size / 2
    if (x <= xy[0]) return xy[1]
    if (x >= xy[(n - 1) * 2]) return xy[(n - 1) * 2 + 1]
    for (i in 0 until n - 1) {
        val x0 = xy[i * 2]; val y0 = xy[i * 2 + 1]
        val x1 = xy[(i + 1) * 2]; val y1 = xy[(i + 1) * 2 + 1]
        if (x in x0..x1) {
            val f = (x - x0) / (x1 - x0)
            return y0 + f * (y1 - y0)
        }
    }
    return xy[(n - 1) * 2 + 1]
}

private fun oldHsv(h: Double, s: Double, v: Double): Color {
    val c = v * s
    val hh = (h / 60.0)
    val x = c * (1.0 - abs((hh % 2.0) - 1.0))
    val m = v - c
    val (r0, g0, b0) = when {
        hh < 1.0 -> Triple(c, x, 0.0)
        hh < 2.0 -> Triple(x, c, 0.0)
        hh < 3.0 -> Triple(0.0, c, x)
        hh < 4.0 -> Triple(0.0, x, c)
        hh < 5.0 -> Triple(x, 0.0, c)
        else     -> Triple(c, 0.0, x)
    }
    return Color(
        red = (r0 + m).toFloat().coerceIn(0f, 1f),
        green = (g0 + m).toFloat().coerceIn(0f, 1f),
        blue = (b0 + m).toFloat().coerceIn(0f, 1f),
    )
}
