package com.example.ui.capture

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.analysis.ImageCropper
import com.example.analysis.LetterboxTransform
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
    val liveInferenceMs: Long = 0L,
    val showSlowLiveHint: Boolean = false,
    val isAnalyzing: Boolean = false,
    val capturedResult: CapturedPaletteItem? = null,
    val selectedRegionIndex: Int = 0,
    val savedObjectCountNotice: Int? = null,
    val errorMessage: String? = null
)

class CaptureViewModel(
    private val repository: PaletteHistoryRepository,
    private val settingsRepository: SettingsRepository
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
    private val captureInFlight = AtomicBoolean(false)

    @Volatile
    private var lastLiveCompletedMs = 0L

    @Volatile
    private var slowFrameStreak = 0

    @Volatile
    private var slowHintDismissed = false

    fun toggleFlash() {
        _uiState.update { it.copy(isFlashOn = !it.isFlashOn) }
    }

    fun selectResultRegion(index: Int) {
        _uiState.update { it.copy(selectedRegionIndex = index) }
    }

    fun onLiveDetectionSettingChanged(enabled: Boolean) {
        if (!enabled) {
            slowFrameStreak = 0
            OfflineObjectDetector.releaseLiveDetectorAsync()
            _uiState.update {
                it.copy(
                    liveDetections = emptyList(),
                    liveInferenceMs = 0L,
                    showSlowLiveHint = false
                )
            }
        } else {
            OfflineObjectDetector.resetLiveTracking()
        }
    }

    fun disableLiveDetectionFromBanner() {
        slowHintDismissed = true
        onLiveDetectionSettingChanged(false)
        viewModelScope.launch {
            settingsRepository.setLiveDetectionEnabled(false)
        }
    }

    fun dismissSlowLiveHint() {
        slowHintDismissed = true
        _uiState.update { it.copy(showSlowLiveHint = false) }
    }

    fun canAcceptLiveFrame(): Boolean {
        if (!settingsState.value.liveDetectionEnabled) return false
        if (captureInFlight.get() || _uiState.value.isAnalyzing) return false
        if (_uiState.value.capturedResult != null) return false
        if (liveFrameInFlight.get()) return false
        return SystemClock.elapsedRealtime() - lastLiveCompletedMs >= MIN_LIVE_INTERVAL_MS
    }

    fun beginCapturePending(): Boolean {
        if (!captureInFlight.compareAndSet(false, true)) return false
        _uiState.update { it.copy(isAnalyzing = true, errorMessage = null) }
        return true
    }

    fun cancelCapturePending(message: String? = null) {
        captureInFlight.set(false)
        _uiState.update {
            it.copy(
                isAnalyzing = false,
                errorMessage = message ?: it.errorMessage
            )
        }
    }

    /**
     * Called on CameraX ImageAnalysis background executor.
     * Prepares the 320x320 letterboxed RGB buffer synchronously before caller closes ImageProxy,
     * then dispatches EfficientDet-Lite0 inference asynchronously on OfflineObjectDetector's live thread.
     */
    fun onLiveImageProxy(
        context: Context,
        imageProxy: ImageProxy,
        previewWidth: Int,
        previewHeight: Int,
        isFrontCamera: Boolean = false
    ) {
        if (!canAcceptLiveFrame()) return
        if (!liveFrameInFlight.compareAndSet(false, true)) return

        val transform: LetterboxTransform? = OfflineObjectDetector.tryAcquireAndPrepareLiveFrame(imageProxy)
        if (transform == null) {
            liveFrameInFlight.set(false)
            return
        }

        val currentSettings = settingsState.value
        val appContext = context.applicationContext
        viewModelScope.launch {
            try {
                val result = OfflineObjectDetector.runPreparedLiveInference(
                    context = appContext,
                    transform = transform,
                    previewWidth = previewWidth,
                    previewHeight = previewHeight,
                    maxObjects = currentSettings.maxObjects,
                    scoreThreshold = currentSettings.sensitivity.confidenceThreshold,
                    isFrontCamera = isFrontCamera
                )
                if (result != null && settingsState.value.liveDetectionEnabled) {
                    if (result.averageInferenceMs > SLOW_INFERENCE_THRESHOLD_MS) {
                        slowFrameStreak += 1
                    } else {
                        slowFrameStreak = 0
                    }
                    val shouldSuggestDisable = !slowHintDismissed &&
                        slowFrameStreak >= SLOW_STREAK_LIMIT &&
                        settingsState.value.liveDetectionEnabled

                    _uiState.update {
                        it.copy(
                            liveDetections = result.boxes,
                            liveInferenceMs = result.inferenceMs,
                            showSlowLiveHint = shouldSuggestDisable
                        )
                    }
                }
            } finally {
                lastLiveCompletedMs = SystemClock.elapsedRealtime()
                liveFrameInFlight.set(false)
            }
        }
    }

    fun analyzeAndSaveCameraCapture(
        context: Context,
        uprightBitmap: Bitmap,
        previewWidth: Int,
        previewHeight: Int
    ) {
        if (uprightBitmap.isRecycled) {
            cancelCapturePending("Unable to read captured frame.")
            return
        }
        captureInFlight.set(true)
        val appContext = context.applicationContext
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
                        runCatching { uprightBitmap.recycle() }
                    }
                    val scaled = ImageCropper.scaleDownMax(visible, maxDimension = 1280)
                    if (scaled !== visible) {
                        runCatching { visible.recycle() }
                    }
                    scaled
                }
                processFullSceneBitmap(
                    context = appContext,
                    sceneBitmap = sceneBitmap,
                    settings = currentSettings,
                    showSheet = currentSettings.showCapturedSheetAfterShutter
                )
            } catch (t: Throwable) {
                runCatching { if (!uprightBitmap.isRecycled) uprightBitmap.recycle() }
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        errorMessage = t.localizedMessage ?: "Unable to analyze captured scene."
                    )
                }
            } finally {
                captureInFlight.set(false)
            }
        }
    }

    fun analyzeAndSavePickedPhoto(context: Context, uri: Uri) {
        if (!captureInFlight.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val currentSettings = settingsState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, errorMessage = null) }
            try {
                val decoded = withContext(Dispatchers.IO) {
                    ImageCropper.decodeBitmapFromUri(appContext, uri, maxDimension = 1280)
                }
                if (decoded == null) {
                    _uiState.update {
                        it.copy(isAnalyzing = false, errorMessage = "Could not load selected photo.")
                    }
                    return@launch
                }
                processFullSceneBitmap(
                    context = appContext,
                    sceneBitmap = decoded,
                    settings = currentSettings,
                    showSheet = true
                )
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        errorMessage = t.localizedMessage ?: "Failed to analyze photo."
                    )
                }
            } finally {
                captureInFlight.set(false)
            }
        }
    }

    private suspend fun processFullSceneBitmap(
        context: Context,
        sceneBitmap: Bitmap,
        settings: UserSettings,
        showSheet: Boolean
    ) {
        try {
            val regions = OfflineObjectDetector.analyzeSceneObjects(
                context = context,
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

    override fun onCleared() {
        super.onCleared()
        OfflineObjectDetector.releaseLiveDetectorAsync()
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

    companion object {
        // ~8.7 FPS max target (5-10 FPS sweet spot), non-overlapping
        private const val MIN_LIVE_INTERVAL_MS = 115L
        private const val SLOW_INFERENCE_THRESHOLD_MS = 320f
        private const val SLOW_STREAK_LIMIT = 6
    }
}
