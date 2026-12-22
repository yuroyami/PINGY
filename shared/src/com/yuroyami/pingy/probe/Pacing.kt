package com.yuroyami.pingy.probe

import com.yuroyami.pingy.utils.PowerState

/** Every timing rule of the probe loop. The loop itself holds no numbers. */
internal object Pacing {

    /** A probe without an answer after this time is lost. */
    const val TIMEOUT_MS = 3_000

    const val TIMEOUT_US = TIMEOUT_MS * 1_000L

    /** Probes of one target that may wait for an answer at the same time. */
    const val MAX_IN_AIR = 64

    /** How often the loop reads the battery and heat state. */
    const val POWER_CHECK_US = 15_000_000L

    /** A turn that comes this much too late means that the device slept or the app was frozen. */
    const val FREEZE_US = 1_000_000L

    /** Lost probes in a row before the loop asks DNS whether the target moved. */
    const val SILENT_BEFORE_LOOKUP = 5

    /** The shortest time between two of those lookups. */
    const val LOOKUP_GAP_US = 30_000_000L

    /** A first lookup that takes longer than this shows as a fault. The lookup goes on. */
    const val LOOKUP_PATIENCE_US = 5_000_000L

    /** The wait for room in a full send queue, when the interval is longer. */
    const val BUSY_RETRY_US = 250_000L

    /** With the automatic rate, the next probe leaves after this time when no reply came. */
    private const val AUTOMATIC_GAP_US = 250_000L

    private const val MAX_INTERVAL_MS = 600_000L

    /** The time from one probe to the next. */
    fun gapUs(intervalMs: Long, power: PowerState): Long {
        val wanted = if (isAutomatic(intervalMs)) AUTOMATIC_GAP_US else intervalMs.coerceAtMost(MAX_INTERVAL_MS) * 1_000
        return maxOf(wanted, floorUs(power))
    }

    /** With the automatic rate, a reply pulls the next probe forward once nothing is in the air. Otherwise null. */
    fun nextAfterReplyUs(nowUs: Long, intervalMs: Long, inAir: Int, power: PowerState): Long? =
        if (isAutomatic(intervalMs) && inAir == 0) nowUs + floorUs(power) else null

    fun floorUs(power: PowerState): Long = power.probeGapFloorMs * 1_000

    fun payloadBytes(wanted: Int): Int = wanted.coerceIn(16, 480)

    /** The wait before the next try after [failures] failures in a row: 200 ms, doubled up to 6.4 s. */
    fun backoffUs(failures: Int): Long = 200_000L shl (failures - 1).coerceIn(0, 5)

    /** The wait before the next lookup after [failures] failures in a row: 1, 2, 4, then 5 seconds. */
    fun lookupRetryUs(failures: Int): Long = (1_000_000L shl (failures - 1).coerceIn(0, 3)).coerceAtMost(5_000_000L)

    private fun isAutomatic(intervalMs: Long) = intervalMs <= 0
}
