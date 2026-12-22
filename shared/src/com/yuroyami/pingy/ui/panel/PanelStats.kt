package com.yuroyami.pingy.ui.panel

import androidx.compose.runtime.Immutable
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.probe.SampleWindow
import kotlin.math.abs

/**
 * The statistics of the time that a graph shows. Times are in milliseconds.
 *
 * A probe that is still in the air counts in [waiting] only. A local fault, an interrupted probe and
 * time without probing say nothing about the target, so [sent], [lost] and [gonePercent] leave them out.
 */
@Immutable
internal data class PanelStats(
    /** Probes with an outcome from the network. */
    val sent: Int = 0,
    /** Probes without a reply, also when the network said that the target is unreachable. */
    val lost: Int = 0,
    val waiting: Int = 0,
    val interrupted: Int = 0,
    val faults: Int = 0,
    val average: Double? = null,
    val best: Double? = null,
    val worst: Double? = null,
    /** The average change from one reply to the next. */
    val jitter: Double? = null,
    /** The share of the watched time that belongs to lost probes. */
    val gonePercent: Float? = null,
) {
    val lossPercent: Float? get() = if (sent > 0) lost * 100f / sent else null

    companion object {
        val EMPTY = PanelStats()
    }
}

/**
 * Reads the statistics of the [windowMs] milliseconds before [viewUs] from [samples].
 *
 * Every sample owns the time until the next one. The first sample can be older than the window. Then
 * only the part of its time inside the window counts.
 */
internal fun panelStats(samples: SampleWindow, viewUs: Long, windowMs: Long): PanelStats {
    val windowStartUs = viewUs - windowMs * 1_000
    var sent = 0
    var lost = 0
    var waiting = 0
    var interrupted = 0
    var faults = 0
    var sumUs = 0L
    var bestUs = Int.MAX_VALUE
    var worstUs = 0
    var changesUs = 0L
    var changes = 0
    var beforeUs = NONE
    var watchedUs = 0L
    var goneUs = 0L

    for (i in 0 until samples.size) {
        val outcome = samples.outcome(i)
        when (outcome.kind) {
            PingKind.LOCAL_FAULT -> faults++
            PingKind.PENDING -> waiting++
            PingKind.INTERRUPTED -> interrupted++
            PingKind.UNOBSERVED -> Unit
            PingKind.REPLY, PingKind.TIMEOUT -> {
                val endUs = if (i + 1 < samples.size) samples.sentAtUs(i + 1) else viewUs
                val ownUs = endUs - maxOf(samples.sentAtUs(i), windowStartUs)
                if (ownUs <= 0) continue
                sent++
                watchedUs += ownUs
                if (outcome.kind == PingKind.TIMEOUT) {
                    lost++
                    goneUs += ownUs
                    beforeUs = NONE
                    continue
                }
                val rttUs = outcome.rttUs
                sumUs += rttUs
                if (rttUs < bestUs) bestUs = rttUs
                if (rttUs > worstUs) worstUs = rttUs
                if (beforeUs != NONE) {
                    changesUs += abs(beforeUs - rttUs)
                    changes++
                }
                beforeUs = rttUs
            }
        }
    }
    val replies = sent - lost
    return PanelStats(
        sent = sent,
        lost = lost,
        waiting = waiting,
        interrupted = interrupted,
        faults = faults,
        average = if (replies > 0) sumUs / 1_000.0 / replies else null,
        best = if (replies > 0) bestUs / 1_000.0 else null,
        worst = if (replies > 0) worstUs / 1_000.0 else null,
        jitter = if (changes > 0) changesUs / 1_000.0 / changes else null,
        gonePercent = if (watchedUs > 0) goneUs * 100f / watchedUs else null,
    )
}

/** Stands for "the reply before this one is not known". */
private const val NONE = -1
