package com.example.analysis

import android.graphics.Bitmap
import android.graphics.Rect
import com.example.data.model.DetectedRegionItem
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.DetectedObject
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.max

data class LiveDetectionBox(
    val trackingId: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val label: String,
    val dominantArgb: Int
)

object OfflineObjectDetector {

    private val streamDetector by lazy {
        val options = ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
            .enableMultipleObjects()
            .enableClassification()
            .build()
        ObjectDetection.getClient(options)
    }

    private val singleImageDetector by lazy {
        val options = ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
            .enableMultipleObjects()
            .enableClassification()
            .build()
        ObjectDetection.getClient(options)
    }

    suspend fun detectLiveBoxes(
        uprightBitmap: Bitmap,
        previewWidth: Int,
        previewHeight: Int,
        maxObjects: Int = 5
    ): List<LiveDetectionBox> {
        if (uprightBitmap.isRecycled || uprightBitmap.width < 4 || uprightBitmap.height < 4) {
            return emptyList()
        }
        val detected = runDetector(streamDetector, uprightBitmap)
        if (detected.isEmpty() || uprightBitmap.isRecycled) return emptyList()

        val srcW = uprightBitmap.width.coerceAtLeast(1)
        val srcH = uprightBitmap.height.coerceAtLeast(1)
        val usePreviewMapping = previewWidth > 0 && previewHeight > 0
        val scale = if (usePreviewMapping) {
            max(previewWidth.toFloat() / srcW, previewHeight.toFloat() / srcH)
        } else {
            1f
        }
        val offsetX = if (usePreviewMapping) (srcW * scale - previewWidth) / 2f else 0f
        val offsetY = if (usePreviewMapping) (srcH * scale - previewHeight) / 2f else 0f
        val targetW = if (usePreviewMapping) previewWidth.toFloat() else srcW.toFloat()
        val targetH = if (usePreviewMapping) previewHeight.toFloat() else srcH.toFloat()

        return detected
            .take(maxObjects.coerceIn(1, 5))
            .mapIndexedNotNull { idx, obj ->
                val b = obj.boundingBox
                val normL = ((b.left * scale - offsetX) / targetW).coerceIn(0f, 1f)
                val normT = ((b.top * scale - offsetY) / targetH).coerceIn(0f, 1f)
                val normR = ((b.right * scale - offsetX) / targetW).coerceIn(0f, 1f)
                val normB = ((b.bottom * scale - offsetY) / targetH).coerceIn(0f, 1f)
                if (normR - normL < 0.05f || normB - normT < 0.05f) {
                    return@mapIndexedNotNull null
                }

                val cx = b.centerX().coerceIn(0, srcW - 1)
                val cy = b.centerY().coerceIn(0, srcH - 1)
                val sampleColor = sampleRegionAverageColor(uprightBitmap, b, cx, cy)
                val rawLabel = obj.labels.firstOrNull()?.text?.takeIf { it.isNotBlank() }
                    ?: "Object ${idx + 1}"

                LiveDetectionBox(
                    trackingId = obj.trackingId ?: idx,
                    left = normL,
                    top = normT,
                    right = normR,
                    bottom = normB,
                    label = rawLabel,
                    dominantArgb = sampleColor
                )
            }
    }

