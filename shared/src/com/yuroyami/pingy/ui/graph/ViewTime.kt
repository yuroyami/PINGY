package com.yuroyami.pingy.ui.graph

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yuroyami.pingy.probe.PingHistory
import com.yuroyami.pingy.probe.SampleWindow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

/** How long a released graph takes to glide back to the present. */
private const val GLIDE_US = 350_000L

/** Stands for "the right edge is the present". */
private const val PRESENT = Long.MIN_VALUE

/**
 * Which moment one graph shows at its right edge, and the samples that belong to it.
 *
 * The edge follows the present, or it rests at a moment, for example the end of a paused history.
 * While a finger holds the graph, both the moment and the samples stay as they are.
 *
 * Use it on the main thread only.
 */
@Stable
internal class ViewTime(private val history: PingHistory, private val clock: FrameClock) : GraphTime, SampleSource {

    /** What a finger holds: a moment and a copy of every sample up to it. */
    private class Held(val viewUs: Long, val samples: SampleWindow)

    private var held: Held? by mutableStateOf(null)
    private var restUs by mutableLongStateOf(PRESENT)

    override var cursorX: Float by mutableFloatStateOf(Float.NaN)
        private set

    // The last release. The view starts behind the present and catches up with it.
    private var releasedUs = 0L
    private var behindUs = 0L

    /** The time of the last frame before the graph stood still, so no effect fades in the meantime. */
    private var stillFrameMs = 0L

    private val moves = MutableStateFlow(false)

    /** A graph that nobody sees needs no frames. */
    var onScreen = false
        set(value) {
            field = value
            updateMoves()
        }

    private val isStill: Boolean get() = held != null || restUs != PRESENT

    override val frameMs: Long get() = if (isStill) stillFrameMs else clock.frameMs

    override val viewUs: Long
        get() {
            held?.let { return it.viewUs }
            if (restUs != PRESENT) return restUs
            val nowUs = clock.nowUs
            val progress = (nowUs - releasedUs) / GLIDE_US.toDouble()
            return if (progress >= 1.0) nowUs else nowUs - (behindUs * (1.0 - easeOutCubic(progress))).toLong()
        }

    override fun window(fromUs: Long, toUs: Long, out: SampleWindow) {
        val samples = held?.samples
        if (samples == null) history.window(fromUs, toUs, out) else samples.copyFrom(fromUs, out)
    }

    /** Follows the present from now on. */
    fun followPresent() {
        if (restUs == PRESENT) return
        behindUs = 0L
        restUs = PRESENT
        updateMoves()
    }

    /** Rests at [atUs]. A graph that a finger holds goes there on release. */
    fun restAt(atUs: Long) {
        if (!isStill) stillFrameMs = clock.frameMs
        restUs = atUs
        updateMoves()
    }

    /** A finger holds the graph at [x], in pixels. */
    fun hold(x: Float) {
        if (held != null) return
        val atUs = viewUs
        if (!isStill) stillFrameMs = clock.frameMs
        held = Held(atUs, SampleWindow().also { history.window(Long.MIN_VALUE, atUs, it) })
        cursorX = x
        updateMoves()
    }

    fun moveCursor(x: Float) {
        if (held != null) cursorX = x
    }

    /** The finger is gone. A graph that followed the present glides back to it. */
    fun release() {
        val from = held ?: return
        clock.refresh()
        releasedUs = clock.nowUs
        behindUs = clock.nowUs - from.viewUs
        held = null
        cursorX = Float.NaN
        updateMoves()
    }

    /** Follows the frame clock while this graph moves. The panel runs it while it is composed. */
    suspend fun run() {
        moves.collectLatest { if (it) clock.follow() }
    }

    private fun updateMoves() {
        val now = onScreen && !isStill
        if (now && !moves.value) clock.refresh()
        moves.value = now
    }
}

/** A fast start and a soft landing. */
private fun easeOutCubic(progress: Double): Double {
    val left = 1.0 - progress.coerceIn(0.0, 1.0)
    return 1.0 - left * left * left
}

/** Copies the samples from [fromUs] on, with the last one before it, as [PingHistory.window] does. */
private fun SampleWindow.copyFrom(fromUs: Long, out: SampleWindow) {
    var first = size
    while (first > 0) {
        first--
        if (sentAtUs(first) < fromUs) break
    }
    out.reset(index(first), size - first)
    for (i in 0 until out.size) out.put(i, sentAtUs(first + i), outcome(first + i).bits)
}
