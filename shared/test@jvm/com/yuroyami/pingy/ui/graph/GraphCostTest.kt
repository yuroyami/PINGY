package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.ui.theme.CockpitColors
import com.yuroyami.pingy.ui.theme.readablePingColor
import org.jetbrains.skia.Picture
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The limit for one frame with 10 ms between probes. A frame has 16 ms, and garbage makes it late. */
private const val MOST_BYTES = 64L * 1024

/** What one frame costs: the bytes it allocates, and the time to record and to rasterize it. */
class GraphCostTest {

    private val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    private val table = PingColorTable(CockpitColors)
    private val density = Density(3f)
    private val size = Size(1_008f, 480f)

    private fun allocatedBy(block: () -> Unit): Long {
        val before = threads.currentThreadAllocatedBytes
        block()
        return threads.currentThreadAllocatedBytes - before
    }

    /** The meter itself allocates nothing after its first use, or the zero below would mean nothing. */
    @Test
    fun the_meter_sees_an_allocation() {
        repeat(5) { allocatedBy { } }
        assertEquals(0L, allocatedBy { })
        assertTrue(allocatedBy { keep = LongArray(4) } >= 32)
    }

    private var keep: Any? = null

    @Test
    fun a_projection_allocates_nothing() {
        for (style in GraphStyle.entries) for (births in listOf(false, true)) {
            val history = TestHistory.mixed(seed = 1, everyMs = 10)
            val samples = history.window()
            val scale = GraphScale(GraphConfig(style, 1_000, 15f, 5_000), size.width, size.height)
            val projector = GraphProjector(table)
            val frame = GraphFrame()
            var at = 0L
            fun frames(count: Int) = repeat(count) {
                at += 16_000
                projector.project(samples, history.endUs + at % 900_000, scale, 7.5f, births, frame)
            }
            frames(3_000)
            val started = System.nanoTime()
            val bytes = allocatedBy { frames(500) }
            val us = (System.nanoTime() - started) / 500 / 1_000
            println("projection $style births=$births: $bytes bytes in 500 frames, $us us each, ${frame.count} slots")
            assertEquals(0L, bytes, "$style with births=$births")
        }
    }

    @Test
    fun a_frame_allocates_little() {
        val load = ManagementFactory.getOperatingSystemMXBean().systemLoadAverage
        println("cost: machine load $load on ${Runtime.getRuntime().availableProcessors()} processors")
        for (everyMs in listOf(200, 10)) for (style in GraphStyle.entries) {
            val history = TestHistory.mixed(seed = 1, everyMs = everyMs)
            val cost = measure(frame(history, style))
            println("cost $style, one probe per $everyMs ms: $cost")
            assertTrue(cost.recordBytes < MOST_BYTES, "$style allocates ${cost.recordBytes} bytes for each frame")
        }
    }

    // ---- fixture

    private class Cost(val recordUs: Double, val recordBytes: Long, val rasterUs: Double) {
        override fun toString() =
            "record ${recordUs.toInt()} us and ${recordBytes / 1024} KB, raster ${rasterUs.toInt()} us"
    }

    /**
     * Medians, taken after a warm-up. Every frame shows a later moment and a new number colour.
     */
    private fun measure(draw: DrawScope.(Long) -> Unit): Cost {
        val scope = CanvasDrawScope()
        val surface = Surface.makeRasterN32Premul(size.width.toInt(), size.height.toInt())
        var frame = 0L
        fun record(): Picture {
            frame++
            val recorder = PictureRecorder()
            val canvas = recorder.beginRecording(Rect.makeWH(size.width, size.height)).asComposeCanvas()
            scope.draw(density, LayoutDirection.Ltr, canvas, size) { draw(frame * 16 % 900) }
            return recorder.finishRecordingAsPicture().also { recorder.close() }
        }
        repeat(400) { record().close() }
        val recordNs = LongArray(300)
        val rasterNs = LongArray(300)
        val bytes = LongArray(300)
        for (run in 0 until 300) {
            val allocated = threads.currentThreadAllocatedBytes
            val started = System.nanoTime()
            val picture = record()
            recordNs[run] = System.nanoTime() - started
            bytes[run] = threads.currentThreadAllocatedBytes - allocated
            val rasterStarted = System.nanoTime()
            surface.canvas.drawPicture(picture)
            rasterNs[run] = System.nanoTime() - rasterStarted
            picture.close()
        }
        surface.close()
        return Cost(recordNs.median() / 1_000.0, bytes.median(), rasterNs.median() / 1_000.0)
    }

    private fun LongArray.median(): Long = sorted()[size / 2]

    private fun numberColor(ms: Long): Color = readablePingColor((ms * 7 % 1_500).toInt())

    private fun frame(history: TestHistory, style: GraphStyle): DrawScope.(Long) -> Unit {
        val renderer = GraphRenderer(table, CockpitColors, GraphRules())
        val measurer = TextMeasurer(createFontFamilyResolver(), density, LayoutDirection.Ltr, cacheSize = 0)
        val hud = HudPainter(measurer, FontFamily.Default, CockpitColors, "1.1.1.1", 1f)
        val scrub = ScrubPainter(measurer, FontFamily.Default, CockpitColors, table, EnStrings, 1f, LayoutDirection.Ltr)
        val config = GraphConfig(style, 1_000, 15f, 5_000)
        val time = object : GraphTime {
            override var frameMs = 0L
            override val viewUs get() = history.endUs + frameMs * 1_000
            override val cursorX = Float.NaN
        }
        val readout = object : GraphReadout {
            override val text = "124 ms"
            override val color get() = numberColor(time.frameMs)
        }
        return { ms ->
            time.frameMs = ms
            renderer.draw(this, config, history.new::window, time, readout, hud, scrub, animated = true)
        }
    }
}
