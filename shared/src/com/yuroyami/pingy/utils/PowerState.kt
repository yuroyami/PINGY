package com.yuroyami.pingy.utils

/**
 * How hard the device is willing to work right now.
 *
 * Pingy is an unattended continuous sampler, which is exactly the kind of app
 * that should back off when the battery is low or the device is running hot.
 */
enum class PowerState {
    /** Normal operation. */
    NORMAL,

    /** Low power mode, or a mild thermal warning. Sample less aggressively. */
    CONSTRAINED,

    /** Serious thermal pressure. Sample as little as still useful. */
    THROTTLED;

    /**
     * The shortest time between two probes to one target. Under pressure the rate drops but never
     * stops, because a stop would look like an outage of the target.
     */
    val probeGapFloorMs: Long
        get() = when (this) {
            NORMAL -> 10L
            CONSTRAINED -> 200L
            THROTTLED -> 1_000L
        }
}

/** Current power and thermal state, or [PowerState.NORMAL] where unknown. */
expect fun currentPowerState(): PowerState
