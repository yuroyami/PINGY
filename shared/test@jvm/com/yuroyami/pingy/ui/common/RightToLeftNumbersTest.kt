package com.yuroyami.pingy.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import com.yuroyami.pingy.i18n.ArStrings
import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.probe.Outcome
import com.yuroyami.pingy.state.CockpitSettings
import com.yuroyami.pingy.state.Deck
import com.yuroyami.pingy.state.PanelSettings
import com.yuroyami.pingy.ui.harness.SceneRun
import com.yuroyami.pingy.ui.harness.SceneSize
import com.yuroyami.pingy.ui.harness.StillCockpit
import com.yuroyami.pingy.ui.panel.PanelActions
import com.yuroyami.pingy.ui.panel.PanelStats
import com.yuroyami.pingy.ui.panel.Reading
import com.yuroyami.pingy.ui.panel.RecentSample
import com.yuroyami.pingy.ui.panel.SamplesDeck
import com.yuroyami.pingy.ui.panel.SettingsDeck
import com.yuroyami.pingy.ui.panel.plateText
import com.yuroyami.pingy.ui.panel.statsLine
import com.yuroyami.pingy.ui.theme.CockpitColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A number stays in front of its unit when the line runs from right to left. */
class RightToLeftNumbersTest {

    private val stats = PanelStats(
        sent = 200, lost = 5, average = 25.0, best = 15.0, worst = 81.0, jitter = 3.5, gonePercent = 2.5f,
    )

    @Test
    fun without_a_right_to_left_line_the_text_is_the_same_object() {
        val text = "25 ms"
        assertSame(text, leftToRight(text, LayoutDirection.Ltr))
        val line = statsLine(stats, EnStrings, CockpitColors, LayoutDirection.Ltr).text
        assertTrue(line.none { it in ISOLATES }, line)
    }

    @Test
    fun the_reading_reads_from_left_to_right() = inArabic { measurer ->
        measurer.requireInOrder(plateText(Reading(PingKind.REPLY, 25.0))!!, "25", "ms")
    }

    @Test
    fun the_statistics_read_from_left_to_right() = inArabic { measurer ->
        val line = statsLine(stats, ArStrings, CockpitColors, LayoutDirection.Rtl).text
        measurer.requireInOrder(line, "25", "ms", inside = "25ms")
        measurer.requireInOrder(line, "2", "%", "(", "5", "/", "200", ")", inside = "2.5% (5/200)")
        measurer.requireInOrder(line, "15", "–", "81", "ms", inside = "15–81ms")
    }

    @Test
    fun the_same_numbers_without_the_marks_are_out_of_order() = inArabic { measurer ->
        val plain = plateText(Reading(PingKind.REPLY, 25.0))!!.filterNot { it in ISOLATES }
        val layout = measurer.layout(plain)
        assertTrue(layout.leftOf(plain, "ms") < layout.leftOf(plain, "25"), "this test proves nothing here")
    }

    @Test
    fun no_number_of_the_settings_is_outside_the_marks() {
        val settings = PanelSettings("a.example", intervalMs = 250, packetSize = 64, roof = 900, angleOfAttack = 7.5f)
        val texts = textsOf { SettingsDeck(settings, "2606:4700::1111", NoActions) }
        assertTrue(texts.count { text -> text.any { it.isDigit() } } >= 7, "$texts")
        texts.forEach(::requireMarkedNumbers)
    }

    @Test
    fun no_number_of_the_sample_list_is_outside_the_marks() {
        val samples = listOf(
            RecentSample(2, Outcome.reply(24_300), ageMs = 400),
            RecentSample(1, Outcome.TIMEOUT, ageMs = 12_000),
        )
        val texts = textsOf { SamplesDeck(samples) }
        assertTrue(texts.count { text -> text.any { it.isDigit() } } == 2, "$texts")
        texts.forEach(::requireMarkedNumbers)
    }

    // ---- fixture

    /** Returns nothing on purpose: JUnit skips a test function that returns a value. */
    private fun inArabic(test: @Composable (TextMeasurer) -> Unit) {
        openInArabic { test(rememberTextMeasurer()) }.use { it.frame() }
    }

    /** Everything that [content] writes, as it goes to the screen. */
    private fun textsOf(content: @Composable () -> Unit): List<String> = openInArabic(content).use { run ->
        run.frame()
        val texts = mutableListOf<String>()
        fun collect(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.mapTo(texts) { it.text }
            node.children.forEach(::collect)
        }
        run.scene.semanticsOwners.forEach { collect(it.unmergedRootSemanticsNode) }
        texts
    }

    private fun openInArabic(content: @Composable () -> Unit): SceneRun =
        StillCockpit(CockpitSettings())
            .open(SceneSize(360, 780, direction = LayoutDirection.Rtl), ArStrings) { content() }

    private fun requireMarkedNumbers(text: String) {
        val outside = text.replace(Regex("\u2066[^\u2069]*\u2069"), "")
        assertTrue(outside.none { it.isDigit() }, "a number is outside the marks: $text")
    }

    /** [parts] of [inside] are on screen in that order, from left to right. */
    private fun TextMeasurer.requireInOrder(text: String, vararg parts: String, inside: String = text) {
        val layout = layout(text)
        val start = text.indexOf(inside)
        assertTrue(start >= 0, "no $inside in $text")
        var from = start
        val lefts = parts.map { part ->
            val at = text.indexOf(part, from)
            from = at + part.length
            layout.getBoundingBox(at).left
        }
        assertEquals(lefts.sorted(), lefts, "$inside is out of order")
    }

    private fun TextMeasurer.layout(text: String): TextLayoutResult = measure(
        text, TextStyle(textDirection = TextDirection.Rtl), softWrap = false, layoutDirection = LayoutDirection.Rtl,
    )

    private fun TextLayoutResult.leftOf(text: String, part: String) = getBoundingBox(text.indexOf(part)).left

    private object NoActions : PanelActions {
        override fun toggleDeck() = Unit
        override fun switchDeck(content: Deck) = Unit
        override fun switchStyle() = Unit
        override fun edit(change: (PanelSettings) -> PanelSettings) = Unit
        override fun setPaused(paused: Boolean) = Unit
        override fun resetTuning() = Unit
        override fun setRemembered(on: Boolean) = Unit
        override fun remove() = Unit
    }

    private companion object {
        const val ISOLATES = "\u2066\u2069"
    }
}
