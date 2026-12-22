package com.yuroyami.pingy.ui.panel

import com.yuroyami.pingy.i18n.Strings
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.probe.ProbeFault
import kotlin.math.roundToInt

/**
 * What a screen reader says for the graph: the host, its state, the newest reading, then the same
 * numbers as the statistics.
 */
internal fun panelSummary(
    host: String,
    paused: Boolean,
    fault: ProbeFault?,
    reading: Reading?,
    stats: PanelStats,
    windowMs: Long,
    s: Strings,
): String = buildString {
    append(host).append(". ")
    if (paused) append(s.paused).append(". ")
    fault?.let { append(it.kind.message(s)).append(". ") }
    append(
        when (reading?.kind) {
            PingKind.REPLY -> reading.rttMs?.let { s.a11yLatestRtt(it.roundToInt()) } ?: s.a11yNoReading
            PingKind.TIMEOUT -> s.a11yLatestTimedOut
            PingKind.LOCAL_FAULT -> s.a11yLatestFault
            PingKind.INTERRUPTED -> s.a11yLatestInterrupted
            PingKind.PENDING, PingKind.UNOBSERVED, null -> s.a11yNoReading
        },
    )
    append(' ').append(s.a11yOverLastSeconds(windowMs / 1_000)).append(' ')
    when {
        stats.sent > 0 -> {
            append(s.a11ySentLost(stats.sent, stats.lost))
            stats.average?.let { append(s.a11yAverage(it.roundToInt())) }
            stats.best?.let { append(s.a11yBest(it.roundToInt())) }
            stats.worst?.let { append(s.a11yWorst(it.roundToInt())) }
        }
        stats.waiting > 0 -> append(s.a11yPendingProbes(stats.waiting))
        else -> append(s.a11yNoProbesSent)
    }
    if (stats.faults > 0) append(". ").append(s.a11yExcludedFaults(stats.faults))
    if (stats.interrupted > 0) append(". ").append(s.a11yInterrupted(stats.interrupted))
    append(".")
}
