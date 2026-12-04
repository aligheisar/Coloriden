package com.example.ui.capture

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.analysis.CenterColorExtractor
import com.example.analysis.ColorNamingEngine
import com.example.analysis.ImageCropper
import com.example.analysis.OfflineObjectIdentifier
import com.example.data.model.CapturedPaletteItem
import com.example.data.model.ColorSwatchItem
import com.example.data.repository.PaletteHistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ReticleSize(
    val widthFraction: Float,
    val heightFraction: Float
) {
    COMPACT(0.48f, 0.30f),
    STANDARD(0.68f, 0.42f),
    WIDE(0.84f, 0.54f)
}

data class CaptureUiState(
    val reticleSize: ReticleSize = ReticleSize.STANDARD,
    val isFlashOn: Boolean = false,
    val liveSwatches: List<ColorSwatchItem> = emptyList(),
    val isAnalyzing: Boolean = false,
    val capturedResult: CapturedPaletteItem? = null,
    val errorMessage: String? = null
)

class CaptureViewModel(
    private val repository: PaletteHistoryRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CaptureUiState())
    val uiState: StateFlow<CaptureUiState> = _uiState.asStateFlow()

    @Volatile
    private var lastLiveSampleMs = 0L

    fun setReticleSize(size: ReticleSize) {
        _uiState.update { it.copy(reticleSize = size) }
    }

    fun toggleFlash() {
        _uiState.update { it.copy(isFlashOn = !it.isFlashOn) }
    }

    fun onLiveCenterFrame(
        uprightBitmap: Bitmap,
        previewWidth: Int,
        previewHeight: Int
    ) {
        val now = System.currentTimeMillis()
        if (now - lastLiveSampleMs < 240L || _uiState.value.isAnalyzing) {
            uprightBitmap.recycle()
            return
        }
        lastLiveSampleMs = now

        val reticle = _uiState.value.reticleSize
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val cropped = ImageCropper.cropCenterRectangleFromPreview(
                    source = uprightBitmap,
                    previewWidth = previewWidth,
                    previewHeight = previewHeight,
                    reticleWidthFraction = reticle.widthFraction,
                    reticleHeightFraction = reticle.heightFraction
                )
                val swatches = CenterColorExtractor.extractLiveSwatches(cropped)
                if (cropped !== uprightBitmap) cropped.recycle()
                uprightBitmap.recycle()
                _uiState.update { it.copy(liveSwatches = swatches) }
            } catch (_: Exception) {
                runCatching { uprightBitmap.recycle() }
            }
        }
    }

    fun analyzeAndSaveCameraCapture(
        uprightBitmap: Bitmap,
        previewWidth: Int,
        previewHeight: Int
    ) {
        if (_uiState.value.isAnalyzing) {
            uprightBitmap.recycle()
            return
        }
        val reticle = _uiState.value.reticleSize
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, errorMessage = null) }
            try {
                val cropped = withContext(Dispatchers.Default) {
                    ImageCropper.cropCenterRectangleFromPreview(
                        source = uprightBitmap,
                        previewWidth = previewWidth,
                        previewHeight = previewHeight,
                        reticleWidthFraction = reticle.widthFraction,
                        reticleHeightFraction = reticle.heightFraction
                    )
                }
                if (cropped !== uprightBitmap) {
                    uprightBitmap.recycle()
                }
                processCroppedBitmap(cropped)
            } catch (e: Exception) {
                runCatching { uprightBitmap.recycle() }
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        errorMessage = e.localizedMessage ?: "Unable to process captured frame."
                    )
                }
            }
        }
    }

    fun analyzeAndSavePickedPhoto(context: Context, uri: Uri) {
        if (_uiState.value.isAnalyzing) return
        val reticle = _uiState.value.reticleSize
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, errorMessage = null) }
            try {
                val decoded = withContext(Dispatchers.IO) {
                    ImageCropper.decodeBitmapFromUri(context.applicationContext, uri)
                }
                if (decoded == null) {
                    _uiState.update {
                        it.copy(isAnalyzing = false, errorMessage = "Could not load selected photo.")
                    }
                    return@launch
                }
                val cropped = withContext(Dispatchers.Default) {
                    ImageCropper.cropCenterNormalized(
                        source = decoded,
                        widthFraction = reticle.widthFraction,
                        heightFraction = reticle.heightFraction
                    )
                }
                if (cropped !== decoded) {
                    decoded.recycle()
                }
                processCroppedBitmap(cropped)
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

    private suspend fun processCroppedBitmap(cropped: Bitmap) {
        try {
            val identified = OfflineObjectIdentifier.identify(cropped)
            val swatches = CenterColorExtractor.extractPalette(cropped, maxColors = 5)
            val dominantArgb = swatches.firstOrNull()?.argb ?: 0xFF2B59FF.toInt()
            val family = ColorNamingEngine.classifyColorFamily(dominantArgb)

            val saved = repository.saveCapture(
                croppedBitmap = cropped,
                objectLabel = identified.primaryLabel,
                secondaryLabels = identified.secondaryLabels,
                confidencePercent = identified.confidencePercent,
                swatches = swatches,
                dominantArgb = dominantArgb,
                colorFamily = family
            )
            _uiState.update {
                it.copy(
                    isAnalyzing = false,
                    capturedResult = saved
                )
            }
        } finally {
            runCatching { cropped.recycle() }
        }
    }

    fun renameCapturedResult(id: Long, newLabel: String) {
        val trimmed = newLabel.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.updateLabel(id, trimmed)
            _uiState.update { state ->
                val current = state.capturedResult
                if (current != null && current.id == id) {
                    state.copy(capturedResult = current.copy(objectLabel = trimmed))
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
        _uiState.update { it.copy(capturedResult = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    class Factory(private val repository: PaletteHistoryRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CaptureViewModel(repository) as T
        }
    }
}
