package com.example.analysis

import android.graphics.Bitmap
import android.graphics.Rect
import com.example.data.model.DetectedRegionItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

data class LiveDetectionBox(
    val trackingId: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val label: String,
    val confidencePercent: Int,
    val dominantArgb: Int
)

internal object OfflineObjectDetector {

    fun detectLiveBoxes(
        engine: Yolo26LiteRtEngine,
        uprightBitmap: Bitmap,
        previewWidth: Int,
        previewHeight: Int,
        confidenceThreshold: Float = 0.35f,
        maxObjects: Int = 5
    ): List<LiveDetectionBox> {
        if (uprightBitmap.isRecycled || uprightBitmap.width < 4 || uprightBitmap.height < 4) {
            return emptyList()
        }
        val detected = engine.detect(uprightBitmap, confidenceThreshold, maxObjects)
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
            .mapIndexedNotNull { idx, detection ->
                val normL = ((detection.left * scale - offsetX) / targetW).coerceIn(0f, 1f)
                val normT = ((detection.top * scale - offsetY) / targetH).coerceIn(0f, 1f)
                val normR = ((detection.right * scale - offsetX) / targetW).coerceIn(0f, 1f)
                val normB = ((detection.bottom * scale - offsetY) / targetH).coerceIn(0f, 1f)
                if (normR - normL < 0.05f || normB - normT < 0.05f) {
                    return@mapIndexedNotNull null
                }

                val bounds = Rect(
                    detection.left.roundToInt().coerceIn(0, srcW - 1),
                    detection.top.roundToInt().coerceIn(0, srcH - 1),
                    detection.right.roundToInt().coerceIn(1, srcW),
                    detection.bottom.roundToInt().coerceIn(1, srcH)
                )
                if (bounds.width() < 2 || bounds.height() < 2) return@mapIndexedNotNull null
                val sampleColor = sampleRegionAverageColor(
                    uprightBitmap,
                    bounds,
                    bounds.centerX().coerceIn(0, srcW - 1),
                    bounds.centerY().coerceIn(0, srcH - 1)
                )

                LiveDetectionBox(
                    trackingId = detection.classId * 10 + idx,
                    left = normL,
                    top = normT,
                    right = normR,
                    bottom = normB,
                    label = detection.label,
                    confidencePercent = (detection.confidence * 100f).roundToInt(),
                    dominantArgb = sampleColor
                )
            }
    }

    suspend fun analyzeSceneObjects(
        engine: Yolo26LiteRtEngine,
        sceneBitmap: Bitmap,
        maxObjects: Int = 5,
        swatchCount: Int = 5,
        confidenceThreshold: Float = 0.45f
    ): List<DetectedRegionItem> {
        if (sceneBitmap.isRecycled || sceneBitmap.width < 4 || sceneBitmap.height < 4) {
            return emptyList()
        }
        val detections = withContext(Dispatchers.Default) {
            engine.segment(sceneBitmap, confidenceThreshold, maxObjects.coerceIn(1, 5))
        }

        if (detections.isEmpty()) {
            val fallback = analyzeRegionBox(
                sceneBitmap = sceneBitmap,
                regionId = UUID.randomUUID().toString().take(8),
                left = 0.14f,
                top = 0.16f,
                right = 0.86f,
                bottom = 0.84f,
                swatchCount = swatchCount,
                confidenceThreshold = confidenceThreshold,
                fallbackLabel = "Scene Subject"
            )
            return listOf(fallback)
        }

        val srcW = sceneBitmap.width.coerceAtLeast(1).toFloat()
        val srcH = sceneBitmap.height.coerceAtLeast(1).toFloat()
        val regions = mutableListOf<DetectedRegionItem>()
        for ((index, detection) in detections.withIndex()) {
            val mask = detection.mask ?: continue
            val left = (detection.left / srcW).coerceIn(0f, 1f)
            val top = (detection.top / srcH).coerceIn(0f, 1f)
            val right = (detection.right / srcW).coerceIn(0f, 1f)
            val bottom = (detection.bottom / srcH).coerceIn(0f, 1f)
            val swatches = CenterColorExtractor.extractPalette(sceneBitmap, swatchCount, mask)
            if (swatches.isEmpty()) continue
            val dominantArgb = swatches.first().argb
            regions += DetectedRegionItem(
                regionId = UUID.randomUUID().toString().take(8) + "_$index",
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                label = detection.label,
                confidencePercent = (detection.confidence * 100f).roundToInt(),
                swatches = swatches,
                dominantArgb = dominantArgb,
                colorFamily = ColorNamingEngine.classifyColorFamily(dominantArgb),
                segmentationMask = mask,
                segmentationMaskWidth = sceneBitmap.width,
                segmentationMaskHeight = sceneBitmap.height
            )
        }
        return regions
    }

    suspend fun attachSegmentationMasks(
        engine: Yolo26LiteRtEngine,
        sceneBitmap: Bitmap,
        regions: List<DetectedRegionItem>,
        confidenceThreshold: Float = 0.45f
    ): List<DetectedRegionItem> {
        if (sceneBitmap.isRecycled || regions.isEmpty()) return regions

        val detections = withContext(Dispatchers.Default) {
            engine.segment(sceneBitmap, confidenceThreshold, regions.size.coerceIn(1, 5))
                .filter { it.mask != null }
                .toMutableList()
        }
        if (detections.isEmpty()) return regions

        val sourceWidth = sceneBitmap.width.toFloat()
        val sourceHeight = sceneBitmap.height.toFloat()
        return regions.map { region ->
            val detection = detections.maxByOrNull { candidate ->
                val left = max(region.left, candidate.left / sourceWidth)
                val top = max(region.top, candidate.top / sourceHeight)
                val right = minOf(region.right, candidate.right / sourceWidth)
                val bottom = minOf(region.bottom, candidate.bottom / sourceHeight)
                val intersection = max(0f, right - left) * max(0f, bottom - top)
                val regionArea = (region.right - region.left) * (region.bottom - region.top)
                val candidateArea = (candidate.right - candidate.left) / sourceWidth *
                    ((candidate.bottom - candidate.top) / sourceHeight)
                intersection / (regionArea + candidateArea - intersection).coerceAtLeast(0.0001f)
            } ?: return@map region

            detections.remove(detection)
            region.copy(
                segmentationMask = detection.mask,
                segmentationMaskWidth = sceneBitmap.width,
                segmentationMaskHeight = sceneBitmap.height
            )
        }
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
