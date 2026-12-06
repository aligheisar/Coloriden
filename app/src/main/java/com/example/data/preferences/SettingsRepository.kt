package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.components.ColorReadoutFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "color_iden_settings"
)

private fun normalizeLiveDetectionFps(fps: Int): Int = when (fps.coerceIn(3, 10)) {
    in 3..4 -> 3
    in 5..7 -> 5
    else -> 10
}

enum class ThemeMode {
    SYSTEM, LIGHT, DARK
}

enum class DetectionSensitivity(val confidenceThreshold: Float) {
    RELAXED(0.35f),
    BALANCED(0.50f),
    STRICT(0.68f)
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val defaultColorFormat: ColorReadoutFormat = ColorReadoutFormat.HEX,
    val swatchCount: Int = 5,
    val maxObjects: Int = 5,
    val liveDetectionFps: Int = 5,
    val liveDetectionEnabled: Boolean = true,
    val detailMaskOverlayEnabled: Boolean = true,
    val sensitivity: DetectionSensitivity = DetectionSensitivity.BALANCED,
    val hapticsEnabled: Boolean = true,
    val showCapturedSheetAfterShutter: Boolean = true
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val DEFAULT_FORMAT = stringPreferencesKey("default_color_format")
        val SWATCH_COUNT = intPreferencesKey("swatch_count")
        val MAX_OBJECTS = intPreferencesKey("max_objects")
        val LIVE_DETECTION_FPS = intPreferencesKey("live_detection_fps")
        val LIVE_DETECTION_ENABLED = booleanPreferencesKey("live_detection_enabled")
        val DETAIL_MASK_OVERLAY_ENABLED = booleanPreferencesKey("detail_mask_overlay_enabled")
        val SENSITIVITY = stringPreferencesKey("detection_sensitivity")
        val HAPTICS = booleanPreferencesKey("haptics_enabled")
        val SHOW_CAPTURED_SHEET = booleanPreferencesKey("show_captured_sheet_after_shutter")
    }

    val settingsFlow: Flow<UserSettings> = context.settingsDataStore.data.map { prefs ->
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
            liveDetectionFps = normalizeLiveDetectionFps(prefs[Keys.LIVE_DETECTION_FPS] ?: 5),
            liveDetectionEnabled = prefs[Keys.LIVE_DETECTION_ENABLED] ?: true,
            detailMaskOverlayEnabled = prefs[Keys.DETAIL_MASK_OVERLAY_ENABLED] ?: true,
            sensitivity = prefs[Keys.SENSITIVITY]
                ?.let { runCatching { DetectionSensitivity.valueOf(it) }.getOrNull() }
                ?: DetectionSensitivity.BALANCED,
            hapticsEnabled = prefs[Keys.HAPTICS] ?: true,
            showCapturedSheetAfterShutter = prefs[Keys.SHOW_CAPTURED_SHEET] ?: true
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

    suspend fun setLiveDetectionFps(fps: Int) {
        context.settingsDataStore.edit { it[Keys.LIVE_DETECTION_FPS] = normalizeLiveDetectionFps(fps) }
    }

    suspend fun setLiveDetectionEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.LIVE_DETECTION_ENABLED] = enabled }
    }

    suspend fun setDetailMaskOverlayEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.DETAIL_MASK_OVERLAY_ENABLED] = enabled }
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
}
