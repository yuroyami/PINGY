package com.yuroyami.pingy.probe

import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.logic.PingKind
import kotlin.concurrent.Volatile
import kotlin.jvm.JvmInline

/** What happened to one probe, packed in an Int: the kind in 4 bits, then 28 bits of detail. */
@JvmInline
value class Outcome internal constructor(internal val bits: Int) {

    val kind: PingKind get() = PingKind.entries[bits and KIND_MASK]

    private val detail: Int get() = bits ushr KIND_BITS

    /** The round trip in microseconds. Only for [PingKind.REPLY]. */
    val rttUs: Int get() = if (kind == PingKind.REPLY) detail else 0

    /** True when the network or this device said that the target cannot be reached. It is a loss. */
    val isUnreachable: Boolean get() = this == UNREACHABLE

    /** What failed on this device. Null unless the kind is [PingKind.LOCAL_FAULT]. */
    val fault: LocalFault?
        get() = if (kind == PingKind.LOCAL_FAULT) LocalFault.entries[detail and FAULT_MASK] else null

    /** The system error behind [fault], or 0 when the system gave no reason. */
    val errno: Int get() = if (kind == PingKind.LOCAL_FAULT) detail ushr FAULT_BITS else 0

    companion object {
        private const val KIND_BITS = 4
        private const val KIND_MASK = 0xF
        private const val FAULT_BITS = 8
        private const val FAULT_MASK = 0xFF
        private const val MAX_ERRNO = 0xFFFFF
        private const val MAX_DETAIL = 0xFFFFFFF

        val PENDING = of(PingKind.PENDING)
        val TIMEOUT = of(PingKind.TIMEOUT)
        val UNREACHABLE = of(PingKind.TIMEOUT, detail = 1)
        val INTERRUPTED = of(PingKind.INTERRUPTED)

        /** Nothing was watched from this moment to the next sample. */
        val UNOBSERVED = of(PingKind.UNOBSERVED)

        fun reply(rttUs: Long) = of(PingKind.REPLY, rttUs.coerceIn(0, MAX_DETAIL.toLong()).toInt())

        fun fault(fault: LocalFault, errno: Int) =
            of(PingKind.LOCAL_FAULT, (errno.coerceIn(0, MAX_ERRNO) shl FAULT_BITS) or fault.ordinal)

        private fun of(kind: PingKind, detail: Int = 0) = Outcome((detail shl KIND_BITS) or kind.ordinal)
    }
}

/**
 * The samples of one target, in the order the probes left.
 *
 * A probe gets its slot when it leaves ([append]) and its outcome lands in the same slot ([settle]), so
 * a sample never moves. Only the probe loop writes. Any thread may read, without a lock.
 *
 * Memory rule: the writer fills the slots, then writes a volatile. A reader reads that volatile, then the slots.
 * After its copy a reader reads [end] again and drops every slot that the writer can have reused, plus [GUARD] slots.
 */
class PingHistory {
    private val sentAtUs = LongArray(CAPACITY)
    private val outcomes = IntArray(CAPACITY)

    /** The number of samples so far. The newest sample has the index `end - 1`. */
    @Volatile
    var end: Long = 0L
        private set

    /** Changes with every write, so a reader can skip work when nothing is new. */
    @Volatile
    var revision: Long = 0L
        private set

    /** Adds a sample and returns its index. A moment before the newest sample counts as that sample's moment. */
    internal fun append(atUs: Long, outcome: Outcome): Long {
        val index = end
        val newest = if (index == 0L) Long.MIN_VALUE else sentAtUs[slot(index - 1)]
        sentAtUs[slot(index)] = maxOf(atUs, newest)
        outcomes[slot(index)] = outcome.bits
        end = index + 1
        revision++
        return index
    }

    /** Gives the probe at [index] its outcome. False when it has one already, or when its slot was reused. */
    internal fun settle(index: Long, outcome: Outcome): Boolean {
        if (index !in (end - CAPACITY).coerceAtLeast(0) until end) return false
        if (outcomes[slot(index)] != Outcome.PENDING.bits) return false
        outcomes[slot(index)] = outcome.bits
        revision++
        return true
    }

    /**
     * Copies the samples from [fromUs] to [toUs] into [out], oldest first.
     *
     * The last sample before [fromUs] comes along, because its time lasts until the next one.
     */
    fun window(fromUs: Long, toUs: Long, out: SampleWindow) {
        val end = end
        val oldest = oldestReadable(end)
        var last = end
        while (last > oldest && sentAtUs[slot(last - 1)] > toUs) last--
        var first = last
        while (first > oldest) {
            first--
            if (sentAtUs[slot(first)] < fromUs) break
        }
        copy(first, last, out)
        dropReused(out)
    }

    /** Copies the newest [count] samples into [out], oldest first. */
    fun newest(count: Int, out: SampleWindow) {
        val end = end
        copy((end - count).coerceAtLeast(oldestReadable(end)), end, out)
        dropReused(out)
    }

    internal fun copy(first: Long, last: Long, out: SampleWindow) {
        out.reset(first, (last - first).toInt())
        for (i in 0 until out.size) out.put(i, sentAtUs[slot(first + i)], outcomes[slot(first + i)])
    }

    internal fun dropReused(out: SampleWindow) = out.dropBefore(oldestReadable(end))

    private fun oldestReadable(end: Long): Long = (end - CAPACITY + GUARD).coerceAtLeast(0)

    private fun slot(index: Long): Int = (index and (CAPACITY - 1L)).toInt()

    companion object {
        /** A power of two. It holds 80 seconds at the fastest rate and half an hour at 4 probes a second. */
        const val CAPACITY = 8192

        /** A processor may finish a plain read after a later volatile read. The writer cannot pass this many slots meanwhile. */
        internal const val GUARD = 64
    }
}

/** A copy of a stretch of a [PingHistory], oldest first. One reader owns it and uses it again for every read. */
class SampleWindow {
    private var sentAt = LongArray(256)
    private var outcomes = IntArray(256)
    private var skipped = 0
    private var firstIndex = 0L

    var size: Int = 0
        private set

    /** The moment the probe left, on the clock of the runner. */
    fun sentAtUs(i: Int): Long = sentAt[skipped + i]

    fun outcome(i: Int): Outcome = Outcome(outcomes[skipped + i])

    /** The index in the history. It names a sample for good, also after the window moves on. */
    fun index(i: Int): Long = firstIndex + i

    internal fun reset(first: Long, size: Int) {
        if (size > sentAt.size) {
            val room = maxOf(size, sentAt.size * 2)
            sentAt = LongArray(room)
            outcomes = IntArray(room)
        }
        skipped = 0
        firstIndex = first
        this.size = size
    }

    internal fun put(i: Int, atUs: Long, bits: Int) {
        sentAt[i] = atUs
        outcomes[i] = bits
    }

    internal fun dropBefore(index: Long) {
        val drop = (index - firstIndex).coerceIn(0L, size.toLong()).toInt()
        skipped += drop
        firstIndex += drop
        size -= drop
    }
}
