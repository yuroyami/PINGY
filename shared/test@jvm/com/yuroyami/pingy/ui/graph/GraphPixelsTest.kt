package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.ui.harness.PixelImage
import com.yuroyami.pingy.ui.harness.SceneSize
import com.yuroyami.pingy.ui.harness.renderScene
import com.yuroyami.pingy.ui.theme.CockpitColors
import com.yuroyami.pingy.ui.theme.PingyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a person must be able to see on the graph. Whole screens are in [com.yuroyami.pingy.ui.ScreenPixelsTest]. */
class GraphPixelsTest {

    private val size = SceneSize(500, 200, density = 1f)

    /** A reply 4 s ago, a loss from 3 s to 2 s ago, and a fault of this device from then on. */
    private val history = TestHistory(
        listOf(
            TestSample(4_000_000, PingKind.REPLY, rttUs = 60_000),
            TestSample(3_000_000, PingKind.TIMEOUT),
            TestSample(2_000_000, PingKind.LOCAL_FAULT, fault = LocalFault.SEND_FAILED),
        ),
    )

    @Test
    fun a_lost_probe_has_a_red_strip_at_the_bottom_and_a_local_fault_has_none() {
        for (style in GraphStyle.entries) {
            val picture = draw(style)
            assertTrue(picture.isRed(250, 198), "$style: the loss is not visible")
            assertTrue(!picture.isRed(250, 190), "$style: the strip is too high")
            assertTrue(!picture.isRed(150, 198), "$style: the reply is marked as lost")
            assertTrue(!picture.isRed(400, 198), "$style: the fault of this device is marked as lost")
        }
    }

    @Test
    fun one_loss_in_a_long_window_is_still_two_pixels_wide() {
        val dense = (0..200).map {
            TestSample(20_000_000 + (200L - it) * 10_000, if (it == 100) PingKind.TIMEOUT else PingKind.REPLY, rttUs = 20_000)
        }
        val picture = draw(GraphStyle.PINGLETTES, TestHistory(dense), timeframeMs = 60_000)
        assertTrue((0 until size.widthPx).count { picture.isRed(it, 198) } >= 2)
    }

    @Test
    fun every_host_is_whole_on_a_phone() {
        // The first scene of a process loads the text engine, which the measurer needs.
        draw(GraphStyle.PINGLETTES)
        val density = Density(2f)
        // A phone of 360 dp, without the edges of the screen.
        val room = density.addressRoom(336 * 2f)
        for (host in listOf("1.1.1.1", "connectivitycheck.gstatic.com", "${"a".repeat(63)}.".repeat(3) + "example.com")) {
            val line = hud(host, density).addressLayout(room)
            assertTrue(line.size.width <= room && !line.hasVisualOverflow && !line.isLineEllipsized(0), "$host is cut")
        }
    }

    @Test
    fun a_wide_host_keeps_its_last_label_even_at_the_smallest_size() {
        draw(GraphStyle.PINGLETTES)
        val host = "${"w".repeat(63)}.".repeat(3) + "w".repeat(61)
        for (scale in listOf(1f, 1.5f, 2f, 3f)) {
            val density = Density(scale)
            val room = density.addressRoom(336 * scale)
            val layout = hud(host, density).addressLayout(room)
            assertTrue(layout.size.width <= room && !layout.hasVisualOverflow, "density $scale")
            assertTrue((0 until layout.lineCount).none { layout.isLineEllipsized(it) })
            assertEquals(host.length, layout.getLineEnd(layout.lineCount - 1))
            assertEquals(1, hud("1.1.1.1", density).addressLayout(room).lineCount)
        }
    }

    private fun hud(host: String, density: Density) = HudPainter(
        TextMeasurer(createFontFamilyResolver(), density, LayoutDirection.Ltr, cacheSize = 0),
        FontFamily.Default, CockpitColors, host, textScale = 1f,
    )

    private fun draw(style: GraphStyle, samples: TestHistory = history, timeframeMs: Long = 5_000): PixelImage {
        val time = object : GraphTime {
            override val frameMs = 0L
            override val viewUs = samples.endUs
            override val cursorX = Float.NaN
        }
        val hidden = object : GraphReadout {
            override val text = null
            override val color = Color.White
        }
        val picture = renderScene(size) {
            PingyTheme(reduceMotion = true) {
                GraphCanvas(samples.new::window, GraphConfig(style, 1_000, 15f, timeframeMs), time, hidden, "1.1.1.1")
            }
        }
        assertEquals(size.widthPx, picture.width)
        return picture
    }

    private fun PixelImage.isRed(x: Int, y: Int): Boolean {
        fun channel(at: Int) = rgba[(y * width + x) * 4 + at].toInt() and 0xff
        return channel(0) > 200 && channel(1) < 110 && channel(2) < 110
    }
}
