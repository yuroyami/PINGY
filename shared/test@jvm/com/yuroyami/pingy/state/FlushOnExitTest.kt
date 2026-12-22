package com.yuroyami.pingy.state

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow

/** What the shutdown hook of the desktop app runs. */
class FlushOnExitTest {

    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())

    private fun withCockpit(store: SettingsStore, body: (Cockpit) -> Unit) = try {
        body(Cockpit(store, FakeRunner(), emptyFlow(), scope, scope))
    } finally {
        scope.cancel()
    }

    @Test
    fun the_edit_right_before_the_exit_is_saved() {
        val store = FakeStore()
        withCockpit(store) { cockpit ->
            cockpit.add("1.1.1.1")
            assertTrue(cockpit.flushBlocking(limit = 1.minutes))
        }
        assertEquals(listOf("1.1.1.1"), store.writes.single().panels.map { it.host })
    }

    @Test
    fun a_disk_that_does_not_answer_cannot_hold_the_exit() {
        val stuck = object : SettingsStore by FakeStore() {
            override suspend fun write(settings: CockpitSettings): Boolean = CompletableDeferred<Boolean>().await()
        }
        withCockpit(stuck) { cockpit ->
            cockpit.add("1.1.1.1")
            assertFalse(cockpit.flushBlocking(limit = 1.milliseconds))
        }
    }
}
