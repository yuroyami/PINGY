package com.yuroyami.pingy.probe

import com.yuroyami.pingy.utils.PowerState

/** What a system error means for a probe. The order matches `pingy_errno_class` in icmp_core.h. */
internal enum class NetError {
    OTHER,

    /** A queue is full. The socket is fine. */
    BUSY,

    /** Nothing answers at that address on the local network. */
    HOST_DOWN,

    /** This device has no way to the network. */
    NO_ROUTE,

    /** The system refuses. */
    DENIED,

    /** The socket is gone. */
    DEAD,
}

/**
 * The system calls behind the probe loop. [platformProbeNet] gives the real ones, and tests bring their own.
 *
 * Only the loop calls it, except for [nowUs], [wake] and [resolve], which are safe from any thread.
 * A result below 0 is a negative errno.
 */
internal interface ProbeNet {
    /** False when the device gives apps no ICMP socket, for example on Windows. */
    val available: Boolean

    /** Microseconds on a clock that nobody can set and that counts while the device sleeps. */
    fun nowUs(): Long

    /** Opens a socket for one numeric [address] and returns its descriptor. */
    fun open(address: String): Int

    /** Sends one probe and returns the moment it left. It never waits. */
    fun send(fd: Int, v6: Boolean, nonce: Long, token: Int, payloadBytes: Int): Long

    /**
     * Waits for the first [count] sockets of [fds] or for [wake], then reads every ready socket until it is empty.
     *
     * Returns the number of events. An event is [EVENT_WORDS] values in [events]:
     * `socket index shl 8 or kind`, the token, the arrival on [nowUs], and a detail that depends on the kind.
     * A result of [MAX_EVENTS] means that more can be waiting.
     */
    fun wait(fds: IntArray, nonces: LongArray, count: Int, budgetMs: Int, events: LongArray): Int

    /** Ends the running or the next [wait]. */
    fun wake()

    fun close(fd: Int)

    /** The numeric addresses of [host], or none when the lookup fails. This blocks, sometimes for a minute. */
    fun resolve(host: String): List<String>

    fun errorClass(errno: Int): NetError

    fun powerState(): PowerState

    companion object {
        const val MAX_SOCKETS = 64
        const val MAX_EVENTS = 256
        const val EVENT_WORDS = 4

        const val REPLY = 1

        /** The detail has bit 16 set when the token is complete. Without it, the token has only 16 bits. */
        const val UNREACHABLE = 2

        /** The socket is dead. The detail is the errno. */
        const val LOST = 3
    }
}

/** The ICMP sockets of this device. */
internal expect fun platformProbeNet(): ProbeNet
