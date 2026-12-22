package com.yuroyami.pingy.state

import kotlin.math.nextDown
import kotlin.math.nextUp
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A saved file is not trusted: it can be edited by hand, damaged, or older than the app. */
class SettingsTest {

    @Test
    fun an_interval_that_would_overflow_the_probe_loop_is_limited() {
        assertEquals(600_000L, PanelSettings("1.1.1.1", intervalMs = Long.MAX_VALUE).inRange().intervalMs)
        assertEquals(0L, PanelSettings("1.1.1.1", intervalMs = -5_000L).inRange().intervalMs)
    }

    @Test
    fun every_number_ends_up_in_its_range() {
        val low = PanelSettings("a", 0L, Int.MIN_VALUE, Int.MIN_VALUE, -1f, Long.MIN_VALUE, -1f).inRange()
        val high = PanelSettings("a", 0L, Int.MAX_VALUE, Int.MAX_VALUE, 99f, Long.MAX_VALUE, 99f).inRange()
        assertEquals(PanelSettings("a", 0L, 16, 50, 0f, 1_000L, 0.05f), low)
        assertEquals(PanelSettings("a", 0L, 480, 10_000, 20f, 300_000L, 0.9f), high)
    }

    @Test
    fun a_number_that_is_not_finite_becomes_the_default() {
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            val fixed = PanelSettings("a", angleOfAttack = bad, canvasHeightFraction = bad).inRange()
            assertEquals(PanelSettings("a"), fixed)
        }
    }

    @Test
    fun a_saved_host_passes_the_parser_of_the_text_field() {
        for (bad in listOf("", "   ", "bad\u0000host", "admin:secret@192.0.2.1", "[::1]", "999.1.1.1", "example.com:8080")) {
            assertNull(PanelSettings(bad).validated(), "`$bad` was accepted")
        }
        assertEquals("example.com", assertNotNull(PanelSettings(" https://example.com./x ").validated()).host)
    }

    @Test
    fun tuning_moves_only_the_slider_values() {
        val mine = PanelSettings("a", roof = 300, paused = true, remember = false)
        val result = mine.withTuningOf(PanelSettings("b", intervalMs = 50, packetSize = 64))
        assertEquals(PanelSettings("a", intervalMs = 50, packetSize = 64, paused = true, remember = false), result)
    }

    private val sliders = mapOf(
        "intervalMs" to Sliders.intervalMs,
        "packetSize" to Sliders.packetSize,
        "roof" to Sliders.roof,
        "angleOfAttack" to Sliders.angleOfAttack,
        "timeframeMs" to Sliders.timeframeMs,
        "canvasHeightFraction" to Sliders.canvasHeightFraction,
    )

    @Test
    fun a_slider_value_just_beside_a_stop_lands_on_the_stop() {
        for ((name, slider) in sliders) {
            for (i in 0..slider.steps + 1) {
                // Material divides the range into steps + 1 equal parts.
                val at = i.toFloat() / (slider.steps + 1)
                val material = (1 - at) * slider.range.start + at * slider.range.endInclusive
                val exact = slider.stop(material)
                val tolerance = (slider.range.endInclusive - slider.range.start) / 10_000
                assertEquals(material, exact, tolerance, "$name has another stop $i than the slider")
                assertEquals(exact, slider.stop(exact.nextDown()), "$name below stop $i")
                assertEquals(exact, slider.stop(exact.nextUp()), "$name above stop $i")
            }
        }
        assertEquals(39, Sliders.angleOfAttack.steps, "40 steps put no stop at the default of 15")
        assertEquals(256, Sliders.packetSize.stop(255.99998f).roundToInt())
        assertEquals(22_000, Sliders.timeframeMs.stop(21_999.998f).roundToInt())
    }

    @Test
    fun every_default_is_a_stop_of_its_slider() {
        val default = PanelSettings("a")
        val values = mapOf(
            "intervalMs" to default.intervalMs.toFloat(),
            "packetSize" to default.packetSize.toFloat(),
            "roof" to default.roof.toFloat(),
            "angleOfAttack" to default.angleOfAttack,
            "timeframeMs" to default.timeframeMs.toFloat(),
            "canvasHeightFraction" to default.canvasHeightFraction,
        )
        for ((name, slider) in sliders) {
            val value = values.getValue(name)
            assertEquals(value, slider.stop(value), "the default of $name is not a stop")
        }
    }

    @Test
    fun a_saved_value_outside_the_slider_is_kept_and_the_thumb_sits_at_the_end() {
        val old = PanelSettings("a", intervalMs = 60_000L, roof = 9_000).inRange()
        assertEquals(60_000L, old.intervalMs)
        assertEquals(9_000, old.roof)
        assertEquals(2_000f, Sliders.intervalMs.thumb(old.intervalMs.toFloat()))
        assertEquals(2_000f, Sliders.roof.thumb(old.roof.toFloat()))
    }

    @Test
    fun no_slider_offers_a_value_that_a_saved_file_may_not_hold() {
        assertTrue(Sliders.intervalMs.range.endInclusive <= Limits.intervalMs.last)
        assertTrue(Sliders.packetSize.range.start >= Limits.packetSize.first && Sliders.packetSize.range.endInclusive <= Limits.packetSize.last)
        assertTrue(Sliders.roof.range.start >= Limits.roof.first && Sliders.roof.range.endInclusive <= Limits.roof.last)
        assertTrue(Sliders.timeframeMs.range.start >= Limits.timeframeMs.first && Sliders.timeframeMs.range.endInclusive <= Limits.timeframeMs.last)
        assertTrue(Sliders.canvasHeightFraction.range.start in Limits.canvasHeightFraction && Sliders.canvasHeightFraction.range.endInclusive in Limits.canvasHeightFraction)
        assertEquals(Limits.angleOfAttack, Sliders.angleOfAttack.range)
    }
}
