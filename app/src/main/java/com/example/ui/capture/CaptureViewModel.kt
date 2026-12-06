package com.example.ui.capture

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.analysis.ImageCropper
import com.example.analysis.LiveDetectionBox
import com.example.analysis.LiveDetectionTracker
import com.example.analysis.OfflineObjectDetector
import com.example.analysis.PerceptualSimilarityEngine
import com.example.analysis.Yolo26LiteRtEngine
import com.example.data.model.CapturedPaletteItem
import com.example.data.preferences.SettingsRepository
import com.example.data.preferences.UserSettings
import com.example.data.repository.PaletteHistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

private const val LIVE_DETECTION_STALE_MS = 1400L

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
    settingsRepository: SettingsRepository,
    appContext: Context
) : ViewModel() {

    private val yoloEngine = Yolo26LiteRtEngine(appContext)
    private val liveDetectionTracker = LiveDetectionTracker()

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
    private var lastValidLiveResultMs = 0L

    init {
        viewModelScope.launch {
            settingsState.collect { settings ->
                if (!settings.liveDetectionEnabled) {
                    _uiState.update { it.copy(liveDetections = emptyList()) }
                }
            }
        }
    }

    fun toggleFlash() {
        _uiState.update { it.copy(isFlashOn = !it.isFlashOn) }
    }

    fun selectResultRegion(index: Int) {
        _uiState.update { it.copy(selectedRegionIndex = index) }
    }

    fun canAcceptLiveFrame(): Boolean {
        if (!settingsState.value.liveDetectionEnabled) return false

        val now = SystemClock.elapsedRealtime()
        if (_uiState.value.liveDetections.isNotEmpty() &&
            now - lastValidLiveResultMs > LIVE_DETECTION_STALE_MS
        ) {
            _uiState.update { state ->
                if (state.liveDetections.isNotEmpty() &&
                    now - lastValidLiveResultMs > LIVE_DETECTION_STALE_MS
                ) {
                    state.copy(liveDetections = emptyList())
                } else {
                    state
                }
            }
        }
        if (captureInFlight.get() || _uiState.value.isAnalyzing) return false
        if (_uiState.value.capturedResult != null) return false
        if (liveFrameInFlight.get()) return false
        val frameIntervalMs = 1000L / settingsState.value.liveDetectionFps
        return now - lastLiveCompletedMs >= frameIntervalMs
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

    fun onLiveSceneFrame(
        uprightBitmap: Bitmap,
        previewWidth: Int,
        previewHeight: Int
    ) {
        if (uprightBitmap.isRecycled || !canAcceptLiveFrame() || !liveFrameInFlight.compareAndSet(false, true)) {
            runCatching { if (!uprightBitmap.isRecycled) uprightBitmap.recycle() }
            return
        }
        val maxObjects = settingsState.value.maxObjects

        viewModelScope.launch(Dispatchers.Default) {
            var workingBitmap: Bitmap? = null
            try {
                if (uprightBitmap.isRecycled) return@launch
                val scaled = ImageCropper.scaleDownMax(uprightBitmap, maxDimension = 480)
                if (scaled !== uprightBitmap) {
                    runCatching { uprightBitmap.recycle() }
                }
                workingBitmap = scaled

                val boxes = OfflineObjectDetector.detectLiveBoxes(
                    engine = yoloEngine,
                    uprightBitmap = scaled,
                    previewWidth = previewWidth,
                    previewHeight = previewHeight,
                    confidenceThreshold = settingsState.value.sensitivity.confidenceThreshold,
                    maxObjects = maxObjects
                )
                if (boxes.isNotEmpty() && settingsState.value.liveDetectionEnabled) {
                    val now = SystemClock.elapsedRealtime()
                    lastValidLiveResultMs = now
                    val trackedBoxes = liveDetectionTracker.update(boxes, now)
                    _uiState.update { state ->
                        if (settingsState.value.liveDetectionEnabled) {
                            state.copy(liveDetections = trackedBoxes)
                        } else {
                            state
                        }
                    }
                }
            } catch (_: Throwable) {
                // Ignore transient live detection failures
            } finally {
                lastLiveCompletedMs = SystemClock.elapsedRealtime()
                liveFrameInFlight.set(false)
                runCatching { if (workingBitmap?.isRecycled == false) workingBitmap?.recycle() }
                runCatching { if (!uprightBitmap.isRecycled) uprightBitmap.recycle() }
            }
        }
    }

    fun analyzeAndSaveCameraCapture(
        uprightBitmap: Bitmap,
        previewWidth: Int,
        previewHeight: Int
    ) {
        if (uprightBitmap.isRecycled) {
            cancelCapturePending("Unable to read captured frame.")
            return
        }
        captureInFlight.set(true)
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
        sceneBitmap: Bitmap,
        settings: UserSettings,
        showSheet: Boolean
    ) {
        try {
            val regions = OfflineObjectDetector.analyzeSceneObjects(
                engine = yoloEngine,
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

    fun reportCameraError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    override fun onCleared() {
        yoloEngine.close()
        super.onCleared()
    }

    class Factory(
        private val repository: PaletteHistoryRepository,
        private val settingsRepository: SettingsRepository,
        private val appContext: Context
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CaptureViewModel(repository, settingsRepository, appContext) as T
        }
    }
}
