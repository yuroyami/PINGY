package com.yuroyami.pingy.state

import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.PanelLayout
import com.yuroyami.pingy.logic.TargetParse
import com.yuroyami.pingy.logic.parseTarget
import com.yuroyami.pingy.probe.ProbeSettings
import kotlin.math.roundToInt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** The widest values a saved file may hold. The sliders offer less, see [Sliders]. */
object Limits {
    /** Each panel owns a socket and a history. */
    const val MAX_PANELS = 24

    val intervalMs = 0L..600_000L
    val packetSize = 16..480
    val roof = 50..10_000
    val angleOfAttack = 0f..20f
    val timeframeMs = 1_000L..300_000L
    val canvasHeightFraction = 0.05f..0.9f
}

/** The stops of one slider: every [step] from the start of [range] to its end. */
class SliderScale(val range: ClosedFloatingPointRange<Float>, private val step: Float) {

    /** What the Material slider takes: the stops between the two ends. */
    val steps: Int = ((range.endInclusive - range.start) / step).roundToInt() - 1

    /** A saved value can lie outside the slider. The thumb then sits at the nearest end. */
    fun thumb(value: Float): Float = value.coerceIn(range)

    /** The stop nearest to [raw]. The slider reports 255.99998 for the stop at 256. */
    fun stop(raw: Float): Float {
        val index = ((raw - range.start) / step).roundToInt()
        // A Double, because ten Float steps of 0.01 from 0.10 end at 0.19999999.
        return (range.start + index * step.toDouble()).toFloat().coerceIn(range)
    }
}

/** Every slider of the settings sheet. */
object Sliders {
    val intervalMs = SliderScale(0f..2_000f, step = 50f)
    val packetSize = SliderScale(16f..480f, step = 16f)
    val roof = SliderScale(100f..2_000f, step = 100f)
    val angleOfAttack = SliderScale(0f..20f, step = 0.5f)
    val timeframeMs = SliderScale(1_000f..30_000f, step = 1_000f)
    val canvasHeightFraction = SliderScale(0.10f..0.45f, step = 0.01f)
}

/**
 * Everything the user chose for one target.
 *
 * The JSON names are the saved format. An [intervalMs] of 0 is the automatic rate, and a null
 * [style] follows the style of the whole cockpit.
 */
@Serializable
data class PanelSettings(
    @SerialName("ip") val host: String,
    val intervalMs: Long = 0L,
    val packetSize: Int = 32,
    val roof: Int = 1_000,
    val angleOfAttack: Float = 15f,
    val timeframeMs: Long = 5_000L,
    val canvasHeightFraction: Float = 0.20f,
    val style: GraphStyle? = null,
    /** Paused by hand. It stays paused until the user resumes it, also after a restart. */
    val paused: Boolean = false,
    /** A panel that is not remembered is never written, so the file has no field for this. */
    @Transient val remember: Boolean = true,
) {
    /** Null when the host is not one the user could type. A saved file is not trusted. */
    fun validated(): PanelSettings? {
        val parsed = parseTarget(host) as? TargetParse.Valid ?: return null
        return copy(host = parsed.host).inRange()
    }

    /** Forces every number into [Limits], so none can break the arithmetic of the probe loop. */
    fun inRange(): PanelSettings {
        val default = PanelSettings(host)
        return copy(
            intervalMs = intervalMs.coerceIn(Limits.intervalMs),
            packetSize = packetSize.coerceIn(Limits.packetSize),
            roof = roof.coerceIn(Limits.roof),
            angleOfAttack = angleOfAttack.takeIf { it.isFinite() }?.coerceIn(Limits.angleOfAttack)
                ?: default.angleOfAttack,
            timeframeMs = timeframeMs.coerceIn(Limits.timeframeMs),
            canvasHeightFraction = canvasHeightFraction.takeIf { it.isFinite() }?.coerceIn(Limits.canvasHeightFraction)
                ?: default.canvasHeightFraction,
        )
    }

    /** Takes the slider values of [other]. The style, the pause and the remember switch stay. */
    fun withTuningOf(other: PanelSettings): PanelSettings = copy(
        intervalMs = other.intervalMs,
        packetSize = other.packetSize,
        roof = other.roof,
        angleOfAttack = other.angleOfAttack,
        timeframeMs = other.timeframeMs,
        canvasHeightFraction = other.canvasHeightFraction,
    )

    internal val probe: ProbeSettings get() = ProbeSettings(intervalMs, packetSize)
}

/** Everything the app remembers. The order of [panels] is the order on screen. */
data class CockpitSettings(
    val panels: List<PanelSettings> = emptyList(),
    val graphStyle: GraphStyle = GraphStyle.MOUNTAIN_SLOPES,
    val layout: PanelLayout = PanelLayout.COLUMN,
    val reduceMotion: Boolean = false,
) {
    /** The part that goes to the disk. */
    fun remembered(): CockpitSettings = copy(panels = panels.filter { it.remember })
}
