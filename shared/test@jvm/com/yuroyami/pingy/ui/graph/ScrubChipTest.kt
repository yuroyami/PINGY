package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.yuroyami.pingy.i18n.ArStrings
import com.yuroyami.pingy.probe.Outcome
import com.yuroyami.pingy.probe.SampleWindow
import com.yuroyami.pingy.ui.theme.CockpitColors
import kotlin.test.Test
import kotlin.test.assertEquals

/** The words in the chip under the finger. */
class ScrubChipTest {

    private val samples = SampleWindow().apply {
        reset(0, 1)
        put(0, 0L, Outcome.reply(25_000).bits)
    }
    private val frame = GraphFrame().apply {
        reserve(1)
        count = 1
        levelMs[0] = 25
        ageMs[0] = 1_200f
    }

    @Test
    fun a_left_to_right_chip_has_no_marks() =
        assertEquals("25 ms · 1.2s", painter(LayoutDirection.Ltr).describe(frame, samples, 0))

    @Test
    fun a_right_to_left_chip_keeps_each_number_with_its_unit() = assertEquals(
        "\u206625 ms\u2069 · \u20661.2s\u2069", painter(LayoutDirection.Rtl).describe(frame, samples, 0),
    )

    private fun painter(line: LayoutDirection) = ScrubPainter(
        measurer = TextMeasurer(createFontFamilyResolver(), Density(1f), line),
        family = FontFamily.Default,
        colors = CockpitColors,
        table = PingColorTable(CockpitColors),
        strings = ArStrings,
        textScale = 1f,
        line = line,
    )
}
