package com.yuroyami.pingy.state

import androidx.datastore.preferences.core.preferencesOf
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.PanelLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The saved format. The texts here are what installed versions wrote, so they must keep working. */
class DecodeSettingsTest {

    private fun loaded(panels: String): ReadResult.Loaded =
        assertIs(decodeSettings(preferencesOf(KEY_INITIALIZED to true, KEY_PANELS to panels)))

    private val ReadResult.Loaded.hosts get() = settings.panels.map { it.host }

    @Test
    fun an_empty_file_is_a_first_run() {
        assertIs<ReadResult.Empty>(decodeSettings(preferencesOf()))
    }

    @Test
    fun a_full_record_of_version_0_1_0_reads_unchanged() {
        val prefs = preferencesOf(
            KEY_INITIALIZED to true,
            KEY_PANELS to """[{"ip":"example.com","intervalMs":250,"packetSize":480,"roof":2000,"angleOfAttack":3.5,"timeframeMs":30000,"canvasHeightFraction":0.45,"style":"PINGLETTES"}]""",
            KEY_STYLE to "PINGLETTES",
            KEY_LAYOUT to "GRID",
            KEY_REDUCE_MOTION to true,
        )
        val expected = CockpitSettings(
            panels = listOf(PanelSettings("example.com", 250, 480, 2_000, 3.5f, 30_000, 0.45f, GraphStyle.PINGLETTES)),
            graphStyle = GraphStyle.PINGLETTES,
            layout = PanelLayout.GRID,
            reduceMotion = true,
        )
        assertEquals(ReadResult.Loaded(expected, skipped = 0), decodeSettings(prefs))
    }

    @Test
    fun a_file_from_before_the_mark_keeps_its_panels() {
        val prefs = preferencesOf(KEY_PANELS to """[{"ip":"1.1.1.1"},{"ip":"8.8.8.8"}]""")
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), assertIs<ReadResult.Loaded>(decodeSettings(prefs)).hosts)
        assertIs<ReadResult.Loaded>(decodeSettings(preferencesOf(KEY_LAYOUT to "PAGER")))
    }

    @Test
    fun the_mark_with_no_panels_is_an_emptied_cockpit_and_not_a_first_run() {
        assertIs<ReadResult.Loaded>(decodeSettings(preferencesOf(KEY_INITIALIZED to true)))
    }

    @Test
    fun a_record_with_a_wrong_type_costs_only_itself() {
        val result = loaded("""[{"ip":"1.1.1.1"},{"ip":"9.9.9.9","roof":"high"},{"roof":5},7,{"ip":"8.8.8.8"}]""")
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), result.hosts)
        assertEquals(3, result.skipped)
    }

    @Test
    fun a_bad_host_and_a_second_spelling_are_skipped_and_counted() {
        val result = loaded("""[{"ip":"Example.com"},{"ip":"   "},{"ip":"example.com."}]""")
        assertEquals(listOf("Example.com"), result.hosts)
        assertEquals(2, result.skipped)
    }

    @Test
    fun an_unknown_style_or_field_does_not_cost_the_record() {
        val result = loaded("""[{"ip":"1.1.1.1","roof":300,"style":"HOLOGRAM","future":[1]}]""")
        assertEquals(listOf(PanelSettings("1.1.1.1", roof = 300)), result.settings.panels)
        assertEquals(0, result.skipped)
    }

    @Test
    fun a_list_no_version_of_the_app_wrote_is_refused() {
        val huge = List(4_000) { """{"ip":"1.1.1.1"}""" }.joinToString(",", "[", "]")
        assertIs<ReadResult.Failed>(decodeSettings(preferencesOf(KEY_PANELS to huge)))
    }

    @Test
    fun more_panels_than_the_limit_are_counted_as_skipped() {
        val many = List(30) { """{"ip":"host$it.example"}""" }.joinToString(",", "[", "]")
        val result = loaded(many)
        assertEquals(Limits.MAX_PANELS, result.hosts.size)
        assertEquals(6, result.skipped)
        assertTrue(many.length < 64_000)
    }
}
