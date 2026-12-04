package com.example.ui.capture

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.analysis.ImageCropper
import com.example.analysis.LiveDetectionBox
import com.example.analysis.OfflineObjectDetector
import com.example.analysis.PerceptualSimilarityEngine
import com.example.data.model.CapturedPaletteItem
import com.example.data.preferences.SettingsRepository
import com.example.data.preferences.UserSettings
import com.example.data.repository.PaletteHistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

data class CaptureUiState(
    val isFlashOn: Boolean = false,
    val liveDetections: List<LiveDetectionBox> = emptyList(),
    val isAnalyzing: Boolean = false,
    val capturedResult: CapturedPaletteItem? = null,
    val selectedRegionIndex: Int = 0,
    val savedObjectCountNotice: Int? = null,
    val errorMessage: String? = null
)

class CaptureViewModel(
    private val repository: PaletteHistoryRepository,
    settingsRepository: SettingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CaptureUiState())
    val uiState: StateFlow<CaptureUiState> = _uiState.asStateFlow()

    val settingsState: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = UserSettings()
        )

    private val liveFrameInFlight = AtomicBoolean(false)

    @Volatile
    private var lastLiveCompletedMs = 0L

    fun toggleFlash() {
        _uiState.update { it.copy(isFlashOn = !it.isFlashOn) }
    }

    fun selectResultRegion(index: Int) {
        _uiState.update { it.copy(selectedRegionIndex = index) }
    }

    fun canAcceptLiveFrame(): Boolean {
        if (_uiState.value.isAnalyzing) return false
        if (_uiState.value.capturedResult != null) return false
        if (liveFrameInFlight.get()) return false
        return System.currentTimeMillis() - lastLiveCompletedMs >= 340L
    }

    fun onLiveSceneFrame(
        uprightBitmap: Bitmap,
        previewWidth: Int,
        previewHeight: Int
    ) {
        if (!canAcceptLiveFrame() || !liveFrameInFlight.compareAndSet(false, true)) {
            runCatching { uprightBitmap.recycle() }
            return
        }
        val maxObjects = settingsState.value.maxObjects

        viewModelScope.launch(Dispatchers.Default) {
            var workingBitmap: Bitmap? = null
            try {
                val scaled = ImageCropper.scaleDownMax(uprightBitmap, maxDimension = 480)
                if (scaled !== uprightBitmap) {
                    runCatching { uprightBitmap.recycle() }
                }
                workingBitmap = scaled

                val boxes = OfflineObjectDetector.detectLiveBoxes(
                    uprightBitmap = scaled,
                    previewWidth = previewWidth,
                    previewHeight = previewHeight,
                    maxObjects = maxObjects
                )
                _uiState.update { it.copy(liveDetections = boxes) }
            } catch (_: Exception) {
                // Ignore transient live detection failures
            } finally {
                lastLiveCompletedMs = System.currentTimeMillis()
                liveFrameInFlight.set(false)
                runCatching { workingBitmap?.recycle() }
                if (!uprightBitmap.isRecycled) {
                    runCatching { uprightBitmap.recycle() }
                }
            }
        }
    }

    fun analyzeAndSaveCameraCapture(
        uprightBitmap: Bitmap,
        previewWidth: Int,
        previewHeight: Int
    ) {
        if (_uiState.value.isAnalyzing) {
            runCatching { uprightBitmap.recycle() }
            return
        }
        val currentSettings = settingsState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, errorMessage = null) }
            try {
                val sceneBitmap = withContext(Dispatchers.Default) {
                    val visible = ImageCropper.cropVisiblePreviewBitmap(
                        source = uprightBitmap,
                        previewWidth = previewWidth,
                        previewHeight = previewHeight
                    )
                    if (visible !== uprightBitmap) {
                        uprightBitmap.recycle()
                    }
                    val scaled = ImageCropper.scaleDownMax(visible, maxDimension = 1280)
                    if (scaled !== visible) {
                        visible.recycle()
                    }
                    scaled
                }
                processFullSceneBitmap(
                    sceneBitmap = sceneBitmap,
                    settings = currentSettings,
                    showSheet = currentSettings.showCapturedSheetAfterShutter
                )
            } catch (e: Exception) {
                runCatching { uprightBitmap.recycle() }
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        errorMessage = e.localizedMessage ?: "Unable to analyze captured scene."
                    )
                }
            }
        }
    }

    fun analyzeAndSavePickedPhoto(context: Context, uri: Uri) {
        if (_uiState.value.isAnalyzing) return
        val currentSettings = settingsState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, errorMessage = null) }
            try {
                val decoded = withContext(Dispatchers.IO) {
                    ImageCropper.decodeBitmapFromUri(context.applicationContext, uri, maxDimension = 1280)
                }
                if (decoded == null) {
                    _uiState.update {
                        it.copy(isAnalyzing = false, errorMessage = "Could not load selected photo.")
                    }
                    return@launch
                }
                processFullSceneBitmap(
                    sceneBitmap = decoded,
                    settings = currentSettings,
                    showSheet = true
                )
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        errorMessage = e.localizedMessage ?: "Failed to analyze photo."
                    )
                }
            }
        }
    }

    private suspend fun processFullSceneBitmap(
        sceneBitmap: Bitmap,
        settings: UserSettings,
        showSheet: Boolean
    ) {
        try {
            val regions = OfflineObjectDetector.analyzeSceneObjects(
                sceneBitmap = sceneBitmap,
                maxObjects = settings.maxObjects,
                swatchCount = settings.swatchCount,
                confidenceThreshold = settings.sensitivity.confidenceThreshold
            )
            val dHash = withContext(Dispatchers.Default) {
                PerceptualSimilarityEngine.computeDHash(sceneBitmap)
            }
            val saved = repository.saveSceneCapture(
                sceneBitmap = sceneBitmap,
                regions = regions,
                perceptualHash = dHash
            )
            _uiState.update {
                if (showSheet) {
                    it.copy(
                        isAnalyzing = false,
                        capturedResult = saved,
                        selectedRegionIndex = 0
                    )
                } else {
                    it.copy(
                        isAnalyzing = false,
                        capturedResult = null,
                        selectedRegionIndex = 0,
                        savedObjectCountNotice = saved.regions.size
                    )
                }
            }
        } finally {
            runCatching { sceneBitmap.recycle() }
        }
    }

    fun renameResultRegion(sceneId: Long, regionIndex: Int, newLabel: String) {
        val trimmed = newLabel.trim()
        if (trimmed.isEmpty()) return
        val current = _uiState.value.capturedResult ?: return
        if (current.id != sceneId) return

        val updatedRegions = current.regions.mapIndexed { idx, region ->
            if (idx == regionIndex) region.copy(label = trimmed) else region
        }
        viewModelScope.launch {
            repository.updateRegions(sceneId, updatedRegions)
            _uiState.update { state ->
                val active = state.capturedResult
                if (active != null && active.id == sceneId) {
                    state.copy(
                        capturedResult = active.copy(
                            objectLabel = updatedRegions.firstOrNull()?.label ?: trimmed,
                            regions = updatedRegions
                        )
                    )
                } else {
                    state
                }
            }
        }
    }

    fun deleteCapturedResult(id: Long) {
        viewModelScope.launch {
            repository.deleteItem(id)
            _uiState.update { state ->
                if (state.capturedResult?.id == id) {
                    state.copy(capturedResult = null)
                } else {
                    state
                }
            }
        }
    }

    fun dismissResult() {
        _uiState.update { it.copy(capturedResult = null, selectedRegionIndex = 0) }
    }

    fun clearSavedNotice() {
        _uiState.update { it.copy(savedObjectCountNotice = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    class Factory(
        private val repository: PaletteHistoryRepository,
        private val settingsRepository: SettingsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CaptureViewModel(repository, settingsRepository) as T
        }
    }
}
