package io.github.holkeri.lightmeter

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/** How much of the camera frame auto-exposure measures. */
enum class MeteringMode(
    /** Centre area as a fraction of the frame's width and height. */
    val areaSize: Float,
    val label: String,
) {
    CENTER(0.5f, "Center"),
    SPOT(0.1f, "Spot"),
    FULL(1f, "Full");

    /** The mode after this one, cycling: center → spot → full → center. */
    val next: MeteringMode get() = entries[(ordinal + 1) % entries.size]

    companion object {
        val DEFAULT = CENTER

        fun fromName(name: String?): MeteringMode = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

object LightMeterPreferences {
    val ISO = intPreferencesKey("iso")
    val APERTURE_PRIORITY = booleanPreferencesKey("aperture_priority")
    val APERTURE = doublePreferencesKey("aperture")
    val SHUTTER_SECONDS = doublePreferencesKey("shutter_seconds")
    val METERING_MODE = stringPreferencesKey("metering_mode")
    val CAMERA_CORRECTION_THIRDS = intPreferencesKey("camera_correction_thirds")
    val SHOW_CAMERA_VALUES = booleanPreferencesKey("show_camera_values")
}

/** The stored camera correction, or the default. */
fun Preferences.cameraCorrectionThirds(): Int =
    this[LightMeterPreferences.CAMERA_CORRECTION_THIRDS]
        ?: LightMeterMath.DEFAULT_CAMERA_CORRECTION_THIRDS

fun Preferences.showCameraValues(): Boolean = this[LightMeterPreferences.SHOW_CAMERA_VALUES] ?: false
