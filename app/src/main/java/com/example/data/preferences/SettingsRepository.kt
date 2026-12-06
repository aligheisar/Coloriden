package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.analysis.DeviceCapabilityChecker
import com.example.ui.components.ColorReadoutFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "color_iden_settings"
)

enum class ThemeMode {
    SYSTEM, LIGHT, DARK
}

enum class DetectionSensitivity(val confidenceThreshold: Float) {
    RELAXED(0.35f),
    BALANCED(0.45f),
    STRICT(0.60f)
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val defaultColorFormat: ColorReadoutFormat = ColorReadoutFormat.HEX,
    val swatchCount: Int = 5,
    val maxObjects: Int = 5,
    val sensitivity: DetectionSensitivity = DetectionSensitivity.BALANCED,
    val hapticsEnabled: Boolean = true,
    val showCapturedSheetAfterShutter: Boolean = true,
    val liveDetectionEnabled: Boolean = true
)

class SettingsRepository(private val context: Context) {

    val deviceCapability by lazy { DeviceCapabilityChecker.assess(context.applicationContext) }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val DEFAULT_FORMAT = stringPreferencesKey("default_color_format")
        val SWATCH_COUNT = intPreferencesKey("swatch_count")
        val MAX_OBJECTS = intPreferencesKey("max_objects")
        val SENSITIVITY = stringPreferencesKey("detection_sensitivity")
        val HAPTICS = booleanPreferencesKey("haptics_enabled")
        val SHOW_CAPTURED_SHEET = booleanPreferencesKey("show_captured_sheet_after_shutter")
        val LIVE_DETECTION_ENABLED = booleanPreferencesKey("live_detection_enabled")
    }

    val settingsFlow: Flow<UserSettings> = context.settingsDataStore.data.map { prefs ->
        val defaultLiveEnabled = !deviceCapability.isLowResourceDevice
        UserSettings(
            themeMode = prefs[Keys.THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            defaultColorFormat = prefs[Keys.DEFAULT_FORMAT]
                ?.let { runCatching { ColorReadoutFormat.valueOf(it) }.getOrNull() }
                ?: ColorReadoutFormat.HEX,
            swatchCount = (prefs[Keys.SWATCH_COUNT] ?: 5).coerceIn(4, 6),
            maxObjects = (prefs[Keys.MAX_OBJECTS] ?: 5).coerceIn(1, 5),
            sensitivity = prefs[Keys.SENSITIVITY]
                ?.let { runCatching { DetectionSensitivity.valueOf(it) }.getOrNull() }
                ?: DetectionSensitivity.BALANCED,
            hapticsEnabled = prefs[Keys.HAPTICS] ?: true,
            showCapturedSheetAfterShutter = prefs[Keys.SHOW_CAPTURED_SHEET] ?: true,
            liveDetectionEnabled = prefs[Keys.LIVE_DETECTION_ENABLED] ?: defaultLiveEnabled
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setDefaultColorFormat(format: ColorReadoutFormat) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_FORMAT] = format.name }
    }

    suspend fun setSwatchCount(count: Int) {
        context.settingsDataStore.edit { it[Keys.SWATCH_COUNT] = count.coerceIn(4, 6) }
    }

    suspend fun setMaxObjects(maxObjects: Int) {
        context.settingsDataStore.edit { it[Keys.MAX_OBJECTS] = maxObjects.coerceIn(1, 5) }
    }

    suspend fun setSensitivity(sensitivity: DetectionSensitivity) {
        context.settingsDataStore.edit { it[Keys.SENSITIVITY] = sensitivity.name }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.HAPTICS] = enabled }
    }

    suspend fun setShowCapturedSheetAfterShutter(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_CAPTURED_SHEET] = enabled }
    }

    suspend fun setLiveDetectionEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.LIVE_DETECTION_ENABLED] = enabled }
    }
}
