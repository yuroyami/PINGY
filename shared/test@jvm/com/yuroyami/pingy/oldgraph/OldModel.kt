package com.yuroyami.pingy.oldgraph

import kotlin.math.roundToInt
import kotlin.time.TimeSource

/** The outcome of one probe in the reference renderer. */
enum class OldPingKind { PENDING, REPLY, TIMEOUT, INTERRUPTED, LOCAL_FAULT, UNOBSERVED }

/** One probe as the reference renderer reads it. [fault] is the text the scrub chip shows. */
class OldPing(
    val rttMs: Double?,
    val kind: OldPingKind,
    val timestamp: TimeSource.Monotonic.ValueTimeMark,
    val fault: String? = null,
) {
    val value: Int? get() = rttMs?.roundToInt()
}

/** A minimal ring with the walk order of the first history: newest first, one slot short of full. */
class OldRing<T : Any>(val capacity: Int) {
    private val items = arrayOfNulls<Any?>(capacity)
    private var next = 0
    private var count = 0

    fun add(element: T) {
        items[next] = element
        next = (next + 1) % capacity
        if (count < capacity) count++
    }

    fun forEachNewestFirst(action: (T) -> Boolean) {
        var index = (next + capacity - 1) % capacity
        repeat(minOf(count, capacity - 1)) {
            @Suppress("UNCHECKED_CAST")
            if (!action(items[index] as T)) return
            index = if (index == 0) capacity - 1 else index - 1
        }
    }
}
