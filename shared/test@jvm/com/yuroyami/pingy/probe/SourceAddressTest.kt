package com.yuroyami.pingy.probe

import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SourceAddressTest {

    private fun sourceFor(address: String) = sourceAddress(InetSocketAddress(InetAddress.getByName(address), 9))

    @Test
    fun the_way_to_this_computer_starts_at_this_computer() {
        assertEquals("127.0.0.1", sourceFor("127.0.0.1"))
        assertContains(listOf("0:0:0:0:0:0:0:1", null), sourceFor("::1"), "null without IPv6")
    }

    /** Otherwise the probes in the air at a change of the network count as lost. */
    @Test
    fun a_change_is_known_before_the_probes_in_the_air_time_out() {
        assertTrue((NETWORK_CHECK_MS + NETWORK_SETTLE_MS) * 1_000 < Pacing.TIMEOUT_US)
    }
}
