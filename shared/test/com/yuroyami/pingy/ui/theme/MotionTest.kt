package com.yuroyami.pingy.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

class MotionTest {

    @Test
    fun reduced_motion_changes_land_at_once() {
        val motion = Motion(reduced = true)
        assertIs<SnapSpec<Float>>(motion.tween<Float>(200, delayMs = 50))
        assertIs<SnapSpec<Float>>(motion.settle<Float>())
        assertEquals(EnterTransition.None, motion.enter(fadeIn()))
        assertEquals(ExitTransition.None, motion.exit(fadeOut()))
    }

    @Test
    fun full_motion_keeps_the_timing_it_is_given() {
        val motion = Motion(reduced = false)
        val spec = assertIs<TweenSpec<Float>>(motion.tween<Float>(200, delayMs = 50))
        assertEquals(200, spec.durationMillis)
        assertEquals(50, spec.delay)
        val enter = fadeIn()
        assertSame(enter, motion.enter(enter))
    }
}
