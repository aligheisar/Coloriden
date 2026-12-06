package com.example.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.util.Log
import androidx.camera.core.ImageProxy
import com.example.data.model.DetectedRegionItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

private const val TAG = "OfflineObjectDetector"

data class LiveDetectionBox(
    val trackingId: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val label: String,
    val confidence: Float = 0f,
    val dominantArgb: Int
)

data class LiveDetectionFrameResult(
    val boxes: List<LiveDetectionBox>,
    val inferenceMs: Long,
    val averageInferenceMs: Float
)

/**
 * Coordinates offline object detection and post-capture segmentation:
 * - Live camera stream: EfficientDet-Lite0 INT8 (320x320 aspect-ratio-preserving letterbox) + LiveObjectTracker
 * - Post-capture: EfficientDet-Lite0 INT8 detection + MediaPipe MagicTouch segmentation per object + mask-aware palette extraction
 */
object OfflineObjectDetector {

    private val liveExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ColorIden-LiveDet").apply { isDaemon = true }
    }
    private val liveDispatcher: CoroutineDispatcher = liveExecutor.asCoroutineDispatcher()

    private val captureExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ColorIden-PostCap").apply { isDaemon = true }
    }
    private val captureDispatcher: CoroutineDispatcher = captureExecutor.asCoroutineDispatcher()

    private var liveDetector: EfficientDetLite0Detector? = null
    private var liveDetectorInitFailed = false

    private var captureDetector: EfficientDetLite0Detector? = null
    private var captureDetectorInitFailed = false

    private var postCaptureSegmenter: PostCaptureSegmenter? = null
    private var segmenterInitFailed = false

    private val liveTracker = LiveObjectTracker()
    private val liveRgbBuffer = ByteArray(LetterboxPreprocessor.MODEL_INPUT_SIZE * LetterboxPreprocessor.MODEL_INPUT_SIZE * 3)
    private val captureRgbBuffer = ByteArray(LetterboxPreprocessor.MODEL_INPUT_SIZE * LetterboxPreprocessor.MODEL_INPUT_SIZE * 3)

    private val liveProcessingLock = AtomicBoolean(false)

    fun resetLiveTracking() {
        liveTracker.reset()
    }

    /**
     * Releases the live EfficientDet-Lite0 model & buffers on the dedicated live executor thread
     * when the user disables live detection or leaves the Capture screen.
     */
    fun releaseLiveDetectorAsync() {
        liveTracker.reset()
        liveExecutor.execute {
            runCatching { liveDetector?.close() }
            liveDetector = null
        }
    }

    fun releaseAll() {
        liveTracker.reset()
        liveExecutor.execute {
            runCatching { liveDetector?.close() }
            liveDetector = null
        }
        captureExecutor.execute {
            runCatching { captureDetector?.close() }
            captureDetector = null
            runCatching { postCaptureSegmenter?.close() }
            postCaptureSegmenter = null
        }
    }

    /**
     * Step 1 (runs on CameraX analysisExecutor): acquires non-overlapping lock and extracts a 320x320
     * letterboxed RGB ByteArray directly from ImageProxy planes without allocating Bitmaps.
     * Caller MUST close ImageProxy immediately after this returns!
     */
    fun tryAcquireAndPrepareLiveFrame(imageProxy: ImageProxy): LetterboxTransform? {
        if (!liveProcessingLock.compareAndSet(false, true)) {
            return null
        }
        return try {
            LetterboxPreprocessor.fillLetterboxedRgbFromImageProxy(
                imageProxy = imageProxy,
                outRgbBytes = liveRgbBuffer,
                targetSize = LetterboxPreprocessor.MODEL_INPUT_SIZE
            )
        } catch (t: Throwable) {
            liveProcessingLock.set(false)
            Log.w(TAG, "Failed to prepare live frame: ${t.message}")
            null
        }
    }

    /**
     * Step 2 (runs asynchronously on single-thread liveDispatcher): executes EfficientDet-Lite0 INT8,
     * maps detections back to preview coordinates, updates temporal LiveObjectTracker, and releases lock.
     */
    suspend fun runPreparedLiveInference(
        context: Context,
        transform: LetterboxTransform,
        previewWidth: Int,
        previewHeight: Int,
        maxObjects: Int,
        scoreThreshold: Float,
        isFrontCamera: Boolean = false
    ): LiveDetectionFrameResult? {
        return try {
            withContext(liveDispatcher) {
                val detector = getOrCreateLiveDetector(context)
                if (detector == null) {
                    return@withContext LiveDetectionFrameResult(emptyList(), 0L, 0f)
                }
                val rawDetections = detector.detectFromLetterboxedRgb(
                    rgbBytes = liveRgbBuffer,
                    transform = transform,
                    scoreThreshold = scoreThreshold,
                    maxResults = maxObjects
                )
                val mapped = rawDetections.mapNotNull { det ->
                    val previewRect = LetterboxPreprocessor.mapFrameToPreviewNorm(
                        frameRect = RectF(det.left, det.top, det.right, det.bottom),
                        srcWidth = transform.sourceWidth,
                        srcHeight = transform.sourceHeight,
                        previewWidth = previewWidth,
                        previewHeight = previewHeight,
                        isFrontCamera = isFrontCamera
                    )
                    if (previewRect.width() < 0.04f || previewRect.height() < 0.04f) {
                        null
                    } else {
                        RawLiveDetection(
                            left = previewRect.left,
                            top = previewRect.top,
                            right = previewRect.right,
                            bottom = previewRect.bottom,
                            label = det.label,
                            confidence = det.confidence,
                            dominantArgb = det.dominantArgb
                        )
                    }
                }
                val tracked = liveTracker.update(
                    detections = mapped,
                    maxObjects = maxObjects
                )
                LiveDetectionFrameResult(
                    boxes = tracked,
                    inferenceMs = detector.lastInferenceMs,
                    averageInferenceMs = detector.averageInferenceMs
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Live inference failed: ${t.message}")
            null
        } finally {
            liveProcessingLock.set(false)
        }
    }

    /**
     * Post-capture object detection + individual per-object segmentation + mask-aware palette extraction.
     * Runs entirely on [captureDispatcher] (single background thread) after the user captures or picks a photo.
     */
    suspend fun analyzeSceneObjects(
        context: Context,
        sceneBitmap: Bitmap,
        maxObjects: Int = 5,
        swatchCount: Int = 5,
        confidenceThreshold: Float = 0.45f
    ): List<DetectedRegionItem> {
        if (sceneBitmap.isRecycled || sceneBitmap.width < 4 || sceneBitmap.height < 4) {
            return emptyList()
        }

        val detections = withContext(captureDispatcher) {
            runCatching {
                val detector = getOrCreateCaptureDetector(context)
                if (detector == null) {
                    emptyList()
                } else {
                    val transform = LetterboxPreprocessor.letterboxBitmapToRgbBytes(
                        bitmap = sceneBitmap,
                        outRgbBytes = captureRgbBuffer,
                        targetSize = LetterboxPreprocessor.MODEL_INPUT_SIZE
                    )
                    detector.detectFromLetterboxedRgb(
                        rgbBytes = captureRgbBuffer,
                        transform = transform,
                        scoreThreshold = confidenceThreshold.coerceIn(0.28f, 0.72f),
                        maxResults = maxObjects.coerceIn(1, 5)
                    )
                }
            }.onFailure { err ->
                Log.e(TAG, "Post-capture EfficientDet-Lite0 detection failed, falling back to scene subject", err)
            }.getOrDefault(emptyList())
        }

        val initialRegions = if (detections.isEmpty()) {
            listOf(
                DetectedRegionItem(
                    regionId = UUID.randomUUID().toString().take(8) + "_0",
                    left = 0.14f,
                    top = 0.16f,
                    right = 0.86f,
                    bottom = 0.84f,
                    label = "Scene Subject",
                    confidencePercent = 0
                )
            )
        } else {
            detections.mapIndexed { index, det ->
                DetectedRegionItem(
                    regionId = UUID.randomUUID().toString().take(8) + "_$index",
                    left = det.left.coerceIn(0f, 0.94f),
                    top = det.top.coerceIn(0f, 0.94f),
                    right = det.right.coerceIn(0.06f, 1f),
                    bottom = det.bottom.coerceIn(0.06f, 1f),
                    label = det.label,
                    confidencePercent = (det.confidence * 100f).roundToInt().coerceIn(0, 100),
                    dominantArgb = det.dominantArgb
                )
            }
        }

        // Post-capture per-object segmentation via MediaPipe MagicTouch (Apache 2.0)
        val masksByRegionId = withContext(captureDispatcher) {
            runCatching {
                getOrCreateSegmenter(context)?.segmentRegions(
                    context = context,
                    sceneBitmap = sceneBitmap,
                    regions = initialRegions
                )
            }.getOrNull().orEmpty()
        }

        return initialRegions.map { region ->
            val maskResult = masksByRegionId[region.regionId]
            val cropped = ImageCropper.cropNormalizedRect(
                sceneBitmap,
                region.left,
                region.top,
                region.right,
                region.bottom
            )
            try {
                // Enrich label via ML Kit ImageLabeler when EfficientDet fell back to generic "Scene Subject"
                val identified = if (region.confidencePercent == 0) {
                    OfflineObjectIdentifier.identify(
                        croppedBitmap = cropped,
                        confidenceThreshold = confidenceThreshold,
                        fallbackLabel = region.label
                    )
                } else {
                    val tags = runCatching {
                        OfflineObjectIdentifier.identify(
                            croppedBitmap = cropped,
                            confidenceThreshold = confidenceThreshold,
                            fallbackLabel = region.label
                        ).secondaryLabels.filter { !it.equals(region.label, ignoreCase = true) }
                    }.getOrDefault(emptyList())
                    IdentifiedObjectResult(
                        primaryLabel = region.label,
                        confidencePercent = region.confidencePercent,
                        secondaryLabels = tags
                    )
                }

                val swatches = CenterColorExtractor.extractPaletteFromMask(
                    bitmap = cropped,
                    alphaMask = maskResult?.alphaMask,
                    maskGridSize = maskResult?.gridSize ?: 0,
                    maxColors = swatchCount
                )
                val dominantArgb = swatches.firstOrNull()?.argb ?: region.dominantArgb
                val family = ColorNamingEngine.classifyColorFamily(dominantArgb)
                val maskPath = if (maskResult != null) {
                    PostCaptureSegmenter.saveMaskPng(
                        context = context.applicationContext,
                        regionId = region.regionId,
                        maskResult = maskResult,
                        accentArgb = dominantArgb
                    )
                } else {
                    null
                }

                region.copy(
                    label = identified.primaryLabel,
                    secondaryLabels = identified.secondaryLabels,
                    confidencePercent = identified.confidencePercent,
                    swatches = swatches,
                    dominantArgb = dominantArgb,
                    colorFamily = family,
                    maskPath = maskPath
                )
            } finally {
                runCatching { cropped.recycle() }
            }
        }
    }

    suspend fun analyzeRegionBox(
        context: Context? = null,
        sceneBitmap: Bitmap,
        regionId: String,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        swatchCount: Int = 5,
        confidenceThreshold: Float = 0.45f,
        fallbackLabel: String = "Selected Object"
    ): DetectedRegionItem {
        val maskResult = if (context != null) {
            withContext(captureDispatcher) {
                runCatching {
                    getOrCreateSegmenter(context)?.segmentSingleRegion(
                        sceneBitmap = sceneBitmap,
                        left = left,
                        top = top,
                        right = right,
                        bottom = bottom
                    )
                }.getOrNull()
            }
        } else {
            null
        }

        val cropped = ImageCropper.cropNormalizedRect(sceneBitmap, left, top, right, bottom)
        return try {
            val identified = OfflineObjectIdentifier.identify(
                croppedBitmap = cropped,
                confidenceThreshold = confidenceThreshold,
                fallbackLabel = fallbackLabel
            )
            val swatches = CenterColorExtractor.extractPaletteFromMask(
                bitmap = cropped,
                alphaMask = maskResult?.alphaMask,
                maskGridSize = maskResult?.gridSize ?: 0,
                maxColors = swatchCount
            )
            val dominantArgb = swatches.firstOrNull()?.argb ?: 0xFF2B59FF.toInt()
            val family = ColorNamingEngine.classifyColorFamily(dominantArgb)
            val maskPath = if (context != null && maskResult != null) {
                PostCaptureSegmenter.saveMaskPng(
                    context = context.applicationContext,
                    regionId = regionId,
                    maskResult = maskResult,
                    accentArgb = dominantArgb
                )
            } else {
                null
            }

            DetectedRegionItem(
                regionId = regionId,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                label = identified.primaryLabel,
                secondaryLabels = identified.secondaryLabels,
                confidencePercent = identified.confidencePercent,
                swatches = swatches,
                dominantArgb = dominantArgb,
                colorFamily = family,
                maskPath = maskPath
            )
        } finally {
            runCatching { cropped.recycle() }
        }
    }

    private fun getOrCreateLiveDetector(context: Context): EfficientDetLite0Detector? {
        liveDetector?.let { return it }
        if (liveDetectorInitFailed) return null
        return try {
            EfficientDetLite0Detector.create(context, evaluateGpu = false).also {
                liveDetector = it
            }
        } catch (t: Throwable) {
            liveDetectorInitFailed = true
            Log.e(TAG, "Unable to initialize live EfficientDet-Lite0 detector", t)
            null
        }
    }

    private fun getOrCreateCaptureDetector(context: Context): EfficientDetLite0Detector? {
        captureDetector?.let { return it }
        if (captureDetectorInitFailed) return null
        return try {
            EfficientDetLite0Detector.create(context, evaluateGpu = false).also {
                captureDetector = it
            }
        } catch (t: Throwable) {
            captureDetectorInitFailed = true
            Log.e(TAG, "Unable to initialize capture EfficientDet-Lite0 detector", t)
            null
        }
    }

    private fun getOrCreateSegmenter(context: Context): PostCaptureSegmenter? {
        postCaptureSegmenter?.let { return it }
        if (segmenterInitFailed) return null
        return try {
            PostCaptureSegmenter.create(context).also {
                postCaptureSegmenter = it
            }
        } catch (t: Throwable) {
            segmenterInitFailed = true
            Log.e(TAG, "Unable to initialize post-capture MagicTouch segmenter", t)
            null
        }
    }
}
