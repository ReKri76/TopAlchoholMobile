package io.rekri.topalchoholmobile

import android.content.Context
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import kotlinx.coroutines.flow.first

private val Context.carSettingsDataStore by preferencesDataStore(name = "car_settings")

data class CarSettings(
    val wheelRadius: Double = 0.4572,
    val finalDrive: Double = 4.1,
    val gearRatios: List<Double> = listOf(2.48, 1.48, 1.0),
) {
    init {
        require(wheelRadius.isFinite() && wheelRadius > 0) { "Wheel radius must be positive and finite" }
        require(finalDrive.isFinite() && finalDrive > 0) { "Final drive must be positive and finite" }
        require(gearRatios.isNotEmpty() && gearRatios.all { it.isFinite() && it > 0 }) {
            "Gear ratios must contain at least one positive, finite ratio"
        }
    }
}

class CarSettingsStore(context: Context) {
    private val dataStore = context.applicationContext.carSettingsDataStore
    private val gson = Gson()
    private val wheelRadiusKey = doublePreferencesKey("wheel_radius")
    private val finalDriveKey = doublePreferencesKey("final_drive")
    private val gearRatiosKey = stringPreferencesKey("gear_ratios")

    suspend fun load(): CarSettings {
        val preferences = dataStore.data.first()
        val defaults = CarSettings()
        val wheelRadius = preferences[wheelRadiusKey]
            ?.takeIf { it.isFinite() && it > 0 } ?: defaults.wheelRadius
        val finalDrive = preferences[finalDriveKey]
            ?.takeIf { it.isFinite() && it > 0 } ?: defaults.finalDrive
        val gearRatios = runCatching {
            val savedRatios = gson.fromJson(preferences[gearRatiosKey], Array<Double>::class.java)?.toList()
            savedRatios?.takeIf { ratios ->
                ratios.isNotEmpty() && ratios.all { it.isFinite() && it > 0 }
            }
        }.getOrNull() ?: defaults.gearRatios

        return CarSettings(wheelRadius, finalDrive, gearRatios)
    }

    suspend fun save(settings: CarSettings) {
        dataStore.edit { preferences ->
            preferences[wheelRadiusKey] = settings.wheelRadius
            preferences[finalDriveKey] = settings.finalDrive
            preferences[gearRatiosKey] = gson.toJson(settings.gearRatios)
        }
    }
}
