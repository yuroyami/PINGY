package com.yuroyami.pingy.ui.graph

import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.Color
import com.yuroyami.pingy.probe.SampleWindow

/** Where the graph gets its samples: the live history, or a copy of it while the finger holds it. */
internal fun interface SampleSource {
    /** Copies the samples from [fromUs] to [toUs] into [out], with the last one before [fromUs]. */
    fun window(fromUs: Long, toUs: Long, out: SampleWindow)
}

/** What moves between two compositions. The graph reads it in the draw pass only. */
@Stable
internal interface GraphTime {
    /** The time of this frame. It drives the effects that fade, also while the graph is held. */
    val frameMs: Long

    /** The moment at the right edge, on the clock of the samples. */
    val viewUs: Long

    /** Where the finger holds the graph still, in pixels. NaN while the graph moves. */
    val cursorX: Float
}

/** What the plate says. The graph reads it in the draw pass only. */
@Stable
internal interface GraphReadout {
    /** Null hides the plate. */
    val text: String?
    val color: Color
}
