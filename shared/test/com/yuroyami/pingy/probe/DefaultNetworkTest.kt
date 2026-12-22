@file:OptIn(ExperimentalCoroutinesApi::class)

package com.yuroyami.pingy.probe

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** What counts as a move to another network. Every platform reports into the same rules. */
class DefaultNetworkTest {
    private val wifi = DefaultNetwork("wifi", setOf("192.168.1.7"))
    private val mobile = DefaultNetwork("mobile", setOf("10.20.30.40"))

    /** Plays [reports] with a long pause after each one and returns the number of changes. */
    private suspend fun TestScope.changesOf(vararg reports: DefaultNetwork?): Int = watch { report ->
        for (network in reports) {
            report(network)
            advanceUntilIdle()
        }
    }.size

    /** Returns the moments of the changes while [script] reports networks. */
    private suspend fun TestScope.watch(script: suspend (report: (DefaultNetwork?) -> Unit) -> Unit): List<Long> {
        val reports = Channel<DefaultNetwork?>(Channel.UNLIMITED)
        val moments = mutableListOf<Long>()
        val watching = launch { reports.consumeAsFlow().changes().collect { moments += currentTime } }
        script {
            val _ = reports.trySend(it)
            runCurrent()
        }
        advanceUntilIdle()
        watching.cancelAndJoin()
        return moments
    }

    @Test
    fun the_network_at_the_start_is_no_change() = runTest {
        assertEquals(0, changesOf(wifi))
        assertEquals(0, changesOf(null))
    }

    @Test
    fun the_same_network_again_is_no_change() = runTest {
        assertEquals(0, changesOf(wifi, wifi.copy(), wifi.copy()))
    }

    @Test
    fun another_network_is_a_change_even_with_the_same_address() = runTest {
        assertEquals(2, changesOf(wifi, mobile, wifi))
        assertEquals(1, changesOf(wifi, wifi.copy(id = "wifi of the neighbor")))
    }

    @Test
    fun a_new_address_is_a_change_and_a_lost_one_is_not() = runTest {
        val both = wifi.copy(addresses = wifi.addresses + "2001:db8::7")
        assertEquals(1, changesOf(wifi, both))
        assertEquals(0, changesOf(both, wifi))
        assertEquals(1, changesOf(wifi, wifi.copy(addresses = setOf("192.168.1.8"))))
    }

    @Test
    fun the_loss_of_the_network_is_no_change_but_its_return_is() = runTest {
        assertEquals(0, changesOf(wifi, null))
        assertEquals(1, changesOf(wifi, null, wifi))
        assertEquals(1, changesOf(null, wifi), "the app started without a network")
    }

    @Test
    fun a_quick_series_is_one_change_after_the_last_event() = runTest {
        val moments = watch { report ->
            report(wifi)
            advanceTimeBy(10_000)
            report(null)
            advanceTimeBy(300)
            report(mobile.copy(addresses = emptySet()))
            advanceTimeBy(300)
            report(mobile)
        }
        assertEquals(listOf(10_600 + NETWORK_SETTLE_MS), moments)
    }

    @Test
    fun a_short_visit_to_another_network_is_no_change() = runTest {
        val moments = watch { report ->
            report(wifi)
            advanceUntilIdle()
            report(mobile)
            advanceTimeBy(NETWORK_SETTLE_MS - 1)
            report(wifi)
        }
        assertEquals(emptyList(), moments)
    }

    @Test
    fun a_system_that_refuses_the_watcher_does_not_stop_the_app() = runTest {
        val refusing: Flow<DefaultNetwork?> = flow { throw IllegalStateException("too many callbacks") }
        var ended = false
        launch {
            refusing.changes().collect {}
            ended = true
        }
        advanceUntilIdle()
        assertTrue(ended)
    }
}
