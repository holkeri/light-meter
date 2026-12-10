package io.github.holkeri.lightmeter

import androidx.compose.ui.graphics.ImageBitmap
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.ui.LightCameraExposure
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class LightMeterViewModel(
    private val dataStore: DataStore<Preferences>,
) : LightViewModel<Unit>() {

    /** Whether the reading follows the camera or is held. */
    sealed interface Lock {
        data object Live : Lock

        /** Held at [exposure]. [frame] is the preview at that moment; null until it's captured. */
        data class Held(val exposure: LightCameraExposure, val frame: ImageBitmap? = null) : Lock
    }

    data class UiState(
        val settings: Settings = Settings(),
        val lock: Lock = Lock.Live,
        /** The camera's latest exposure; null before the first one. */
        val cameraExposure: LightCameraExposure? = null,
    ) {
        val fixed: Setting get() = settings.priority
        val computed: Setting get() = fixed.other
        val isoText: String get() = LightMeterMath.ISO_SCALE.labels[settings.isoIndex]
        val fixedValueText: String get() = fixed.scale.labels[settings.fixedIndex]
        val locked: Boolean get() = lock is Lock.Held
        val frozenFrame: ImageBitmap? get() = (lock as? Lock.Held)?.frame

        /** The reading worked out for the current settings; null before the first exposure. */
        val reading: Reading?
            get() {
                val camera = (lock as? Lock.Held)?.exposure ?: cameraExposure ?: return null
                val ev100 = LightMeterMath.ev100FromCamera(
                    camera.exposureTimeSeconds, camera.iso.toDouble(), camera.aperture,
                ) + settings.correctionThirds / 3.0
                return Reading(
                    ev = LightMeterMath.evAtIso(ev100, settings.iso),
                    exposure = LightMeterMath.compute(ev100, settings.iso, fixed, settings.fixedValue),
                )
            }
    }

    data class Reading(
        /** EV at the chosen ISO, after the camera correction. */
        val ev: Double,
        val exposure: LightMeterMath.Exposure,
    )

    val state = MutableStateFlow(UiState())

    init {
        // The stored settings are the source of truth: changes here and on the settings
        // screen both arrive through this.
        viewModelScope.launch {
            dataStore.data
                .map { it.toSettings() }
                .distinctUntilChanged()
                .collect { settings -> state.update { it.copy(settings = settings) } }
        }
    }

    fun onCameraExposure(exposure: LightCameraExposure) {
        state.update { it.copy(cameraExposure = exposure) }
    }

    fun toggleExposureLock() {
        state.update {
            when (it.lock) {
                is Lock.Held -> it.copy(lock = Lock.Live)
                // Nothing to hold until there's a reading.
                Lock.Live -> it.cameraExposure?.let { exposure -> it.copy(lock = Lock.Held(exposure)) } ?: it
            }
        }
    }

    fun onFrozenFrame(frame: ImageBitmap) {
        state.update {
            val lock = it.lock
            if (lock is Lock.Held && lock.frame == null) it.copy(lock = lock.copy(frame = frame)) else it
        }
    }

    fun cycleMeteringMode() = edit { prefs, settings ->
        prefs[LightMeterPreferences.METERING_MODE] = settings.meteringMode.next.name
    }

    fun stepIso(delta: Int) = edit { prefs, settings ->
        val scale = LightMeterMath.ISO_SCALE
        prefs[LightMeterPreferences.ISO] = scale.values[scale.step(settings.isoIndex, delta)].roundToInt()
    }

    fun stepFixedValue(delta: Int) = edit { prefs, settings ->
        val fixed = settings.priority
        prefs[fixed.valueKey] = fixed.scale.values[fixed.scale.step(settings.fixedIndex, delta)]
    }

    fun togglePriority() = edit { prefs, settings ->
        prefs[LightMeterPreferences.APERTURE_PRIORITY] = settings.priority != Setting.APERTURE
    }

    /** Changes the stored settings, starting from what's stored now. */
    private fun edit(change: (MutablePreferences, Settings) -> Unit) {
        viewModelScope.launch { dataStore.edit { change(it, it.toSettings()) } }
    }
}
