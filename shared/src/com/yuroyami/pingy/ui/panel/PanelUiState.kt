package com.yuroyami.pingy.ui.panel

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.probe.Outcome
import com.yuroyami.pingy.probe.ProbePhase
import com.yuroyami.pingy.probe.ProbeStatus
import com.yuroyami.pingy.probe.SampleWindow
import com.yuroyami.pingy.state.Deck
import com.yuroyami.pingy.state.PanelSession
import com.yuroyami.pingy.ui.graph.FrameClock
import com.yuroyami.pingy.ui.graph.GraphRules
import com.yuroyami.pingy.ui.graph.ViewTime
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** How often the big number may change. A fast target answers more often than a person can read. */
private const val READING_EVERY_MS = 150L
private const val STATS_EVERY_MS = 400L

/** With reduced motion, a graph looks for new samples this often, and moves only when there are any. */
private const val STEP_EVERY_MS = 250L

/** A reply gets old when a later probe waits this long, and longer than two such round trips. */
private const val OLD_AFTER_US = 1_000_000L

/** How many samples the list in the deck shows. */
private const val RECENT_SAMPLES = 20

/** The big number on the graph: the newest outcome, without the probes in the air. */
@Immutable
internal data class Reading(
    val kind: PingKind,
    /** The round trip in milliseconds. Null unless [kind] is a reply. */
    val rttMs: Double?,
    /** True when later probes wait so long that the number may no longer be right. */
    val isOld: Boolean = false,
)

/** One row of the list of samples. [index] names the sample for good. */
@Immutable
internal data class RecentSample(val index: Long, val outcome: Outcome, val ageMs: Long)

/**
 * What one panel shows, read from its probe outside the composition.
 *
 * It lives longer than the list item of the panel. So a panel that scrolls away and comes back still
 * has its numbers. Use it on the main thread only.
 */
@Stable
internal class PanelUiState(
    private val session: PanelSession,
    private val clock: FrameClock,
    private val rules: GraphRules = GraphRules(),
) {
    private val history = session.probe.history
    private val buffer = SampleWindow()

    /** True after the probe ran while this state watched it. */
    private var sawItRun = false

    val host: String get() = session.host
    val status: StateFlow<ProbeStatus> get() = session.probe.status
    val deck: StateFlow<Deck> get() = session.deck

    val view = ViewTime(history, clock)

    /** Null until the first outcome. */
    var reading: Reading? by mutableStateOf(null)
        private set

    var stats: PanelStats by mutableStateOf(PanelStats.EMPTY)
        private set

    init {
        if (!status.value.phase.probes) view.restAt(endOfHistory())
    }

    /** Keeps everything current until the caller is cancelled. The panel runs it while it is composed. */
    suspend fun watch(reducedMotion: Boolean, windowMs: () -> Long): Unit = coroutineScope {
        launch { view.run() }
        status.map { it.phase.probes }.distinctUntilChanged().collectLatest { probes ->
            if (probes) watchLive(reducedMotion, windowMs) else watchStill(windowMs)
        }
    }

    private suspend fun watchLive(reducedMotion: Boolean, windowMs: () -> Long): Unit = coroutineScope {
        sawItRun = true
        launch {
            while (true) {
                if (view.cursorX.isNaN()) readNewest { it != PingKind.PENDING }
                delay(READING_EVERY_MS)
            }
        }
        launch {
            while (true) {
                measure(windowMs())
                delay(STATS_EVERY_MS)
            }
        }
        if (reducedMotion) stepWithNewSamples() else view.followPresent()
    }

    /** A stop writes a last sample at its own moment, so the end of the history is the moment of the pause. */
    private suspend fun watchStill(windowMs: () -> Long) {
        view.restAt(endOfHistory())
        readNewest { it == PingKind.REPLY || it == PingKind.TIMEOUT || it == PingKind.LOCAL_FAULT }
        if (sawItRun || rules.pausedStats) snapshotFlow(windowMs).collect { measure(it) }
    }

    private suspend fun stepWithNewSamples() {
        var shown = -1L
        while (true) {
            val revision = history.revision
            if (revision != shown) {
                shown = revision
                view.restAt(clock.core.nowUs())
            }
            delay(STEP_EVERY_MS)
        }
    }

    private fun measure(windowMs: Long) {
        val viewUs = view.viewUs
        view.window(viewUs - windowMs * 1_000, viewUs, buffer)
        stats = panelStats(buffer, viewUs, windowMs)
    }

    private inline fun readNewest(counts: (PingKind) -> Boolean) {
        val nowUs = clock.core.nowUs()
        var room = 64
        while (true) {
            history.newest(room, buffer)
            var waitingSinceUs = nowUs
            for (i in buffer.size - 1 downTo 0) {
                val outcome = buffer.outcome(i)
                if (outcome.kind == PingKind.PENDING) waitingSinceUs = buffer.sentAtUs(i)
                if (!counts(outcome.kind)) continue
                reading = if (outcome.kind == PingKind.REPLY) {
                    val patienceUs = maxOf(OLD_AFTER_US, outcome.rttUs * 2L)
                    Reading(outcome.kind, outcome.rttUs / 1_000.0, isOld = nowUs - waitingSinceUs > patienceUs)
                } else {
                    Reading(outcome.kind, rttMs = null)
                }
                return
            }
            if (buffer.size < room) return
            room *= 8
        }
    }

    private fun endOfHistory(): Long {
        history.newest(1, buffer)
        return if (buffer.size > 0) buffer.sentAtUs(0) else 0L
    }

    /** The newest samples, newest first, with their age right now. */
    fun recentSamples(): List<RecentSample> {
        val nowUs = clock.core.nowUs()
        history.newest(RECENT_SAMPLES, buffer)
        return List(buffer.size) {
            val i = buffer.size - 1 - it
            val ageMs = ((nowUs - buffer.sentAtUs(i)) / 1_000).coerceAtLeast(0)
            RecentSample(buffer.index(i), buffer.outcome(i), ageMs)
        }
    }
}

/** True while time matters to the panel. A paused panel, or one without ICMP on this system, stands still. */
private val ProbePhase.probes: Boolean get() = this != ProbePhase.PAUSED && this != ProbePhase.UNSUPPORTED
