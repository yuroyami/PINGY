package com.yuroyami.pingy.ui.graph

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs

/** What the first movement of a finger means. */
private enum class Touch { TAP, LONG_PRESS, SCRUB, SCROLL }

/**
 * A tap, a long press, and a sideways drag that holds the graph of [view] and moves over its samples.
 *
 * A drag up or down stays free, so the list around the graph can scroll. The callbacks must stay valid
 * for as long as [view] does.
 */
internal fun Modifier.graphGestures(view: ViewTime, onTap: () -> Unit, onLongPress: () -> Unit): Modifier =
    pointerInput(view) {
        awaitEachGesture {
            val finger = awaitFirstDown().id
            when (awaitTouch(finger, onScrub = view::hold)) {
                Touch.TAP -> onTap()
                Touch.LONG_PRESS -> onLongPress()
                Touch.SCROLL -> Unit
                Touch.SCRUB -> try {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == finger } ?: break
                        if (!change.pressed) break
                        change.consume()
                        view.moveCursor(change.position.x)
                    }
                } finally {
                    view.release()
                }
            }
        }
    }

/** Waits until the finger lifts, moves far enough, or rests for the time of a long press. */
private suspend fun AwaitPointerEventScope.awaitTouch(finger: PointerId, onScrub: (Float) -> Unit): Touch =
    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        var travel = Offset.Zero
        var touch: Touch? = null
        while (touch == null) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == finger } ?: continue
            travel += change.positionChange()
            touch = when {
                !change.pressed -> Touch.TAP
                travel.getDistance() <= viewConfiguration.touchSlop -> null
                abs(travel.x) < abs(travel.y) -> Touch.SCROLL
                else -> {
                    change.consume()
                    onScrub(change.position.x)
                    Touch.SCRUB
                }
            }
        }
        touch
    } ?: Touch.LONG_PRESS
