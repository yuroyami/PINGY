package com.yuroyami.pingy.ui.graph

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs

/** What the first movement of a finger means. */
private enum class Touch { TAP, SCRUB, SCROLL }

/**
 * A tap, and a finger that holds the graph of [view] and moves over its samples. The hold starts with a
 * sideways drag or with a long press.
 *
 * A drag up or down stays free, so the list around the graph can scroll. [onTap] must stay valid for as
 * long as [view] does.
 */
internal fun Modifier.graphGestures(view: ViewTime, onTap: () -> Unit): Modifier = pointerInput(view) {
    awaitEachGesture {
        val down = awaitFirstDown()
        when (awaitTouch(down, onScrub = view::hold)) {
            Touch.TAP -> onTap()
            Touch.SCROLL -> Unit
            Touch.SCRUB -> try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    // Consumed too when the finger lifts, so nothing behind the graph takes it for a tap.
                    change.consume()
                    if (!change.pressed) break
                    view.moveCursor(change.position.x)
                }
            } finally {
                view.release()
            }
        }
    }
}

/** Waits until the finger lifts, moves far enough, or rests for the time of a long press. */
private suspend fun AwaitPointerEventScope.awaitTouch(down: PointerInputChange, onScrub: (Float) -> Unit): Touch {
    var x = down.position.x
    val touch = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        var travel = Offset.Zero
        var touch: Touch? = null
        while (touch == null) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: continue
            travel += change.positionChange()
            x = change.position.x
            touch = when {
                !change.pressed -> Touch.TAP
                travel.getDistance() <= viewConfiguration.touchSlop -> null
                abs(travel.x) < abs(travel.y) -> Touch.SCROLL
                else -> Touch.SCRUB.also { change.consume() }
            }
        }
        touch
    } ?: Touch.SCRUB
    if (touch == Touch.SCRUB) onScrub(x)
    return touch
}
