package com.yuroyami.pingy.probe

import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.utils.PowerState

/**
 * A network that the test writes the script for.
 *
 * Only [wait] moves its clock, so no test sleeps. It fails the test when the loop uses a closed socket.
 */
internal class FakeNet : ProbeNet {
    class Socket(val fd: Int, val address: String) {
        var isOpen = true
    }

    class Sent(val atUs: Long, val socket: Socket, val nonce: Long, val token: Int, val payloadBytes: Int)

    private class Arrival(val atUs: Long, val fd: Int, val nonce: Long, val kind: Int, val token: Long, val detail: Long)

    var nowUs = 5_000_000_000L

    /** [wait] never passes this moment, so a test can stop between two events. */
    var horizonUs = Long.MAX_VALUE

    override var available = true
    var power = PowerState.NORMAL

    /** The round trip of a probe to this address, or null for silence. */
    var rttUs: (address: String) -> Long? = { 20_000L }
    var openError: (address: String) -> Int = { 0 }
    var sendError: (address: String) -> Int = { 0 }
    var dns: (host: String) -> List<String> = { listOf("192.0.2.1") }
    var onOpen: () -> Unit = {}

    /** The next wait returns this much too late, like after a sleep of the device. */
    var stallUs = 0L

    val sockets = ArrayList<Socket>()
    val sent = ArrayList<Sent>()
    val resolved = ArrayList<String>()
    var waits = 0
        private set

    val openSockets: List<Socket> get() = sockets.filter { it.isOpen }

    private val arrivals = ArrayList<Arrival>()
    private var isWoken = false

    override fun nowUs(): Long = nowUs

    override fun open(address: String): Int {
        val error = openError(address)
        if (error != 0) return -error
        val socket = Socket(fd = 100 + sockets.size, address)
        sockets.add(socket)
        onOpen()
        return socket.fd
    }

    override fun send(fd: Int, v6: Boolean, nonce: Long, token: Int, payloadBytes: Int): Long {
        val socket = socket(fd)
        check(v6 == ':' in socket.address) { "wrong family for ${socket.address}" }
        val error = sendError(socket.address)
        if (error != 0) return -error.toLong()
        sent.add(Sent(nowUs, socket, nonce, token, payloadBytes))
        rttUs(socket.address)?.let { deliver(sent.last(), ProbeNet.REPLY, afterUs = it) }
        return nowUs
    }

    /** Puts an event for [probe] on the wire. It arrives [afterUs] from now. */
    fun deliver(
        probe: Sent, kind: Int, afterUs: Long = 0, token: Long = probe.token.toLong() and 0xFFFFFFFFL, detail: Long = 0,
    ) {
        arrivals.add(Arrival(nowUs + afterUs, probe.socket.fd, probe.nonce, kind, token, detail))
    }

    override fun wait(fds: IntArray, nonces: LongArray, count: Int, budgetMs: Int, events: LongArray): Int {
        waits++
        val watched = (0 until count).map { fds[it] }
        watched.forEach(::socket)
        val nextUs = arrivals.filter { it.fd in watched }.minOfOrNull { it.atUs } ?: Long.MAX_VALUE
        val untilUs = if (isWoken) nowUs else minOf(nowUs + budgetMs * 1000L, nextUs, horizonUs)
        isWoken = false
        nowUs = maxOf(nowUs, untilUs) + stallUs
        stallUs = 0

        // Like the C code: one socket after the other, each one until it is empty.
        var read = 0
        for ((index, fd) in watched.withIndex()) {
            for (arrival in arrivals.filter { it.fd == fd && it.atUs <= nowUs }.sortedBy { it.atUs }) {
                if (read == ProbeNet.MAX_EVENTS) return read
                arrivals.remove(arrival)
                if (arrival.nonce != nonces[index]) continue
                val at = read++ * ProbeNet.EVENT_WORDS
                events[at] = (index.toLong() shl 8) or arrival.kind.toLong()
                events[at + 1] = arrival.token
                events[at + 2] = arrival.atUs
                events[at + 3] = arrival.detail
            }
        }
        return read
    }

    override fun wake() {
        isWoken = true
    }

    override fun close(fd: Int) {
        socket(fd).isOpen = false
    }

    override fun resolve(host: String): List<String> {
        resolved.add(host)
        return dns(host)
    }

    override fun errorClass(errno: Int): NetError = NetError.entries.getOrElse(errno - FIRST_ERROR) { NetError.OTHER }

    override fun powerState(): PowerState = power

    private fun socket(fd: Int): Socket =
        checkNotNull(sockets.find { it.fd == fd && it.isOpen }) { "socket $fd is closed" }

    companion object {
        private const val FIRST_ERROR = 1000
        val BUSY = FIRST_ERROR + NetError.BUSY.ordinal
        val HOST_DOWN = FIRST_ERROR + NetError.HOST_DOWN.ordinal
        val NO_ROUTE = FIRST_ERROR + NetError.NO_ROUTE.ordinal
        val DENIED = FIRST_ERROR + NetError.DENIED.ordinal
        val DEAD = FIRST_ERROR + NetError.DEAD.ordinal
    }
}

/** A hub on a [FakeNet]. The test turns the loop by hand. */
internal class HubRig {
    val net = FakeNet()

    /** Lookups that did not answer yet. They answer at once unless [holdLookups] is true. */
    val lookups = ArrayDeque<() -> Unit>()
    var holdLookups = false

    val hub = ProbeHub(net, background = { lookups.addLast(it) })

    fun add(host: String, intervalMs: Long = 0, active: Boolean = true): ProbeHandle =
        hub.add(host, ProbeSettings(intervalMs, payloadBytes = 32), active)

    /** Runs the loop for [ms] of virtual time. */
    fun runFor(ms: Long) {
        val endUs = net.nowUs + ms * 1000
        net.horizonUs = endUs
        var turnsInPlace = 0
        while (net.nowUs < endUs) {
            if (!holdLookups) while (lookups.isNotEmpty()) lookups.removeFirst()()
            val beforeUs = net.nowUs
            val waits = net.waits
            hub.turn()
            // Without a wait the loop is suspended, and only the lookups or the test can wake it.
            if (net.waits == waits && (holdLookups || lookups.isEmpty())) net.nowUs = endUs
            turnsInPlace = if (net.nowUs == beforeUs) turnsInPlace + 1 else 0
            check(turnsInPlace < 200) { "the loop spins without waiting" }
        }
        net.horizonUs = Long.MAX_VALUE
    }
}

internal class Sample(val sentAtUs: Long, val outcome: Outcome) {
    val kind: PingKind get() = outcome.kind
    override fun toString() = "$kind@$sentAtUs"
}

internal fun PingHistory.samples(): List<Sample> {
    val window = SampleWindow()
    newest(PingHistory.CAPACITY, window)
    return List(window.size) { Sample(window.sentAtUs(it), window.outcome(it)) }
}

internal fun List<Sample>.count(kind: PingKind): Int = count { it.kind == kind }

internal val ProbeHandle.samples: List<Sample> get() = history.samples()