    suspend fun analyzeSceneObjects(
        sceneBitmap: Bitmap,
        maxObjects: Int = 5,
        swatchCount: Int = 5,
        confidenceThreshold: Float = 0.45f
    ): List<DetectedRegionItem> = coroutineScope {
        if (sceneBitmap.isRecycled || sceneBitmap.width < 4 || sceneBitmap.height < 4) {
            return@coroutineScope emptyList()
        }
        val detected = runDetector(singleImageDetector, sceneBitmap)
        val srcW = sceneBitmap.width.coerceAtLeast(1).toFloat()
        val srcH = sceneBitmap.height.coerceAtLeast(1).toFloat()

        val rawRegions = detected
            .mapNotNull { obj ->
                val b = obj.boundingBox
                val l = (b.left / srcW).coerceIn(0f, 0.95f)
                val t = (b.top / srcH).coerceIn(0f, 0.95f)
                val r = (b.right / srcW).coerceIn(0.05f, 1f)
                val bot = (b.bottom / srcH).coerceIn(0.05f, 1f)
                if (r - l < 0.06f || bot - t < 0.06f) {
                    null
                } else {
                    val coarse = obj.labels.firstOrNull()?.text ?: "Object"
                    Triple(floatArrayOf(l, t, r, bot), coarse, (r - l) * (bot - t))
                }
            }
            .sortedByDescending { it.third }
            .take(maxObjects.coerceIn(1, 5))

        val finalBoxes = if (rawRegions.isEmpty()) {
            listOf(
                Triple(floatArrayOf(0.14f, 0.16f, 0.86f, 0.84f), "Scene Subject", 0.5f)
            )
        } else {
            rawRegions
        }

        finalBoxes.mapIndexed { index, (coords, coarseLabel, _) ->
            async {
                analyzeRegionBox(
                    sceneBitmap = sceneBitmap,
                    regionId = UUID.randomUUID().toString().take(8) + "_$index",
                    left = coords[0],
                    top = coords[1],
                    right = coords[2],
                    bottom = coords[3],
                    swatchCount = swatchCount,
                    confidenceThreshold = confidenceThreshold,
                    fallbackLabel = coarseLabel.ifBlank { "Object ${index + 1}" }
                )
            }
        }.awaitAll()
    }

    suspend fun analyzeRegionBox(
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
        val cropped = ImageCropper.cropNormalizedRect(sceneBitmap, left, top, right, bottom)
        return try {
            val identified = OfflineObjectIdentifier.identify(
                croppedBitmap = cropped,
                confidenceThreshold = confidenceThreshold,
                fallbackLabel = fallbackLabel
            )
            val swatches = CenterColorExtractor.extractPalette(cropped, maxColors = swatchCount)
            val dominantArgb = swatches.firstOrNull()?.argb ?: 0xFF2B59FF.toInt()
            val family = ColorNamingEngine.classifyColorFamily(dominantArgb)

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
                colorFamily = family
            )
        } finally {
            runCatching { cropped.recycle() }
        }
    }

    private suspend fun runDetector(
        detector: com.google.mlkit.vision.objects.ObjectDetector,
        bitmap: Bitmap
    ): List<DetectedObject> = suspendCancellableCoroutine { continuation ->
        val input = InputImage.fromBitmap(bitmap, 0)
        detector.process(input)
            .addOnSuccessListener { results ->
                if (continuation.isActive) continuation.resume(results)
            }
            .addOnFailureListener {
                if (continuation.isActive) continuation.resume(emptyList())
            }
    }

    private fun sampleRegionAverageColor(
        bitmap: Bitmap,
        rect: Rect,
        centerX: Int,
        centerY: Int
    ): Int {
        val w = bitmap.width
        val h = bitmap.height
        val points = listOf(
            centerX to centerY,
            (rect.left + rect.width() / 3).coerceIn(0, w - 1) to (rect.top + rect.height() / 3).coerceIn(0, h - 1),
            (rect.right - rect.width() / 3).coerceIn(0, w - 1) to (rect.bottom - rect.height() / 3).coerceIn(0, h - 1)
        )
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for ((px, py) in points) {
            val pixel = bitmap.getPixel(px, py)
            rSum += android.graphics.Color.red(pixel)
            gSum += android.graphics.Color.green(pixel)
            bSum += android.graphics.Color.blue(pixel)
        }
        val count = points.size.coerceAtLeast(1)
        return android.graphics.Color.rgb(
            rSum / count,
            gSum / count,
            bSum / count
        )
    }
}
