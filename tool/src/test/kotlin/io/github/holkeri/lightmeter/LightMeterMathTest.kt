package io.github.holkeri.lightmeter

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LightMeterMathTest {

    private fun assertClose(expected: Double, actual: Double, tolerance: Double = 0.01) {
        assertTrue(abs(expected - actual) < tolerance, "expected $expected, got $actual")
    }

    @Test
    fun isoShiftsEvByWholeStops() {
        assertClose(10.0, LightMeterMath.evAtIso(8.0, 400))
        assertClose(6.0, LightMeterMath.evAtIso(8.0, 25))
    }

    @Test
    fun aperturePriorityExactMatch() {
        // EV 8 at f/8: t = 64 / 256 = 1/4, an exact standard speed
        val exposure = LightMeterMath.computeShutter(ev100 = 8.0, iso = 100, aperture = 8.0)
        assertEquals("1/4", exposure.valueText)
        assertClose(0.0, exposure.deviationStops)
    }

    @Test
    fun aperturePrioritySnapsToNearestSpeed() {
        // EV 12 at f/8: t = 64 / 4096 = 1/64, snaps to 1/60 slightly over
        val exposure = LightMeterMath.computeShutter(ev100 = 12.0, iso = 100, aperture = 8.0)
        assertEquals("1/60", exposure.valueText)
        assertTrue(exposure.deviationStops > 0.0 && exposure.deviationStops < 0.2)
    }

    @Test
    fun shutterPrioritySnapsToNearestAperture() {
        // EV 8 at 1/125: N = sqrt(256/125) ≈ 1.43, snaps to f/1.4 slightly over
        val exposure = LightMeterMath.computeAperture(ev100 = 8.0, iso = 100, shutterSeconds = 1 / 125.0)
        assertEquals("f/1.4", exposure.valueText)
        assertTrue(exposure.deviationStops > 0.0 && exposure.deviationStops < 0.2)
    }

    @Test
    fun offScaleReadingsClampWithVisibleDeviation() {
        // Bright sun, wide aperture, fast film: exact time is far beyond 1/4000
        val exposure = LightMeterMath.computeShutter(ev100 = 15.0, iso = 3200, aperture = 1.4)
        assertEquals("1/4000", exposure.valueText)
        assertTrue(exposure.deviationStops > 1.0)
    }

    @Test
    fun longExposuresReachSixtySeconds() {
        // EV 0 at f/8: t = 64s, snaps to 60s just under
        val exposure = LightMeterMath.computeShutter(ev100 = 0.0, iso = 100, aperture = 8.0)
        assertEquals("60s", exposure.valueText)
        assertTrue(abs(exposure.deviationStops) < 0.2)
    }

    @Test
    fun nearestIndexSnapsInStopSpace() {
        // Exact match
        val f56 = LightMeterMath.APERTURES.indexOf(5.6)
        val f8 = LightMeterMath.APERTURES.indexOf(8.0)
        assertEquals(f8, LightMeterMath.nearestIndex(LightMeterMath.APERTURES, 8.0))
        // Between values: the geometric midpoint of f/5.6 and f/8 is ~6.69,
        // so 6.6 snaps down to f/5.6 and 6.8 snaps up to f/8
        assertEquals(f56, LightMeterMath.nearestIndex(LightMeterMath.APERTURES, 6.6))
        assertEquals(f8, LightMeterMath.nearestIndex(LightMeterMath.APERTURES, 6.8))
        // Out of range clamps to the ends
        assertEquals(0, LightMeterMath.nearestIndex(LightMeterMath.APERTURES, 0.5))
        assertEquals(
            LightMeterMath.APERTURES.lastIndex,
            LightMeterMath.nearestIndex(LightMeterMath.APERTURES, 90.0),
        )
    }

    @Test
    fun cameraExposureReducesToEv100() {
        // Sunny 16: f/16, 1/100 at ISO 100 is about EV 14.6
        assertClose(14.64, LightMeterMath.ev100FromCamera(1 / 100.0, 100.0, 16.0))
        // Same light at ISO 400 needs two stops less exposure, EV100 unchanged
        assertClose(14.64, LightMeterMath.ev100FromCamera(1 / 400.0, 400.0, 16.0))
        // f/1.8, 1/30, ISO 800: a dim interior around EV 3.6
        assertClose(3.6, LightMeterMath.ev100FromCamera(1 / 30.0, 800.0, 1.8), tolerance = 0.05)
        // A camera exposing +1 stop over its own metering: the metered scene is a stop brighter
        assertClose(15.64, LightMeterMath.ev100FromCamera(1 / 100.0, 100.0, 16.0, compensationStops = 1.0))
    }

    @Test
    fun includesCommonLensApertures() {
        listOf(1.2, 1.8, 32.0).forEach { assertTrue(it in LightMeterMath.APERTURES) }
        assertEquals(LightMeterMath.APERTURES, LightMeterMath.APERTURES.sorted())
        assertEquals("f/1.8", LightMeterMath.formatAperture(1.8))
    }

    @Test
    fun nearestIndexFindsStoredIsoValues() {
        // Every value in the list maps back to its own index
        LightMeterMath.ISO_VALUES.forEachIndexed { index, iso ->
            assertEquals(index, LightMeterMath.nearestIndex(LightMeterMath.ISO_VALUES, iso))
        }
        // A value no longer in the list snaps to the nearest neighbor
        assertEquals(
            LightMeterMath.ISO_VALUES.indexOf(160),
            LightMeterMath.nearestIndex(LightMeterMath.ISO_VALUES, 150),
        )
    }

    @Test
    fun formatting() {
        assertEquals("1/125", LightMeterMath.formatShutter(1 / 125.0))
        assertEquals("1/4000", LightMeterMath.formatShutter(1 / 4000.0))
        assertEquals("1s", LightMeterMath.formatShutter(1.0))
        assertEquals("60s", LightMeterMath.formatShutter(60.0))
        assertEquals("f/1.4", LightMeterMath.formatAperture(1.4))
        assertEquals("f/8", LightMeterMath.formatAperture(8.0))
    }

    @Test
    fun exposurePositionSitsBetweenItsNeighbours() {
        // ISO 100, f/8: 1/218 s metered, nearest standard 1/250.
        val ev100 = kotlin.math.ln(64.0 * 218) / kotlin.math.ln(2.0)
        val exposure = LightMeterMath.computeShutter(ev100, 100, 8.0)
        val scale = LightMeterMath.SHUTTER_SCALE
        assertEquals("1/250", scale.labels[exposure.scaleIndex])
        val at250 = scale.positions[exposure.scaleIndex]
        val at125 = scale.positionOf(1 / 125.0)
        // A little to the slower (left) side of 1/250, towards 1/125.
        assertTrue(exposure.position < at250 && exposure.position > at125)
        assertClose(at250 + exposure.deviationStops, exposure.position)
    }

    @Test
    fun apertureScaleIsInStops() {
        val scale = LightMeterMath.APERTURE_SCALE
        assertClose(1.0, scale.positionOf(8.0) - scale.positionOf(5.6), tolerance = 0.03)
        assertClose(2.0, scale.positionOf(2.8) - scale.positionOf(1.4), tolerance = 0.03)
    }

    @Test
    fun visibleLabelsDropCrowdedNeighbours() {
        val scale = LightMeterMath.APERTURE_SCALE
        val f2 = LightMeterMath.APERTURES.indexOf(2.0)
        val f18 = LightMeterMath.APERTURES.indexOf(1.8)
        // f/1.8 and f/2 are a third of a stop apart: only the selected one is shown.
        assertTrue(f2 in scale.visibleLabels(f2) && f18 !in scale.visibleLabels(f2))
        assertTrue(f18 in scale.visibleLabels(f18) && f2 !in scale.visibleLabels(f18))
        // Full stops are all shown.
        val shutter = LightMeterMath.SHUTTER_SCALE
        assertEquals(LightMeterMath.SHUTTER_SECONDS.indices.toSet(), shutter.visibleLabels(4))
    }

    @Test
    fun ticksIncludeThirdsBetweenFullStops() {
        val ticks = LightMeterMath.SHUTTER_SCALE.ticks
        assertEquals(LightMeterMath.SHUTTER_SECONDS.size, ticks.count { it.second })
        assertEquals(2 * (LightMeterMath.SHUTTER_SECONDS.size - 1), ticks.count { !it.second })
    }

    @Test
    fun formatsThirdsOfAStop() {
        assertEquals("0", LightMeterMath.formatThirds(0))
        assertEquals("+3", LightMeterMath.formatThirds(9))
        assertEquals("+3 1/3", LightMeterMath.formatThirds(10))
        assertEquals("−2/3", LightMeterMath.formatThirds(-2))
        assertEquals("−1 1/3", LightMeterMath.formatThirds(-4))
    }
}
