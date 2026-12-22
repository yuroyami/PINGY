@file:OptIn(ExperimentalCoroutinesApi::class)

package com.yuroyami.pingy.state

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy

class SettingsWriterTest {

    private fun settingsOf(vararg hosts: String) = CockpitSettings(hosts.map { PanelSettings(it) })

    /** What the writer told about its trouble, in order. */
    private val failing = mutableListOf<Boolean>()

    private fun CockpitScope.writer(store: FakeStore, onDisk: CockpitSettings? = null, copyFirst: Boolean = false) =
        SettingsWriter(store, process, onDisk, copyFirst) { failing += it }

    @Test
    fun settings_that_are_already_on_the_disk_are_not_written() = cockpitTest {
        val store = FakeStore()
        val writer = writer(store, onDisk = settingsOf("1.1.1.1"))
        writer.offer(settingsOf("1.1.1.1"))
        settle()
        assertTrue(writer.flush())
        assertEquals(0, store.tries)
    }

    @Test
    fun a_quick_series_of_edits_is_one_write_of_the_last_one() = cockpitTest {
        val store = FakeStore()
        val writer = writer(store)
        repeat(10) {
            writer.offer(settingsOf("host$it"))
            test.advanceTimeBy(100)
        }
        assertEquals(0, store.tries, "a drag must not write at every step")
        settle()
        assertEquals(listOf(settingsOf("host9")), store.writes)
    }

    @Test
    fun a_target_that_is_not_remembered_is_never_written() = cockpitTest {
        val store = FakeStore()
        writer(store).offer(CockpitSettings(listOf(PanelSettings("a", remember = false), PanelSettings("b"))))
        settle()
        assertEquals(listOf(settingsOf("b")), store.writes)
    }

    @Test
    fun a_failed_write_is_tried_again_with_the_newest_settings() = cockpitTest {
        val store = FakeStore().apply { failingWrites = 1 }
        val writer = writer(store)
        writer.offer(settingsOf("old"))
        test.advanceTimeBy(500)
        writer.offer(settingsOf("new"))
        settle()
        assertEquals(listOf(settingsOf("new")), store.writes)
        assertEquals(emptyList(), failing, "one failure is not worth a word")
    }

    @Test
    fun after_four_failures_it_gives_up_until_someone_asks() = cockpitTest {
        val store = FakeStore().apply { failingWrites = 4 }
        val writer = writer(store)
        writer.offer(settingsOf("a"))
        settle()
        assertEquals(4, store.tries)
        assertEquals(listOf(true), failing)
        writer.retry()
        settle()
        assertEquals(listOf(settingsOf("a")), store.writes)
    }

    @Test
    fun the_first_save_that_works_ends_the_trouble() = cockpitTest {
        val store = FakeStore().apply { failingWrites = 8 }
        val writer = writer(store)
        writer.offer(settingsOf("a"))
        settle()
        writer.offer(settingsOf("b"))
        settle()
        assertEquals(listOf(true, true), failing)
        writer.offer(settingsOf("c"))
        settle()
        writer.offer(settingsOf("d"))
        settle()
        assertEquals(listOf(true, true, false), failing)
    }

    @Test
    fun a_flush_does_not_wait_for_the_quiet_time() = cockpitTest {
        val store = FakeStore()
        val writer = writer(store)
        writer.offer(settingsOf("a"))
        assertTrue(writer.flush())
        assertEquals(listOf(settingsOf("a")), store.writes)
        assertEquals(0L, test.testScheduler.currentTime)
        settle()
        assertEquals(1, store.tries, "the same settings were written twice")
    }

    @Test
    fun a_flush_reports_a_write_that_failed() = cockpitTest {
        val store = FakeStore().apply { failingWrites = 1 }
        val writer = writer(store)
        writer.offer(settingsOf("a"))
        assertFalse(writer.flush())
    }

    @Test
    fun without_a_copy_of_the_old_file_nothing_is_written() = cockpitTest {
        val store = FakeStore().apply { copyWorks = false }
        val writer = writer(store, copyFirst = true)
        writer.offer(settingsOf("a"))
        settle()
        assertEquals(0, store.tries)
        assertEquals(listOf(true), failing)

        store.copyWorks = true
        writer.retry()
        settle()
        writer.offer(settingsOf("b"))
        settle()
        assertEquals(listOf(settingsOf("a"), settingsOf("b")), store.writes)
        assertEquals(1, store.copies, "one copy is enough")
    }
}
