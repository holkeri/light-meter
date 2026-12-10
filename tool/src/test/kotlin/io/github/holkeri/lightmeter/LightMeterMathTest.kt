package io.github.holkeri.lightmeter

import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LightMeterMathTest {

    @Test
    fun isoShiftsEvByWholeStops() {
        assertEquals(10.0, LightMeterMath.evAtIso(8.0, 400.0), 0.01)
        assertEquals(6.0, LightMeterMath.evAtIso(8.0, 25.0), 0.01)
    }

    @Test
    fun aperturePriorityExactMatch() {
        // EV 8 at f/8: t = 64 / 256 = 1/4, an exact standard speed
        val exposure = LightMeterMath.compute(ev100 = 8.0, iso = 100.0, fixed = Setting.APERTURE, fixedValue = 8.0)
        assertEquals("1/4", exposure.valueText)
        assertEquals(0.0, exposure.deviationStops, 0.01)
    }

    @Test
    fun aperturePrioritySnapsToNearestSpeed() {
        // EV 12 at f/8: t = 64 / 4096 = 1/64, snaps to 1/60 slightly over
        val exposure = LightMeterMath.compute(ev100 = 12.0, iso = 100.0, fixed = Setting.APERTURE, fixedValue = 8.0)
        assertEquals("1/60", exposure.valueText)
        assertTrue(exposure.deviationStops > 0.0 && exposure.deviationStops < 0.2)
    }

    @Test
    fun shutterPrioritySnapsToNearestAperture() {
        // EV 8 at 1/125: N = sqrt(256/125) ≈ 1.43, snaps to f/1.4 slightly over
        val exposure = LightMeterMath.compute(ev100 = 8.0, iso = 100.0, fixed = Setting.SHUTTER, fixedValue = 1 / 125.0)
        assertEquals("f/1.4", exposure.valueText)
        assertTrue(exposure.deviationStops > 0.0 && exposure.deviationStops < 0.2)
    }

    @Test
    fun offScaleReadingsClampWithVisibleDeviation() {
        // Bright sun, wide aperture, fast film: exact time is far beyond 1/4000
        val exposure = LightMeterMath.compute(ev100 = 15.0, iso = 3200.0, fixed = Setting.APERTURE, fixedValue = 1.4)
        assertEquals("1/4000", exposure.valueText)
        assertTrue(exposure.deviationStops > 1.0)
    }

    @Test
    fun longExposuresReachSixtySeconds() {
        // EV 0 at f/8: t = 64s, snaps to 60s just under
        val exposure = LightMeterMath.compute(ev100 = 0.0, iso = 100.0, fixed = Setting.APERTURE, fixedValue = 8.0)
        assertEquals("60s", exposure.valueText)
        assertTrue(abs(exposure.deviationStops) < 0.2)
    }

    @Test
    fun nearestSnapsInStopSpace() {
        // Exact match
        val f56 = LightMeterMath.APERTURES.indexOf(5.6)
        val f8 = LightMeterMath.APERTURES.indexOf(8.0)
        assertEquals(f8, LightMeterMath.APERTURE_SCALE.nearest(8.0))
        // Between values: the geometric midpoint of f/5.6 and f/8 is ~6.69,
        // so 6.6 snaps down to f/5.6 and 6.8 snaps up to f/8
        assertEquals(f56, LightMeterMath.APERTURE_SCALE.nearest(6.6))
        assertEquals(f8, LightMeterMath.APERTURE_SCALE.nearest(6.8))
        // Out of range clamps to the ends
        assertEquals(0, LightMeterMath.APERTURE_SCALE.nearest(0.5))
        assertEquals(
            LightMeterMath.APERTURES.lastIndex,
            LightMeterMath.APERTURE_SCALE.nearest(90.0),
        )
    }

    @Test
    fun cameraExposureReducesToEv100() {
        // Sunny 16: f/16, 1/100 at ISO 100 is about EV 14.6
        assertEquals(14.64, LightMeterMath.ev100FromCamera(1 / 100.0, 100.0, 16.0), 0.01)
        // Same light at ISO 400 needs two stops less exposure, EV100 unchanged
        assertEquals(14.64, LightMeterMath.ev100FromCamera(1 / 400.0, 400.0, 16.0), 0.01)
        // f/1.8, 1/30, ISO 800: a dim interior around EV 3.6
        assertEquals(3.6, LightMeterMath.ev100FromCamera(1 / 30.0, 800.0, 1.8), 0.05)
    }

    @Test
    fun includesCommonLensApertures() {
        listOf(1.2, 1.8, 32.0).forEach { assertTrue(it in LightMeterMath.APERTURES) }
        assertEquals(LightMeterMath.APERTURES, LightMeterMath.APERTURES.sorted())
        assertEquals("f/1.8", LightMeterMath.formatAperture(1.8))
    }

    @Test
    fun nearestFindsStoredIsoValues() {
        // Every value in the list maps back to its own index
        LightMeterMath.ISO_VALUES.forEachIndexed { index, iso ->
            assertEquals(index, LightMeterMath.ISO_SCALE.nearest(iso))
        }
        // A value no longer in the list snaps to the nearest neighbor
        assertEquals(
            LightMeterMath.ISO_VALUES.indexOf(160.0),
            LightMeterMath.ISO_SCALE.nearest(150.0),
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
        val ev100 = kotlin.math.log2(64.0 * 218)
        val exposure = LightMeterMath.compute(ev100, 100.0, Setting.APERTURE, 8.0)
        val scale = LightMeterMath.SHUTTER_SCALE
        assertEquals("1/250", scale.labels[exposure.scaleIndex])
        val at250 = scale.positions[exposure.scaleIndex]
        val at125 = scale.positionOf(1 / 125.0)
        // A little to the slower (left) side of 1/250, towards 1/125.
        assertTrue(exposure.position < at250 && exposure.position > at125)
        assertEquals(at250 + exposure.deviationStops, exposure.position, 0.01)
    }

    @Test
    fun apertureScaleIsInStops() {
        val scale = LightMeterMath.APERTURE_SCALE
        assertEquals(1.0, scale.positionOf(8.0) - scale.positionOf(5.6), 0.03)
        assertEquals(2.0, scale.positionOf(2.8) - scale.positionOf(1.4), 0.03)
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
    fun storedSettingsSnapToTheScales() {
        val stored = mutablePreferencesOf(
            LightMeterPreferences.ISO to 150,
            LightMeterPreferences.APERTURE_PRIORITY to false,
            LightMeterPreferences.SHUTTER_SECONDS to 1 / 200.0,
        ).toSettings()
        assertEquals(160.0, stored.iso)
        assertEquals(Setting.SHUTTER, stored.priority)
        assertEquals("1/250", Setting.SHUTTER.scale.labels[stored.fixedIndex])
        // Unset values fall back to the defaults.
        assertEquals(Settings(), mutablePreferencesOf().toSettings())
        assertEquals(8.0, Settings().fixedValue)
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
