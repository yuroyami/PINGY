package com.yuroyami.pingy.ui.graph

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import com.yuroyami.pingy.probe.CoreClock
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * The one frame loop of the cockpit. Every graph that moves shows the same moment.
 *
 * It asks for a frame only while a graph follows it, see [follow].
 */
@Stable
internal class FrameClock(val core: CoreClock) {
    /** The time of the newest frame. It drives the effects that fade. */
    var frameMs: Long by mutableLongStateOf(0L)
        private set

    /** The moment of the newest frame, on the clock of the samples. */
    var nowUs: Long by mutableLongStateOf(core.nowUs())
        private set

    private val followers = MutableStateFlow(0)

    /** Reads the time now. A graph that starts to move calls this, because the last frame can be old. */
    fun refresh() {
        nowUs = core.nowUs()
    }

    /** Keeps the frames coming until the caller is cancelled. */
    suspend fun follow(): Nothing {
        followers.update { it + 1 }
        try {
            awaitCancellation()
        } finally {
            followers.update { it - 1 }
        }
    }

    /** The loop. The cockpit runs it once. */
    suspend fun run() {
        followers.map { it > 0 }.distinctUntilChanged().collectLatest { followed ->
            while (followed) {
                withFrameMillis {
                    frameMs = it
                    refresh()
                }
            }
        }
    }
}
