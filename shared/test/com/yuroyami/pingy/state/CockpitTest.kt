@file:OptIn(ExperimentalCoroutinesApi::class)

package com.yuroyami.pingy.state

import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.PanelLayout
import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.probe.ProbeSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow

class CockpitTest {

    private val broken = ReadResult.Failed("disk error")

    // Start and load

    @Test
    fun the_first_launch_sends_nothing_and_writes_nothing() = cockpitTest {
        val store = FakeStore()
        val app = launchApp(store)
        settle()
        assertEquals(LoadState.FirstRun, app.cockpit.load.value)
        assertTrue(app.runner.probes.isEmpty())
        assertEquals(0, store.tries)

        assertEquals(AddResult.Added, app.cockpit.add("1.1.1.1"))
        assertEquals(LoadState.Ready, app.cockpit.load.value)
        assertEquals(listOf("1.1.1.1"), app.runner.sending)
    }

    @Test
    fun a_flush_before_the_load_is_done_leaves_the_saved_targets_alone() = cockpitTest {
        val store = FakeStore(saved("1.1.1.1", "8.8.8.8")).apply { gate = CompletableDeferred() }
        val app = launchApp(store)
        settle()
        assertFalse(app.cockpit.flush(), "nothing was saved, so the flush must not claim it")
        app.cockpit.leaveForeground()
        settle()
        assertEquals(0, store.tries)

        store.gate.complete(Unit)
        settle()
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), app.hosts)
        assertEquals(0, store.tries, "a launch must not rewrite what it just read")
    }

    @Test
    fun a_start_that_goes_to_the_background_before_the_load_stays_silent() = cockpitTest {
        val store = FakeStore(saved("1.1.1.1")).apply { gate = CompletableDeferred() }
        val app = launchApp(store)
        app.cockpit.leaveForeground()
        store.gate.complete(Unit)
        settle()
        assertEquals(listOf("1.1.1.1"), app.hosts)
        assertEquals(emptyList(), app.runner.sending)
        app.cockpit.enterForeground()
        assertEquals(listOf("1.1.1.1"), app.runner.sending)
    }

    @Test
    fun nothing_probes_before_the_shell_reports_the_foreground() = cockpitTest {
        val runner = FakeRunner()
        Cockpit(FakeStore(saved("1.1.1.1")), runner, emptyFlow(), process, process)
        settle()
        assertEquals(1, runner.probes.size)
        assertEquals(emptyList(), runner.sending)
    }

    @Test
    fun a_file_with_a_broken_record_is_copied_before_it_is_rewritten() = cockpitTest {
        withStoreFolder { folder ->
            folder.writePreferences(
                dispatcher,
                KEY_INITIALIZED to true,
                KEY_PANELS to """[{"ip":"1.1.1.1"},{"ip":"9.9.9.9","roof":"high"}]""",
            )
            val before = folder.bytes()
            val app = launchApp(DataStoreSettings(dispatcher) { folder.path })
            settle()
            assertEquals(listOf("1.1.1.1"), app.hosts)
            assertTrue(app.noticeText.orEmpty().contains("1"))
            app.cockpit.add("8.8.8.8")
            settle()
            assertEquals(before, folder.bytes("$STORE_FILE_NAME.bak"))
            assertEquals(listOf(STORE_FILE_NAME, "$STORE_FILE_NAME.bak"), folder.names)
        }
    }

    // An unreadable file

    @Test
    fun an_unreadable_file_is_never_written() = cockpitTest {
        val store = FakeStore(broken)
        val app = launchApp(store)
        settle()
        assertEquals(LoadState.Failed("disk error"), app.cockpit.load.value)
        app.cockpit.add("1.1.1.1")
        app.cockpit.setLayout(PanelLayout.GRID)
        settle()
        assertFalse(app.cockpit.flush())
        assertEquals(0, store.tries)
        assertEquals(listOf("1.1.1.1"), app.runner.sending, "the app still works without its file")
    }

    @Test
    fun a_second_load_keeps_new_targets_and_does_not_call_them_skipped() = cockpitTest {
        val store = FakeStore(broken)
        val app = launchApp(store)
        settle()
        app.cockpit.add("9.9.9.9")
        app.cockpit.add("8.8.8.8")
        app.cockpit.notices.dismiss(checkNotNull(app.notice).id)

        store.file = saved("1.1.1.1", "8.8.8.8")
        store.gate = CompletableDeferred()
        repeat(2) { app.cockpit.retryLoad() }
        store.gate.complete(Unit)
        settle()
        assertEquals(2, store.reads, "a double tap must read once")
        assertEquals(listOf("9.9.9.9", "8.8.8.8", "1.1.1.1"), app.hosts)
        assertNull(app.notice, "no record was skipped")
        assertEquals(app.hosts, store.writes.last().panels.map { it.host })
    }

    @Test
    fun a_fresh_start_saves_the_targets_that_are_already_on_screen() = cockpitTest {
        val store = FakeStore(broken)
        val app = launchApp(store)
        settle()
        app.cockpit.add("1.1.1.1")
        app.cockpit.startFresh()
        settle()
        assertEquals(LoadState.Ready, app.cockpit.load.value)
        assertEquals(listOf("1.1.1.1"), store.writes.single().panels.map { it.host })
        assertTrue(app.noticeText.orEmpty().contains("old.bak"))
    }

    @Test
    fun a_fresh_start_that_cannot_move_the_file_says_so_and_still_writes_nothing() = cockpitTest {
        val store = FakeStore(broken).apply { setAsideResult = SetAsideResult.Failed }
        val app = launchApp(store)
        settle()
        app.cockpit.add("1.1.1.1")
        app.cockpit.notices.dismiss(checkNotNull(app.notice).id)
        app.cockpit.startFresh()
        settle()
        assertIs<LoadState.Failed>(app.cockpit.load.value)
        assertTrue(app.notice != null, "the user must learn that it did not work")
        assertFalse(app.cockpit.flush())
        assertEquals(0, store.tries)
    }

    // Saving

    @Test
    fun a_flush_saves_the_edit_of_the_last_moment() = cockpitTest {
        val store = FakeStore(saved("1.1.1.1"))
        val app = launchApp(store)
        settle()
        val quitAt = test.testScheduler.currentTime
        app.cockpit.edit("1.1.1.1") { it.copy(roof = 300) }
        assertTrue(app.cockpit.flush())
        assertEquals(300, store.writes.single().panels.single().roof)
        assertEquals(quitAt, test.testScheduler.currentTime)
    }

    @Test
    fun a_flush_finishes_while_the_main_thread_is_blocked() = cockpitTest {
        withStoreFolder { folder ->
            val mainThread = BlockableMain()
            val main = CoroutineScope(mainThread + Job())
            val app = launchApp(DataStoreSettings(dispatcher) { folder.path }, main)
            settle()
            app.cockpit.add("1.1.1.1")
            mainThread.block()
            val flush = process.async { app.cockpit.flush() }
            settle()
            val landed = flush.isCompleted && flush.await()
            mainThread.unblock()
            settle()
            main.coroutineContext[Job]?.cancel()
            assertTrue(landed, "the flush waits for the main thread")
            assertTrue(STORE_FILE_NAME in folder.names)
        }
    }

    @Test
    fun a_failed_save_does_not_take_the_undo_away() = cockpitTest {
        val store = FakeStore(saved("1.1.1.1", "8.8.8.8")).apply { failingWrites = 4 }
        val app = launchApp(store)
        settle()
        app.cockpit.remove("8.8.8.8")
        settle()
        assertEquals(4, store.tries)
        assertTrue(app.noticeText.orEmpty().contains("8.8.8.8"), "the Undo is gone: ${app.noticeText}")
        app.tapNotice()
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), app.hosts)
        assertEquals(EnStrings.saveFailed, app.noticeText, "the failed save still has to be told")
    }

    @Test
    fun a_failed_save_is_no_longer_told_after_a_later_one_works() = cockpitTest {
        val store = FakeStore(saved("1.1.1.1", "8.8.8.8")).apply { failingWrites = 8 }
        val app = launchApp(store)
        settle()
        app.cockpit.setLayout(PanelLayout.GRID)
        settle()
        assertEquals(EnStrings.saveFailed, app.noticeText)
        app.cockpit.remove("8.8.8.8")
        settle()
        app.cockpit.edit("1.1.1.1") { it.copy(roof = 300) }
        settle()
        assertEquals(1, store.writes.size)
        assertTrue(app.noticeText.orEmpty().contains("8.8.8.8"), "the Undo has to stay")
        app.cockpit.notices.dismiss(checkNotNull(app.notice).id)
        assertNull(app.notice, "the settings are saved by now")
    }

    // Panels

    @Test
    fun a_second_spelling_and_a_panel_over_the_limit_are_refused() = cockpitTest {
        val app = launchApp(FakeStore())
        settle()
        assertEquals(AddResult.Added, app.cockpit.add("example.com"))
        assertEquals(AddResult.Duplicate, app.cockpit.add("EXAMPLE.com."))
        for (n in 2..Limits.MAX_PANELS) assertEquals(AddResult.Added, app.cockpit.add("host$n.example"))
        assertEquals(AddResult.AtCapacity, app.cockpit.add("one-too-many.example"))
        assertEquals(Limits.MAX_PANELS, app.runner.probes.size)
    }

    @Test
    fun undo_brings_a_target_back_as_it_was() = cockpitTest {
        val app = launchApp(FakeStore(saved("1.1.1.1", "8.8.8.8", "9.9.9.9")))
        settle()
        app.cockpit.edit("8.8.8.8") { it.copy(roof = 300, remember = false, style = GraphStyle.PINGLETTES) }
        app.cockpit.setPaused("8.8.8.8", true)
        val before = app.panel("8.8.8.8")

        app.cockpit.remove("8.8.8.8")
        assertTrue(app.runner.probes.single { it.host == "8.8.8.8" }.removed)
        app.tapNotice()
        assertEquals(listOf("1.1.1.1", "8.8.8.8", "9.9.9.9"), app.hosts)
        assertEquals(before, app.panel("8.8.8.8"))
        assertEquals(listOf("1.1.1.1", "9.9.9.9"), app.runner.sending, "it was paused by hand")
    }

    @Test
    fun a_target_paused_by_hand_is_still_paused_after_a_restart() = cockpitTest {
        val store = FakeStore(saved("1.1.1.1", "8.8.8.8"))
        val app = launchApp(store)
        settle()
        app.cockpit.setPaused("8.8.8.8", true)
        settle()

        val next = launchApp(store)
        settle()
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), next.hosts)
        assertEquals(listOf("1.1.1.1"), next.runner.sending)
    }

    @Test
    fun an_undo_that_does_not_fit_any_more_says_so() = cockpitTest {
        val app = launchApp(FakeStore())
        settle()
        for (n in 1..Limits.MAX_PANELS) app.cockpit.add("host$n.example")
        app.cockpit.remove("host1.example")
        app.cockpit.add("late.example")
        app.tapNotice()
        assertFalse("host1.example" in app.hosts)
        assertTrue(app.notice != null, "the user must learn why nothing came back")
    }

    @Test
    fun an_edit_reaches_the_running_probe_without_a_new_one() = cockpitTest {
        val app = launchApp(FakeStore(saved("1.1.1.1")))
        settle()
        val session = app.cockpit.panels.value.single().session
        session.toggleDeck()
        app.cockpit.edit("1.1.1.1") { it.copy(intervalMs = 250, packetSize = 64, host = "other") }
        assertEquals(ProbeSettings(250, 64), app.runner.probes.single().settings)
        assertEquals(session, app.cockpit.panels.value.single().session, "the graph and the deck must stay")
        assertEquals(listOf("1.1.1.1"), app.hosts)
        assertEquals(Deck.CLOSED, session.deck.value)
    }

    @Test
    fun a_reset_changes_only_the_sliders_and_can_be_undone() = cockpitTest {
        val app = launchApp(FakeStore(saved("1.1.1.1")))
        settle()
        app.cockpit.edit("1.1.1.1") { it.copy(roof = 300, style = GraphStyle.PINGLETTES, remember = false) }
        val before = app.panel("1.1.1.1")
        app.cockpit.resetTuning("1.1.1.1")
        assertEquals(before.copy(roof = 1_000), app.panel("1.1.1.1"))
        app.tapNotice()
        assertEquals(before, app.panel("1.1.1.1"))
    }

    @Test
    fun a_new_graph_style_leaves_the_own_style_of_a_panel_until_it_is_cleared() = cockpitTest {
        val app = launchApp(FakeStore(saved("1.1.1.1")))
        settle()
        app.cockpit.edit("1.1.1.1") { it.copy(style = GraphStyle.MOUNTAIN_SLOPES) }
        app.cockpit.setGraphStyle(GraphStyle.PINGLETTES)
        assertEquals(GraphStyle.MOUNTAIN_SLOPES, app.panel("1.1.1.1").style)
        app.cockpit.clearOwnStyles()
        assertNull(app.panel("1.1.1.1").style)
    }

    // Foreground

    @Test
    fun the_background_stops_every_probe_at_once_and_keeps_the_pause_of_the_user() = cockpitTest {
        val app = launchApp(FakeStore(saved("1.1.1.1", "8.8.8.8", "9.9.9.9")))
        settle()
        app.cockpit.setPaused("8.8.8.8", true)
        app.cockpit.leaveForeground()
        assertEquals(emptyList(), app.runner.sending)
        settle()
        app.cockpit.enterForeground()
        assertEquals(listOf("1.1.1.1", "9.9.9.9"), app.runner.sending)
        assertTrue(app.panel("8.8.8.8").paused)
    }

    @Test
    fun the_shell_hears_back_when_the_sockets_are_closed_and_the_edit_is_saved() = cockpitTest {
        val store = FakeStore(saved("1.1.1.1"))
        val app = launchApp(store)
        settle()
        val closing = Job()
        app.runner.socketsClosed = closing
        app.cockpit.edit("1.1.1.1") { it.copy(roof = 300) }
        var released = false
        app.cockpit.leaveForeground { released = true }
        settle()
        assertEquals(1, store.writes.size)
        assertFalse(released, "a socket is still open")
        closing.complete()
        settle()
        assertTrue(released)
    }

    @Test
    fun the_network_is_watched_only_in_the_foreground() = cockpitTest {
        val changes = MutableSharedFlow<Unit>()
        val app = launchApp(FakeStore(saved("1.1.1.1")), networkChanges = changes)
        repeat(2) { app.cockpit.enterForeground() }
        settle()
        assertEquals(1, changes.subscriptionCount.value, "one watcher is enough")
        assertEquals(0, app.runner.networkChanges, "the start opens every socket already")
        changes.emit(Unit)
        settle()
        assertEquals(1, app.runner.networkChanges)

        app.cockpit.leaveForeground()
        settle()
        assertEquals(0, changes.subscriptionCount.value)
        app.cockpit.enterForeground()
        settle()
        assertEquals(1, changes.subscriptionCount.value)
        assertEquals(1, app.runner.networkChanges, "a return opens every socket already")
    }

    @Test
    fun a_start_in_the_background_watches_no_network() = cockpitTest {
        val changes = MutableSharedFlow<Unit>()
        Cockpit(FakeStore(), FakeRunner(), changes, process, process)
        settle()
        assertEquals(0, changes.subscriptionCount.value)
    }

    @Test
    fun a_second_activity_does_not_let_the_first_one_stop_or_double_the_probes() = cockpitTest {
        val app = launchApp(FakeStore(saved("1.1.1.1")))
        settle()
        app.cockpit.leaveForeground()
        app.runner.foregroundCalls.clear()
        val activities = StartedActivities(app.cockpit)
        activities.started()
        activities.started()
        activities.stopped(recreating = false)
        assertEquals(listOf(true), app.runner.foregroundCalls, "one activity is still on screen")
        activities.stopped(recreating = false)
        assertEquals(listOf(true, false), app.runner.foregroundCalls)
        assertEquals(1, app.runner.probes.size)
    }

    @Test
    fun a_rotation_does_not_stop_the_probes() = cockpitTest {
        val app = launchApp(FakeStore(saved("1.1.1.1")))
        settle()
        val activities = StartedActivities(app.cockpit)
        activities.started()
        activities.stopped(recreating = true)
        activities.started()
        assertFalse(false in app.runner.foregroundCalls.drop(1), "the probes stopped for a rotation")
        activities.stopped(recreating = false)
        assertEquals(emptyList(), app.runner.sending)
    }
}
