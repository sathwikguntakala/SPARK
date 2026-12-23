package com.spark.optimizer.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore(
    "settings", corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

data class SparkSettings(
    val onboarded: Boolean = false,
    val reducedMotion: Boolean = false,
    val highRefresh: Boolean = true,
    val glassBlur: Boolean = true,
    val heatAlerts: Boolean = true,
    val measureFps: Boolean = true,
    val askAfterMinutes: Int = 10,
    val chosenApps: Set<String> = emptySet(),
    val pingHost: String = "one.one.one.one",
)

class SettingsStore(private val context: Context) {
    val flow: Flow<SparkSettings> = context.store.data.map { p ->
        val d = SparkSettings()
        SparkSettings(
            p[ONBOARDED] ?: d.onboarded, p[REDUCED] ?: d.reducedMotion, p[REFRESH] ?: d.highRefresh,
            p[BLUR] ?: d.glassBlur, p[HEAT] ?: d.heatAlerts, p[FPS] ?: d.measureFps,
            (p[ASK] ?: d.askAfterMinutes).coerceIn(2, 60), p[APPS] ?: d.chosenApps, p[HOST] ?: d.pingHost,
        )
    }

    suspend fun setOnboarded(v: Boolean) = put(ONBOARDED, v)
    suspend fun setReducedMotion(v: Boolean) = put(REDUCED, v)
    suspend fun setHighRefresh(v: Boolean) = put(REFRESH, v)
    suspend fun setGlassBlur(v: Boolean) = put(BLUR, v)
    suspend fun setHeatAlerts(v: Boolean) = put(HEAT, v)
    suspend fun setMeasureFps(v: Boolean) = put(FPS, v)
    suspend fun setAskAfter(minutes: Int) = put(ASK, minutes)
    suspend fun setChosenApps(v: Set<String>) = put(APPS, v)
    suspend fun setPingHost(v: String) = put(HOST, v)

    private suspend fun <T> put(key: Preferences.Key<T>, value: T) {
        context.store.edit { it[key] = value }
    }

    private companion object {
        val ONBOARDED = booleanPreferencesKey("onboarded")
        val REDUCED = booleanPreferencesKey("reduced_motion")
        val REFRESH = booleanPreferencesKey("high_refresh")
        val BLUR = booleanPreferencesKey("glass_blur")
        val HEAT = booleanPreferencesKey("heat_alerts")
        val FPS = booleanPreferencesKey("measure_fps")
        val ASK = intPreferencesKey("ask_after_minutes")
        val APPS = stringSetPreferencesKey("chosen_apps")
        val HOST = stringPreferencesKey("ping_host")
    }
}
