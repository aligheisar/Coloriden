package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.local.CapturedPaletteDao
import com.example.data.local.CapturedPaletteEntity
import com.example.data.model.CapturedPaletteItem
import com.example.data.model.ColorSwatchItem
import com.example.data.model.DetectedRegionItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.roundToInt

class PaletteHistoryRepository(
    private val context: Context,
    private val dao: CapturedPaletteDao
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun observeHistory(): Flow<List<CapturedPaletteItem>> =
        dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    fun observeItem(id: Long): Flow<CapturedPaletteItem?> =
        dao.observeById(id).map { it?.toDomain() }

    suspend fun saveSceneCapture(
        sceneBitmap: Bitmap,
        regions: List<DetectedRegionItem>,
        perceptualHash: Long
    ): CapturedPaletteItem = withContext(Dispatchers.IO) {
        val capturesDir = File(context.filesDir, "captures").apply { mkdirs() }
        val fileName = "scene_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg"
        val imageFile = File(capturesDir, fileName)
        FileOutputStream(imageFile).use { stream ->
            sceneBitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)
        }
        val savedRegions = regions.mapIndexed { index, region ->
            val masks = saveSegmentationMasks(
                capturesDir = capturesDir,
                sceneName = imageFile.nameWithoutExtension,
                index = index,
                region = region
            )
            region.copy(
                segmentationMaskPath = masks?.coloredPath ?: region.segmentationMaskPath,
                inverseSegmentationMaskPath = masks?.inversePath ?: region.inverseSegmentationMaskPath,
                segmentationEdgeMaskPath = masks?.edgePath ?: region.segmentationEdgeMaskPath,
                segmentationMask = null,
                segmentationMaskWidth = 0,
                segmentationMaskHeight = 0
            )
        }

        val primaryRegion = savedRegions.firstOrNull()
        val summaryLabel = primaryRegion?.label ?: "Captured Scene"
        val primarySwatches = primaryRegion?.swatches ?: emptyList()
        val dominantArgb = primaryRegion?.dominantArgb ?: 0xFF2B59FF.toInt()
        val colorFamily = primaryRegion?.colorFamily ?: "NEUTRAL"
        val secondary = savedRegions.drop(1).map { it.label }.distinct().ifEmpty {
            primaryRegion?.secondaryLabels ?: emptyList()
        }
        val confidence = primaryRegion?.confidencePercent ?: 0

        val now = System.currentTimeMillis()
        val entity = CapturedPaletteEntity(
            objectLabel = summaryLabel,
            secondaryLabelsJson = json.encodeToString(secondary),
            confidencePercent = confidence,
            swatchesJson = json.encodeToString(primarySwatches),
            regionsJson = json.encodeToString(savedRegions),
            dominantArgb = dominantArgb,
            colorFamily = colorFamily,
            perceptualHash = perceptualHash,
            imagePath = imageFile.absolutePath,
            createdAtMillis = now
        )
        val insertedId = dao.insert(entity)
        entity.copy(id = insertedId).toDomain()
    }

    suspend fun updateRegions(id: Long, regions: List<DetectedRegionItem>) =
        withContext(Dispatchers.IO) {
            val imageFile = dao.getImagePathById(id)?.let(::File)
            val savedRegions = regions.mapIndexed { index, region ->
                val masks = imageFile?.parentFile?.let { directory ->
                    saveSegmentationMasks(directory, imageFile.nameWithoutExtension, index, region)
                }
                region.copy(
                    segmentationMaskPath = masks?.coloredPath ?: region.segmentationMaskPath,
                    inverseSegmentationMaskPath = masks?.inversePath ?: region.inverseSegmentationMaskPath,
                    segmentationEdgeMaskPath = masks?.edgePath ?: region.segmentationEdgeMaskPath,
                    segmentationMask = null,
                    segmentationMaskWidth = 0,
                    segmentationMaskHeight = 0
                )
            }
            val primary = savedRegions.firstOrNull()
            val summaryLabel = primary?.label ?: "Captured Scene"
            val primarySwatches = primary?.swatches ?: emptyList()
            val dominantArgb = primary?.dominantArgb ?: 0xFF2B59FF.toInt()
            val colorFamily = primary?.colorFamily ?: "NEUTRAL"
            val secondary = savedRegions.drop(1).map { it.label }.distinct().ifEmpty {
                primary?.secondaryLabels ?: emptyList()
            }
            val confidence = primary?.confidencePercent ?: 0

            dao.updateRegions(
                id = id,
                objectLabel = summaryLabel,
                secondaryLabelsJson = json.encodeToString(secondary),
                confidencePercent = confidence,
                swatchesJson = json.encodeToString(primarySwatches),
                regionsJson = json.encodeToString(savedRegions),
                dominantArgb = dominantArgb,
                colorFamily = colorFamily
            )
        }

    suspend fun updateLabel(id: Long, newLabel: String) {
        val trimmed = newLabel.trim()
        if (trimmed.isNotEmpty()) {
            dao.updateLabel(id, trimmed)
        }
    }

    suspend fun deleteItem(id: Long) = withContext(Dispatchers.IO) {
        val path = dao.getImagePathById(id)
        dao.deleteById(id)
        if (!path.isNullOrBlank()) {
            val imageFile = File(path)
            runCatching { imageFile.delete() }
            val maskPrefix = "${imageFile.nameWithoutExtension}_mask_"
            imageFile.parentFile?.listFiles()
                ?.filter { it.name.startsWith(maskPrefix) && it.extension.equals("png", ignoreCase = true) }
                ?.forEach { runCatching { it.delete() } }
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        dao.deleteAll()
        val capturesDir = File(context.filesDir, "captures")
        if (capturesDir.exists()) {
            capturesDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    suspend fun getCapturesStorageBytes(): Long = withContext(Dispatchers.IO) {
        val capturesDir = File(context.filesDir, "captures")
        capturesDir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    private data class SavedSegmentationMasks(
        val coloredPath: String,
        val inversePath: String,
        val edgePath: String
    )

    private fun saveSegmentationMasks(
        capturesDir: File,
        sceneName: String,
        index: Int,
        region: DetectedRegionItem
    ): SavedSegmentationMasks? {
        val mask = region.segmentationMask ?: return null
        val sourceWidth = region.segmentationMaskWidth
        val sourceHeight = region.segmentationMaskHeight
        if (sourceWidth < 1 || sourceHeight < 1 || mask.size != sourceWidth * sourceHeight) return null

        val scale = minOf(1f, 1024f / maxOf(sourceWidth, sourceHeight))
        val width = (sourceWidth * scale).roundToInt().coerceAtLeast(1)
        val height = (sourceHeight * scale).roundToInt().coerceAtLeast(1)
        val palette = region.swatches.map { it.argb }.ifEmpty { listOf(region.dominantArgb) }
        val regionWidth = (region.right - region.left).coerceAtLeast(0.01f)
        val regionHeight = (region.bottom - region.top).coerceAtLeast(0.01f)
        val pixels = IntArray(width * height)
        val inversePixels = IntArray(width * height)
        val maskAlphas = FloatArray(width * height)
        for (y in 0 until height) {
            val sourceY = ((y + 0.5f) * sourceHeight / height - 0.5f)
                .coerceIn(0f, (sourceHeight - 1).toFloat())
            val sourceY0 = sourceY.toInt()
            val sourceY1 = (sourceY0 + 1).coerceAtMost(sourceHeight - 1)
            val fractionY = sourceY - sourceY0
            for (x in 0 until width) {
                val sourceX = ((x + 0.5f) * sourceWidth / width - 0.5f)
                    .coerceIn(0f, (sourceWidth - 1).toFloat())
                val sourceX0 = sourceX.toInt()
                val sourceX1 = (sourceX0 + 1).coerceAtMost(sourceWidth - 1)
                val fractionX = sourceX - sourceX0
                val topAlpha = mask[sourceY0 * sourceWidth + sourceX0].toInt() * (1f - fractionX) +
                    mask[sourceY0 * sourceWidth + sourceX1].toInt() * fractionX
                val bottomAlpha = mask[sourceY1 * sourceWidth + sourceX0].toInt() * (1f - fractionX) +
                    mask[sourceY1 * sourceWidth + sourceX1].toInt() * fractionX
                val maskAlpha = topAlpha * (1f - fractionY) + bottomAlpha * fractionY
                maskAlphas[y * width + x] = maskAlpha.coerceIn(0f, 1f)
                inversePixels[y * width + x] = Color.argb(
                    (255f * (1f - maskAlpha)).roundToInt().coerceIn(0, 255),
                    0,
                    0,
                    0
                )
                if (maskAlpha > 0f) {
                    val regionX = ((sourceX / sourceWidth - region.left) / regionWidth).coerceIn(0f, 1f)
                    val regionY = ((sourceY / sourceHeight - region.top) / regionHeight).coerceIn(0f, 1f)
                    val cloud = smoothValueNoise(regionX, regionY, 3, index * 17 + 5) * 0.72f +
                        smoothValueNoise(regionX, regionY, 6, index * 31 + 11) * 0.28f
                    val palettePosition = cloud * (palette.size - 1)
                    val firstColorIndex = palettePosition.toInt()
                    val firstColor = liftCloudColor(palette[firstColorIndex])
                    val secondColor = liftCloudColor(palette[(firstColorIndex + 1).coerceAtMost(palette.lastIndex)])
                    val fraction = palettePosition - firstColorIndex
                    pixels[y * width + x] = Color.argb(
                        (232f * maskAlpha).roundToInt().coerceIn(1, 232),
                        (Color.red(firstColor) * (1f - fraction) + Color.red(secondColor) * fraction).roundToInt(),
                        (Color.green(firstColor) * (1f - fraction) + Color.green(secondColor) * fraction).roundToInt(),
                        (Color.blue(firstColor) * (1f - fraction) + Color.blue(secondColor) * fraction).roundToInt()
                    )
                }
            }
        }

        val edgePixels = IntArray(width * height)
        val edgeRadius = 4
        for (y in 0 until height) {
            for (x in 0 until width) {
                var minimum = 1f
                var maximum = 0f
                for (sampleY in (y - edgeRadius).coerceAtLeast(0)..(y + edgeRadius).coerceAtMost(height - 1)) {
                    for (sampleX in (x - edgeRadius).coerceAtLeast(0)..(x + edgeRadius).coerceAtMost(width - 1)) {
                        val alpha = maskAlphas[sampleY * width + sampleX]
                        minimum = minOf(minimum, alpha)
                        maximum = maxOf(maximum, alpha)
                    }
                }
                val edgeAlpha = ((maximum - minimum) * 0.88f * 255f).roundToInt().coerceIn(0, 255)
                edgePixels[y * width + x] = Color.argb(edgeAlpha, 255, 255, 255)
            }
        }

        val maskFile = File(capturesDir, "${sceneName}_mask_v5_$index.png")
        val inverseMaskFile = File(capturesDir, "${sceneName}_inverse_mask_v5_$index.png")
        val edgeMaskFile = File(capturesDir, "${sceneName}_edge_mask_v5_$index.png")
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val inverseBitmap = Bitmap.createBitmap(inversePixels, width, height, Bitmap.Config.ARGB_8888)
        val edgeBitmap = Bitmap.createBitmap(edgePixels, width, height, Bitmap.Config.ARGB_8888)
        return try {
            FileOutputStream(maskFile).use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
            FileOutputStream(inverseMaskFile).use { stream ->
                check(inverseBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
            FileOutputStream(edgeMaskFile).use { stream ->
                check(edgeBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
            SavedSegmentationMasks(maskFile.absolutePath, inverseMaskFile.absolutePath, edgeMaskFile.absolutePath)
        } catch (_: Exception) {
            runCatching { maskFile.delete() }
            runCatching { inverseMaskFile.delete() }
            runCatching { edgeMaskFile.delete() }
            null
        } finally {
            bitmap.recycle()
            inverseBitmap.recycle()
            edgeBitmap.recycle()
        }
    }

    private fun smoothValueNoise(x: Float, y: Float, gridSize: Int, seed: Int): Float {
        val gridX = x * gridSize
        val gridY = y * gridSize
        val x0 = gridX.toInt()
        val y0 = gridY.toInt()
        val x1 = x0 + 1
        val y1 = y0 + 1
        val fractionX = gridX - x0
        val fractionY = gridY - y0
        val smoothX = fractionX * fractionX * (3f - 2f * fractionX)
        val smoothY = fractionY * fractionY * (3f - 2f * fractionY)

        fun lattice(ix: Int, iy: Int): Float {
            var value = ix * 374761393 + iy * 668265263 + seed * 1442695041
            value = (value xor (value ushr 13)) * 1274126177
            value = value xor (value ushr 16)
            return (value ushr 1) / Int.MAX_VALUE.toFloat()
        }

        val top = lattice(x0, y0) * (1f - smoothX) + lattice(x1, y0) * smoothX
        val bottom = lattice(x0, y1) * (1f - smoothX) + lattice(x1, y1) * smoothX
        return top * (1f - smoothY) + bottom * smoothY
    }

    private fun liftCloudColor(argb: Int): Int {
        val luminance = Color.red(argb) * 0.2126f +
            Color.green(argb) * 0.7152f +
            Color.blue(argb) * 0.0722f
        val blend = ((118f - luminance) / (255f - luminance).coerceAtLeast(1f))
            .coerceIn(0.28f, 0.5f)
        return Color.rgb(
            (Color.red(argb) + (255 - Color.red(argb)) * blend).roundToInt(),
            (Color.green(argb) + (255 - Color.green(argb)) * blend).roundToInt(),
            (Color.blue(argb) + (255 - Color.blue(argb)) * blend).roundToInt()
        )
    }

    private fun CapturedPaletteEntity.toDomain(): CapturedPaletteItem {
        val parsedSwatches = runCatching {
            json.decodeFromString<List<ColorSwatchItem>>(swatchesJson)
        }.getOrDefault(emptyList())

        val parsedSecondary = runCatching {
            json.decodeFromString<List<String>>(secondaryLabelsJson)
        }.getOrDefault(emptyList())

        val parsedRegions = runCatching {
            json.decodeFromString<List<DetectedRegionItem>>(regionsJson)
        }.getOrDefault(emptyList()).ifEmpty {
            // Backward compatibility for v1 captures without region rectangles
            listOf(
                DetectedRegionItem(
                    regionId = "legacy_$id",
                    left = 0.08f,
                    top = 0.08f,
                    right = 0.92f,
                    bottom = 0.92f,
                    label = objectLabel,
                    secondaryLabels = parsedSecondary,
                    confidencePercent = confidencePercent,
                    swatches = parsedSwatches,
                    dominantArgb = dominantArgb,
                    colorFamily = colorFamily
                )
            )
        }
        val capturesDir = File(context.filesDir, "captures")
        val normalizedRegions = parsedRegions.map { region ->
            region.copy(
                segmentationMaskPath = normalizeRestoredFilePath(
                    region.segmentationMaskPath,
                    capturesDir
                ),
                inverseSegmentationMaskPath = normalizeRestoredFilePath(
                    region.inverseSegmentationMaskPath,
                    capturesDir
                ),
                segmentationEdgeMaskPath = normalizeRestoredFilePath(
                    region.segmentationEdgeMaskPath,
                    capturesDir
                )
            )
        }

        return CapturedPaletteItem(
            id = id,
            objectLabel = objectLabel,
            secondaryLabels = parsedSecondary,
            confidencePercent = confidencePercent,
            swatches = parsedSwatches,
            regions = normalizedRegions,
            dominantArgb = dominantArgb,
            colorFamily = colorFamily,
            perceptualHash = perceptualHash,
            imagePath = normalizeRestoredFilePath(imagePath, capturesDir) ?: imagePath,
            createdAtMillis = createdAtMillis
        )
    }

    private fun normalizeRestoredFilePath(path: String?, capturesDir: File): String? {
        if (path.isNullOrBlank()) return null
        val fileName = File(path).name
        if (fileName.isBlank()) return path
        val normalized = File(capturesDir, fileName)
        return normalized.absolutePath
    }
}
