package com.yuroyami.pingy.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/** Every animation asks here for its timing. With [reduced] on, a change lands at once. */
@Immutable
class Motion(val reduced: Boolean) {

    fun <T> tween(durationMs: Int, delayMs: Int = 0): FiniteAnimationSpec<T> =
        if (reduced) snap() else androidx.compose.animation.core.tween(durationMs, delayMs)

    fun <T> settle(): FiniteAnimationSpec<T> = if (reduced) snap() else spring()

    fun enter(full: EnterTransition): EnterTransition = if (reduced) EnterTransition.None else full

    fun exit(full: ExitTransition): ExitTransition = if (reduced) ExitTransition.None else full

    fun swap(full: ContentTransform): ContentTransform =
        if (reduced) ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null) else full
}

internal val LocalMotion = staticCompositionLocalOf { Motion(reduced = false) }
