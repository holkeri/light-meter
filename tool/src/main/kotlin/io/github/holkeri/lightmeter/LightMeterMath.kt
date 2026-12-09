package io.github.holkeri.lightmeter

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Exposure math. The camera's auto-exposure is reduced to EV100 = log2(N² / t) -
 * log2(iso / 100), plus a per-device correction ([DEFAULT_CAMERA_CORRECTION_THIRDS]); then
 * EV(iso) = EV100 + log2(iso / 100), and the exposure equation N²/t = 2^EV.
 */
object LightMeterMath {

    val ISO_VALUES = listOf(
        25, 32, 40, 50, 64, 80, 100, 125, 160, 200, 250,
        320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200,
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
     * A row of standard values for the tuner readout. [positions] are in stops along the
     * scale, increasing as the setting lets in less light (faster shutter, smaller
     * aperture), so more light is to the left.
     */
    class TunerScale(
        values: List<Double>,
        private val toPosition: (Double) -> Double,
        format: (Double) -> String,
    ) {
        val positions: List<Double> = values.map(toPosition)
        val labels: List<String> = values.map(format)

        /** Position of any value, standard or not. */
        fun positionOf(value: Double): Double = toPosition(value)

        /** The standard value nearest to [exact], and where [exact] sits on the scale. */
        fun snap(exact: Double): Exposure {
            val position = positionOf(exact)
            return Exposure(this, positions.indices.minBy { abs(positions[it] - position) }, position)
        }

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
    data class Exposure(val scale: TunerScale, val scaleIndex: Int, val position: Double) {
        val valueText: String get() = scale.labels[scaleIndex]

        /** Error from snapping to the standard value: positive means it overexposes. */
        val deviationStops: Double get() = position - scale.positions[scaleIndex]
    }

    private fun log2(x: Double) = ln(x) / ln(2.0)

    /** Index of the standard value nearest to [target], compared in log2 (stop) space. */
    fun nearestIndex(values: List<Number>, target: Number): Int =
        values.indices.minBy { abs(log2(values[it].toDouble() / target.toDouble())) }

    /** [index] moved by [delta], kept within [values]. */
    fun stepIndex(values: List<*>, index: Int, delta: Int): Int = (index + delta).coerceIn(values.indices)

    /** Rounded to one decimal place, for display. */
    fun roundTenths(x: Double): Double = (x * 10).roundToInt() / 10.0

    /**
     * [compensationStops] is exposure compensation the camera applied on top of its own
     * metering: +1 means it exposed a stop brighter, so the metered EV is one higher.
     */
    fun ev100FromCamera(
        exposureSeconds: Double,
        iso: Double,
        aperture: Double,
        compensationStops: Double = 0.0,
    ): Double = log2(aperture * aperture / exposureSeconds) - log2(iso / 100.0) + compensationStops

    fun evAtIso(ev100: Double, iso: Int): Double = ev100 + log2(iso / 100.0)

    /** Aperture priority: shutter time in seconds for a fixed aperture. */
    fun computeShutter(ev100: Double, iso: Int, aperture: Double): Exposure =
        SHUTTER_SCALE.snap(aperture * aperture / 2.0.pow(evAtIso(ev100, iso)))

    /** Shutter priority: aperture (f-number) for a fixed shutter time. */
    fun computeAperture(ev100: Double, iso: Int, shutterSeconds: Double): Exposure =
        APERTURE_SCALE.snap(sqrt(shutterSeconds * 2.0.pow(evAtIso(ev100, iso))))

    fun formatShutter(seconds: Double): String =
        if (seconds >= 1.0) "${seconds.roundToInt()}s" else "1/${(1.0 / seconds).roundToInt()}"

    fun formatAperture(fNumber: Double): String {
        val whole = fNumber.roundToInt()
        return if (abs(fNumber - whole) < 0.05) "f/$whole" else "f/$fNumber"
    }

    /** Shutter times on the tuner: slower (more light) to the left. */
    val SHUTTER_SCALE = TunerScale(SHUTTER_SECONDS, { -log2(it) }, ::formatShutter)

    /** Apertures on the tuner: wider (more light) to the left. */
    val APERTURE_SCALE = TunerScale(APERTURES, { 2 * log2(it) }, ::formatAperture)
}
