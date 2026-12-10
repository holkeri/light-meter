package io.github.holkeri.lightmeter

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt

/**
 * Exposure math, in stops. Each setting has a position on its [StopScale]: aperture
 * log2(N²), shutter log2(1/t) and ISO log2(iso / 100). The camera's auto-exposure gives
 * EV100 = aperture + shutter - ISO, plus a per-device correction
 * ([DEFAULT_CAMERA_CORRECTION_THIRDS]); at the chosen ISO, EV = EV100 + ISO = aperture + shutter.
 */
object LightMeterMath {

    val ISO_VALUES = listOf(
        25.0, 32.0, 40.0, 50.0, 64.0, 80.0, 100.0, 125.0, 160.0, 200.0, 250.0,
        320.0, 400.0, 500.0, 640.0, 800.0, 1000.0, 1250.0, 1600.0, 2000.0, 2500.0, 3200.0,
    )

    val APERTURES = listOf(1.2, 1.4, 1.8, 2.0, 2.8, 4.0, 5.6, 8.0, 11.0, 16.0, 22.0, 32.0)

    val SHUTTER_SECONDS = listOf(
        1 / 4000.0, 1 / 2000.0, 1 / 1000.0, 1 / 500.0, 1 / 250.0, 1 / 125.0, 1 / 60.0,
        1 / 30.0, 1 / 15.0, 1 / 8.0, 1 / 4.0, 1 / 2.0, 1.0, 2.0, 4.0, 8.0, 15.0, 30.0, 60.0,
    )

    /**
     * Default camera correction, in thirds of a stop (adjustable in settings). The LP3's
     * auto-exposure reads about 3 stops dark next to calibrated meters, likely because it
     * reports raw sensor gain rather than calibrated ISO.
     */
    const val DEFAULT_CAMERA_CORRECTION_THIRDS = 9

    /** Adjustable correction range, in thirds: ±5 stops. */
    val CAMERA_CORRECTION_THIRDS_RANGE = -15..15

    /** Thirds of a stop as photographers write them: "+3", "+3 1/3", "−2/3", "0". */
    fun formatThirds(thirds: Int): String {
        if (thirds == 0) return "0"
        val sign = if (thirds > 0) "+" else "−"
        val whole = abs(thirds) / 3
        val fraction = when (abs(thirds) % 3) {
            1 -> "1/3"
            2 -> "2/3"
            else -> ""
        }
        return sign + when {
            whole == 0 -> fraction
            fraction.isEmpty() -> "$whole"
            else -> "$whole $fraction"
        }
    }

    /**
     * A setting's standard values, picked by index. [positions] are in stops, increasing as
     * the setting lets in less light (faster shutter, smaller aperture) or needs less
     * (higher ISO); on the tuner, more light is to the left.
     */
    class StopScale(
        val values: List<Double>,
        private val toPosition: (Double) -> Double,
        format: (Double) -> String,
    ) {
        val positions: List<Double> = values.map(toPosition)
        val labels: List<String> = values.map(format)

        /** Position of any value, standard or not. */
        fun positionOf(value: Double): Double = toPosition(value)

        /** Index of the standard value nearest to [value], in stops. */
        fun nearest(value: Double): Int = nearestTo(positionOf(value))

        /** [index] moved by [delta], kept within the scale. */
        fun step(index: Int, delta: Int): Int = (index + delta).coerceIn(values.indices)

        /** The standard value nearest to [position], and where [position] sits on the scale. */
        fun snap(position: Double): Exposure = Exposure(this, nearestTo(position), position)

        private fun nearestTo(position: Double): Int = positions.indices.minBy { abs(positions[it] - position) }

        /**
         * Tick marks as (position, major): a major tick at each standard value, and
         * minor ticks at thirds between values a full stop or so apart.
         */
        val ticks: List<Pair<Double, Boolean>> = buildList {
            positions.forEachIndexed { i, p ->
                add(p to true)
                val next = positions.getOrNull(i + 1) ?: return@forEachIndexed
                if (abs(next - p) > 0.8) {
                    add(p + (next - p) / 3 to false)
                    add(p + (next - p) * 2 / 3 to false)
                }
            }
        }

        /**
         * Which labels to show around [selected] so that none are closer than [minGapStops]:
         * the selected one always, then the others nearest first.
         */
        fun visibleLabels(selected: Int, minGapStops: Double = 0.6): Set<Int> {
            val shown = mutableSetOf(selected)
            positions.indices
                .sortedBy { abs(positions[it] - positions[selected]) }
                .forEach { i -> if (shown.all { abs(positions[it] - positions[i]) >= minGapStops }) shown += i }
            return shown
        }
    }

    /**
     * The complementary setting computed from a reading: the nearest standard value
     * ([scaleIndex] in [scale]) and the exact metered [position] on that scale.
     */
    data class Exposure(val scale: StopScale, val scaleIndex: Int, val position: Double) {
        val valueText: String get() = scale.labels[scaleIndex]

        /** Error from snapping to the standard value: positive means it overexposes. */
        val deviationStops: Double get() = position - scale.positions[scaleIndex]
    }

    /** EV to one decimal place, for display. */
    fun formatEv(ev: Double): String = "${(ev * 10).roundToInt() / 10.0}"

    fun ev100FromCamera(exposureSeconds: Double, iso: Double, aperture: Double): Double =
        APERTURE_SCALE.positionOf(aperture) + SHUTTER_SCALE.positionOf(exposureSeconds) - ISO_SCALE.positionOf(iso)

    fun evAtIso(ev100: Double, iso: Double): Double = ev100 + ISO_SCALE.positionOf(iso)

    /** The other setting's exposure when [fixed] is set to [fixedValue]. */
    fun compute(ev100: Double, iso: Double, fixed: Setting, fixedValue: Double): Exposure =
        fixed.other.scale.snap(evAtIso(ev100, iso) - fixed.scale.positionOf(fixedValue))

    fun formatShutter(seconds: Double): String =
        if (seconds >= 1.0) "${seconds.roundToInt()}s" else "1/${(1.0 / seconds).roundToInt()}"

    fun formatAperture(fNumber: Double): String {
        val whole = fNumber.roundToInt()
        return if (abs(fNumber - whole) < 0.05) "f/$whole" else "f/$fNumber"
    }

    val ISO_SCALE = StopScale(ISO_VALUES, { log2(it / 100.0) }, { "${it.roundToInt()}" })

    /** Shutter times: slower (more light) to the left. */
    val SHUTTER_SCALE = StopScale(SHUTTER_SECONDS, { -log2(it) }, ::formatShutter)

    /** Apertures: wider (more light) to the left. */
    val APERTURE_SCALE = StopScale(APERTURES, { 2 * log2(it) }, ::formatAperture)
}

/**
 * The two settings the meter trades off: the user fixes one (the priority) and the meter
 * computes the [other]. Stepping up moves to the next value on the [scale].
 */
enum class Setting(
    val label: String,
    val scale: LightMeterMath.StopScale,
    val defaultValue: Double,
    val upDescription: String,
    val downDescription: String,
) {
    APERTURE("Aperture", LightMeterMath.APERTURE_SCALE, 8.0, "smaller aperture", "larger aperture"),
    SHUTTER("Shutter", LightMeterMath.SHUTTER_SCALE, 1 / 125.0, "slower shutter", "faster shutter");

    val other: Setting get() = if (this == APERTURE) SHUTTER else APERTURE
}
