package com.yuroyami.pingy.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

// Unicode marks. Text between them keeps its own order and does not change the order around it.
private const val LEFT_TO_RIGHT_ISOLATE = '\u2066'
private const val POP_ISOLATE = '\u2069'

/**
 * Keeps a number and its unit in order on a right-to-left line: `25 ms`, not `ms 25`.
 *
 * A left-to-right line needs no marks and gets none. Do not use it for text that is only spoken.
 */
internal fun leftToRight(text: String, line: LayoutDirection): String =
    if (line == LayoutDirection.Rtl) "$LEFT_TO_RIGHT_ISOLATE$text$POP_ISOLATE" else text

/** [leftToRight] for the layout direction at this place in the tree. */
@Composable
@ReadOnlyComposable
internal fun leftToRight(text: String): String = leftToRight(text, LocalLayoutDirection.current)
