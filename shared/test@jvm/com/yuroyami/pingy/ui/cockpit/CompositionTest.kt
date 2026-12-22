package com.yuroyami.pingy.ui.cockpit

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import com.yuroyami.pingy.ui.harness.FAST_HOST
import com.yuroyami.pingy.ui.harness.SceneRun
import com.yuroyami.pingy.ui.harness.StillCockpit
import com.yuroyami.pingy.ui.harness.TwoPanels
import com.yuroyami.pingy.ui.harness.live
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a new sample composes. The compiler plugin names every composable that runs. */
@OptIn(InternalComposeTracingApi::class)
class CompositionTest {

    @AfterTest
    fun stopTracing() = Composer.setTracer(null)

    @Test
    fun the_tracer_sees_the_first_composition() = StillCockpit(TwoPanels).use { still ->
        still.fillTwo()
        val composed = trace { still.open().use { still.live(it, 32) } }
        val expected = listOf("cockpit.CockpitPanel", "panel.PanelCard", "panel.GraphWithReading")
        assertTrue(composed.containsAll(expected), "$composed")
    }

    @Test
    fun a_new_sample_composes_the_reading_and_nothing_else() = withFoldedPanels { run ->
        val composed = trace { newSamples(run) }
        assertEquals(setOf("panel.GraphWithReading", "panel.plateText"), composed)
    }

    @Test
    fun with_an_open_deck_it_composes_the_statistics_too() = withFoldedPanels { run ->
        panels[0].session.toggleDeck()
        live(run, 1_600)
        val composed = trace { newSamples(run) }
        assertEquals(setOf("panel.GraphWithReading", "panel.plateText", "panel.LiveStats", "panel.StatsDeck"), composed)
    }

    @Test
    fun a_frame_without_a_new_sample_composes_nothing() = withFoldedPanels { run ->
        assertEquals(emptySet(), trace { live(run, 800) })
    }

    // ---- fixture

    private fun withFoldedPanels(test: StillCockpit.(SceneRun) -> Unit) = StillCockpit(TwoPanels).use { still ->
        still.fillTwo()
        still.panels.forEach { it.session.toggleDeck() }
        still.open().use { run ->
            still.live(run, 1_600)
            still.test(run)
        }
    }

    private fun StillCockpit.newSamples(run: SceneRun) {
        var rttMs = 200.0
        live(run, 800) { probe(FAST_HOST).reply(nowUs, rttMs++) }
    }

    /** The composables of the UI package that run during [block], for example `panel.PanelCard`. */
    private fun trace(block: () -> Unit): Set<String> {
        val names = sortedSetOf<String>()
        Composer.setTracer(object : CompositionTracer {
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                val name = info.substringBefore(" (")
                if (name.startsWith(UI)) names += name.removePrefix(UI)
            }

            override fun traceEventEnd() = Unit
            override fun isTraceInProgress() = true
        })
        block()
        Composer.setTracer(null)
        // Reading the theme, the words and the direction of a line is not work.
        return names.filterNot { it.startsWith("theme.") || it.endsWith("leftToRight") }.toSet()
    }

    private companion object {
        const val UI = "com.yuroyami.pingy.ui."
    }
}
