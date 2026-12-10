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
}

/** Where each setting's fixed value is stored. */
val Setting.valueKey: Preferences.Key<Double>
    get() = when (this) {
        Setting.APERTURE -> LightMeterPreferences.APERTURE
        Setting.SHUTTER -> LightMeterPreferences.SHUTTER_SECONDS
    }

/** The user's settings; each value is an index on its scale. */
data class Settings(
    val meteringMode: MeteringMode = MeteringMode.DEFAULT,
    val isoIndex: Int = LightMeterMath.ISO_SCALE.nearest(DEFAULT_ISO),
    /** The setting the user fixes; the meter computes the other. */
    val priority: Setting = Setting.APERTURE,
    val fixedIndices: Map<Setting, Int> = Setting.entries.associateWith { it.scale.nearest(it.defaultValue) },
    val correctionThirds: Int = LightMeterMath.DEFAULT_CAMERA_CORRECTION_THIRDS,
) {
    val iso: Double get() = LightMeterMath.ISO_SCALE.values[isoIndex]
    val fixedIndex: Int get() = fixedIndices.getValue(priority)
    val fixedValue: Double get() = priority.scale.values[fixedIndex]
}

private const val DEFAULT_ISO = 100.0

/** The stored settings; values no longer on a scale snap to the nearest one. */
fun Preferences.toSettings(): Settings {
    val defaults = Settings()
    return Settings(
        meteringMode = MeteringMode.fromName(this[LightMeterPreferences.METERING_MODE]),
        isoIndex = this[LightMeterPreferences.ISO]?.let { LightMeterMath.ISO_SCALE.nearest(it.toDouble()) }
            ?: defaults.isoIndex,
        priority = if (this[LightMeterPreferences.APERTURE_PRIORITY] != false) Setting.APERTURE else Setting.SHUTTER,
        fixedIndices = Setting.entries.associateWith { setting ->
            this[setting.valueKey]?.let { setting.scale.nearest(it) } ?: defaults.fixedIndices.getValue(setting)
        },
        correctionThirds = this[LightMeterPreferences.CAMERA_CORRECTION_THIRDS] ?: defaults.correctionThirds,
    )
}

