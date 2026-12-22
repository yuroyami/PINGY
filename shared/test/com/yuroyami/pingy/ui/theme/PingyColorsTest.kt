package com.yuroyami.pingy.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Text colours against the surfaces that they land on. */
class PingyColorsTest {

    private val colors = CockpitColors
    private val surfaces = listOf(
        "statistics strip" to colors.statsDeck,
        "settings deck" to colors.settingsDeck,
        "cockpit" to colors.cockpit,
    )

    @Test
    fun every_latency_is_readable_as_text_on_every_surface() {
        for ((name, surface) in surfaces) {
            for (ms in 0..PING_COLOR_MAX_MS) assertReadable("$ms ms", readablePingColor(ms, surface), name, surface)
        }
    }

    @Test
    fun the_fixed_text_colours_are_readable_too() {
        val texts = listOf(
            "title" to colors.title,
            "text" to colors.text,
            "label" to colors.label,
            "notice" to colors.notice,
            "brand" to colors.brand,
        )
        for ((name, surface) in surfaces) for ((token, color) in texts) assertReadable(token, color, name, surface)
    }

    @Test
    fun a_colour_that_already_passes_is_left_alone() {
        // Around 200 ms the scale is bright yellow-green and needs no help.
        assertEquals(pingColor(200), readablePingColor(200))
    }

    @Test
    fun contrast_goes_from_one_to_twenty_one() {
        assertEquals(1.0, contrastRatio(Color.White, Color.White), 0.001)
        assertEquals(21.0, contrastRatio(Color.White, Color.Black), 0.001)
    }

    private fun assertReadable(token: String, color: Color, name: String, surface: Color) {
        val ratio = contrastRatio(color, surface)
        assertTrue(ratio >= 4.5, "$token on the $name reads at ${(ratio * 100).toInt() / 100.0} to 1")
    }
}
