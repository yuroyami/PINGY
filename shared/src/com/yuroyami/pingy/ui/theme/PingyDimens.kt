package com.yuroyami.pingy.ui.theme

import androidx.compose.ui.unit.dp

/** Sizes that more than one component shares. */
object PingyDimens {
    /** Space between the window edge and every panel and strip. */
    val screenEdge = 12.dp

    /** Outer corner of a panel. */
    val chassisCorner = 16.dp

    /** Corner of the command strip and of its preset list. */
    val stripCorner = 26.dp

    /** Lines between surfaces. */
    val hairline = 1.dp

    /** The smallest side of anything a finger presses. */
    val touchTarget = 48.dp

    /** Icons that lie on the graph. */
    val graphControlIcon = 17.dp

    /** Space between a plate on the graph and the edge of the graph. */
    val plateMargin = 6.dp

    /** The corner of the graph that belongs to the four buttons, with [plateMargin]. */
    val controlsWidth = 194.dp
    val controlsHeight = 42.dp

    /** Corner of the plates that lie on the graph. */
    val plateCorner = 9.dp
}
