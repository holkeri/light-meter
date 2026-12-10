package io.github.holkeri.lightmeter

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.viewModelScope
import androidx.compose.ui.graphics.ImageBitmap
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.ui.LightCameraExposure
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class LightMeterViewModel(
    private val dataStore: DataStore<Preferences>,
) : LightViewModel<Unit>() {

    data class UiState(
        val meteringMode: MeteringMode = MeteringMode.DEFAULT,
        /** While true the reading is held, and the preview is replaced by [frozenFrame]. */
        val exposureLocked: Boolean = false,
        /** A photo taken when locking; null while it's being taken. */
        val frozenFrame: ImageBitmap? = null,
        val correctionThirds: Int = LightMeterMath.DEFAULT_CAMERA_CORRECTION_THIRDS,
        val cameraExposure: LightCameraExposure? = null,
        val isoIndex: Int = LightMeterMath.ISO_VALUES.indexOf(100),
        val aperturePriority: Boolean = true,
        val apertureIndex: Int = LightMeterMath.APERTURES.indexOf(8.0),
        val shutterIndex: Int = LightMeterMath.SHUTTER_SECONDS.indexOf(1 / 125.0),
    ) {
        val iso: Int get() = LightMeterMath.ISO_VALUES[isoIndex]
        val aperture: Double get() = LightMeterMath.APERTURES[apertureIndex]
        val shutter: Double get() = LightMeterMath.SHUTTER_SECONDS[shutterIndex]

        /** The setting the user fixes (stepped beside the preview). */
        val fixedName: String get() = if (aperturePriority) "Aperture" else "Shutter"
        val fixedValueText: String
            get() = if (aperturePriority) LightMeterMath.formatAperture(aperture) else LightMeterMath.formatShutter(shutter)

        /** The setting the meter computes (shown on the tuner). */
        val computedName: String get() = if (aperturePriority) "Shutter" else "Aperture"

        /** The camera's reading worked out for the current settings; null before the first one. */
        val reading: Reading?
            get() {
                val camera = cameraExposure ?: return null
                val ev100 = LightMeterMath.ev100FromCamera(
                    camera.exposureTimeSeconds, camera.iso.toDouble(), camera.aperture,
                ) + correctionThirds / 3.0
                val exposure = if (aperturePriority) {
                    LightMeterMath.computeShutter(ev100, iso, aperture)
                } else {
                    LightMeterMath.computeAperture(ev100, iso, shutter)
                }
                return Reading(LightMeterMath.evAtIso(ev100, iso), exposure)
            }
    }

    data class Reading(
        /** EV at the chosen ISO, after the camera correction. */
        val ev: Double,
        val exposure: LightMeterMath.Exposure,
    )

    val state = MutableStateFlow(UiState())

    init {
        viewModelScope.launch {
            val prefs = dataStore.data.first()
            state.update { current ->
                current.copy(
                    meteringMode = MeteringMode.fromName(prefs[LightMeterPreferences.METERING_MODE]),
                    isoIndex = prefs.nearestIndex(LightMeterPreferences.ISO, LightMeterMath.ISO_VALUES)
                        ?: current.isoIndex,
                    aperturePriority = prefs[LightMeterPreferences.APERTURE_PRIORITY]
                        ?: current.aperturePriority,
                    apertureIndex = prefs.nearestIndex(LightMeterPreferences.APERTURE, LightMeterMath.APERTURES)
                        ?: current.apertureIndex,
                    shutterIndex = prefs.nearestIndex(LightMeterPreferences.SHUTTER_SECONDS, LightMeterMath.SHUTTER_SECONDS)
                        ?: current.shutterIndex,
                )
            }
        }
        // Changed on the settings screen: follow them for the view model's lifetime.
        viewModelScope.launch {
            dataStore.data
                .map { it.cameraCorrectionThirds() }
                .distinctUntilChanged()
                .collect { correction -> state.update { it.copy(correctionThirds = correction) } }
        }
    }

    fun onCameraExposure(exposure: LightCameraExposure) {
        state.update { if (it.exposureLocked) it else it.copy(cameraExposure = exposure) }
    }

    fun toggleExposureLock() {
        // Nothing to hold until there's a reading.
        state.update {
            if (!it.exposureLocked && it.cameraExposure == null) it
            else it.copy(exposureLocked = !it.exposureLocked, frozenFrame = null)
        }
    }

    fun onFrozenFrame(frame: ImageBitmap) {
        state.update { if (it.exposureLocked) it.copy(frozenFrame = frame) else it }
    }

    fun cycleMeteringMode() {
        state.update { it.copy(meteringMode = it.meteringMode.next) }
        persist()
    }

    fun stepIso(delta: Int) {
        state.update { it.copy(isoIndex = LightMeterMath.stepIndex(LightMeterMath.ISO_VALUES, it.isoIndex, delta)) }
        persist()
    }

    fun stepFixedValue(delta: Int) {
        state.update {
            if (it.aperturePriority) {
                it.copy(apertureIndex = LightMeterMath.stepIndex(LightMeterMath.APERTURES, it.apertureIndex, delta))
            } else {
                it.copy(shutterIndex = LightMeterMath.stepIndex(LightMeterMath.SHUTTER_SECONDS, it.shutterIndex, delta))
            }
        }
        persist()
    }

    fun togglePriority() {
        state.update { it.copy(aperturePriority = !it.aperturePriority) }
        persist()
    }

    private fun persist() {
        val snapshot = state.value
        viewModelScope.launch {
            dataStore.edit { prefs ->
                prefs[LightMeterPreferences.ISO] = snapshot.iso
                prefs[LightMeterPreferences.APERTURE_PRIORITY] = snapshot.aperturePriority
                prefs[LightMeterPreferences.APERTURE] = snapshot.aperture
                prefs[LightMeterPreferences.SHUTTER_SECONDS] = snapshot.shutter
                prefs[LightMeterPreferences.METERING_MODE] = snapshot.meteringMode.name
            }
        }
    }
}

/** Index of the stored value's nearest entry in [values]; null if nothing is stored. */
private fun <T : Number> Preferences.nearestIndex(key: Preferences.Key<T>, values: List<Number>): Int? =
    this[key]?.let { LightMeterMath.nearestIndex(values, it) }
