package com.yuroyami.pingy.probe

import com.yuroyami.pingy.native.icmp.probe_close
import com.yuroyami.pingy.native.icmp.probe_errno_class
import com.yuroyami.pingy.native.icmp.probe_now_us
import com.yuroyami.pingy.native.icmp.probe_open
import com.yuroyami.pingy.native.icmp.probe_resolve
import com.yuroyami.pingy.native.icmp.probe_send
import com.yuroyami.pingy.native.icmp.probe_wait
import com.yuroyami.pingy.native.icmp.probe_wake
import com.yuroyami.pingy.native.icmp.probe_wake_open
import com.yuroyami.pingy.utils.PowerState
import com.yuroyami.pingy.utils.currentPowerState
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned

internal actual fun platformProbeNet(): ProbeNet = DarwinProbeNet

/** The C functions of icmp_core.h behind the interface of the probe loop. */
private object DarwinProbeNet : ProbeNet {
    /** Darwin gives every app ICMP sockets. */
    override val available: Boolean get() = true

    // The read end and the write end of the wake pipe. Without a pipe, a command waits for the end of the running wait.
    private val wakePipe = intArrayOf(-1, -1).also { ends -> ends.usePinned { probe_wake_open(it.addressOf(0)) } }

    override fun nowUs(): Long = probe_now_us()

    override fun open(address: String): Int = probe_open(address)

    override fun send(fd: Int, v6: Boolean, nonce: Long, token: Int, payloadBytes: Int): Long =
        probe_send(fd, if (v6) 1 else 0, nonce, token.convert(), payloadBytes)

    override fun wait(fds: IntArray, nonces: LongArray, count: Int, budgetMs: Int, events: LongArray): Int =
        fds.usePinned { f ->
            nonces.usePinned { n ->
                events.usePinned { e ->
                    probe_wait(
                        f.addressOf(0), n.addressOf(0), count, wakePipe[0],
                        budgetMs, e.addressOf(0), events.size / ProbeNet.EVENT_WORDS,
                    )
                }
            }
        }

    override fun wake() {
        if (wakePipe[1] >= 0) probe_wake(wakePipe[1])
    }

    override fun close(fd: Int) = probe_close(fd)

    override fun resolve(host: String): List<String> {
        val text = ByteArray(768)
        val found = text.usePinned { probe_resolve(host, it.addressOf(0), text.size) }
        if (found == 0) return emptyList()
        return text.decodeToString(0, text.indexOf(0)).lines().filter { it.isNotEmpty() }
    }

    override fun errorClass(errno: Int): NetError = NetError.entries[probe_errno_class(errno)]

    override fun powerState(): PowerState = currentPowerState()
}
