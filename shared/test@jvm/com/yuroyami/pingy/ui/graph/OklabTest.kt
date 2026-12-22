package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.yuroyami.pingy.ui.theme.pingColor
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OklabTest {

    private val l = FloatArray(2)
    private val a = FloatArray(2)
    private val b = FloatArray(2)

    private fun mix(t: Float, toWhite: Boolean): Int {
        val x = l[0] + (l[1] - l[0]) * t
        val y = a[0] + (a[1] - a[0]) * t
        val z = b[0] + (b[1] - b[0]) * t
        return if (toWhite) Oklab.toArgb((x + 1f) / 2f, y / 2f, z / 2f) else Oklab.toArgb(x, y, z)
    }

    private fun distance(first: Int, second: Int): Int =
        listOf(16, 8, 0).maxOf { abs((first shr it and 0xFF) - (second shr it and 0xFF)) }

    @Test
    fun a_colour_survives_the_way_there_and_back() {
        for (red in 0..255 step 15) for (green in 0..255 step 15) for (blue in 0..255 step 15) {
            val argb = Color(red, green, blue).toArgb()
            Oklab.fromArgb(argb, l, a, b, 0)
            assertTrue(distance(argb, Oklab.toArgb(l[0], a[0], b[0])) <= 1, "($red, $green, $blue)")
        }
    }

    @Test
    fun white_is_one_zero_zero() {
        Oklab.fromArgb(Color.White.toArgb(), l, a, b, 0)
        assertEquals(1f, l[0], 0.0001f)
        assertEquals(0f, a[0], 0.0001f)
        assertEquals(0f, b[0], 0.0001f)
    }

    @Test
    fun a_slope_has_the_colours_of_a_compose_mix() {
        val worst = worstDistance(toWhite = false) { it }
        println("a slope differs from Compose by at most $worst of 255")
        assertTrue(worst <= 2, "a channel differs by $worst")
    }

    /** Compose cuts a mix to sRGB before it goes on to white, and the painter does not. */
    @Test
    fun a_crest_is_close_to_a_compose_mix() {
        val worst = worstDistance(toWhite = true) { lerp(it, Color.White, 0.5f) }
        println("a crest differs from Compose by at most $worst of 255")
        assertTrue(worst <= 4, "a channel differs by $worst")
    }

    private fun worstDistance(toWhite: Boolean, finish: (Color) -> Color): Int {
        var worst = 0
        for (from in 0..2_000 step 37) for (to in 0..2_000 step 41) {
            Oklab.fromArgb(pingColor(from).toArgb(), l, a, b, 0)
            Oklab.fromArgb(pingColor(to).toArgb(), l, a, b, 1)
            for (t in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
                val expected = finish(lerp(pingColor(from), pingColor(to), t)).toArgb()
                worst = maxOf(worst, distance(expected, mix(t, toWhite)))
            }
        }
        return worst
    }
}
