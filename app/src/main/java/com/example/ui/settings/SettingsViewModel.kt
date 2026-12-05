package com.example.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.analysis.DeviceCapabilityProfile
import com.example.data.preferences.DetectionSensitivity
import com.example.data.preferences.SettingsRepository
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UserSettings
import com.example.data.repository.PaletteHistoryRepository
import com.example.ui.components.ColorReadoutFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: UserSettings = UserSettings(),
    val savedSceneCount: Int = 0,
    val storageBytes: Long = 0L,
    val isLowResourceDevice: Boolean = false,
    val deviceResourceSummary: String = ""
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val historyRepository: PaletteHistoryRepository
) : ViewModel() {

    private val refreshTrigger = MutableStateFlow(0)

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settingsFlow,
        historyRepository.observeHistory(),
        refreshTrigger
    ) { settings, history, _ ->
        val bytes = runCatching { historyRepository.getCapturesStorageBytes() }.getOrDefault(0L)
        val capability: DeviceCapabilityProfile = settingsRepository.deviceCapability
        SettingsUiState(
            settings = settings,
            savedSceneCount = history.size,
            storageBytes = bytes,
            isLowResourceDevice = capability.isLowResourceDevice,
            deviceResourceSummary = capability.reason
        )
    }
        .flowOn(Dispatchers.IO)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SettingsUiState()
        )

    fun refreshStorage() {
        refreshTrigger.update { it + 1 }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDynamicColor(enabled) }
    }

    fun setDefaultColorFormat(format: ColorReadoutFormat) {
        viewModelScope.launch { settingsRepository.setDefaultColorFormat(format) }
    }

    fun setSwatchCount(count: Int) {
        viewModelScope.launch { settingsRepository.setSwatchCount(count) }
    }

    fun setMaxObjects(maxObjects: Int) {
        viewModelScope.launch { settingsRepository.setMaxObjects(maxObjects) }
    }

    fun setSensitivity(sensitivity: DetectionSensitivity) {
        viewModelScope.launch { settingsRepository.setSensitivity(sensitivity) }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setHapticsEnabled(enabled) }
    }

    fun setShowCapturedSheetAfterShutter(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setShowCapturedSheetAfterShutter(enabled) }
    }

    fun setLiveDetectionEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setLiveDetectionEnabled(enabled) }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            historyRepository.clearAll()
            refreshTrigger.update { it + 1 }
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val historyRepository: PaletteHistoryRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(settingsRepository, historyRepository) as T
        }
    }
}
