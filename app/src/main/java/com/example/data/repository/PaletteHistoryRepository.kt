package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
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

        val primaryRegion = regions.firstOrNull()
        val summaryLabel = primaryRegion?.label ?: "Captured Scene"
        val primarySwatches = primaryRegion?.swatches ?: emptyList()
        val dominantArgb = primaryRegion?.dominantArgb ?: 0xFF2B59FF.toInt()
        val colorFamily = primaryRegion?.colorFamily ?: "NEUTRAL"
        val secondary = regions.drop(1).map { it.label }.distinct().ifEmpty {
            primaryRegion?.secondaryLabels ?: emptyList()
        }
        val confidence = primaryRegion?.confidencePercent ?: 0

        val now = System.currentTimeMillis()
        val entity = CapturedPaletteEntity(
            objectLabel = summaryLabel,
            secondaryLabelsJson = json.encodeToString(secondary),
            confidencePercent = confidence,
            swatchesJson = json.encodeToString(primarySwatches),
            regionsJson = json.encodeToString(regions),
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
            val previousMasks = dao.getById(id)?.toDomain()
                ?.regions
                ?.mapNotNull { it.maskPath }
                ?.toSet()
                .orEmpty()
            val retainedMasks = regions.mapNotNull { it.maskPath }.toSet()
            (previousMasks - retainedMasks).forEach { stalePath ->
                runCatching { File(stalePath).delete() }
            }

            val primary = regions.firstOrNull()
            val summaryLabel = primary?.label ?: "Captured Scene"
            val primarySwatches = primary?.swatches ?: emptyList()
            val dominantArgb = primary?.dominantArgb ?: 0xFF2B59FF.toInt()
            val colorFamily = primary?.colorFamily ?: "NEUTRAL"
            val secondary = regions.drop(1).map { it.label }.distinct().ifEmpty {
                primary?.secondaryLabels ?: emptyList()
            }
            val confidence = primary?.confidencePercent ?: 0

            dao.updateRegions(
                id = id,
                objectLabel = summaryLabel,
                secondaryLabelsJson = json.encodeToString(secondary),
                confidencePercent = confidence,
                swatchesJson = json.encodeToString(primarySwatches),
                regionsJson = json.encodeToString(regions),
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
        val item = dao.getById(id)?.toDomain()
        val path = item?.imagePath ?: dao.getImagePathById(id)
        dao.deleteById(id)
        if (!path.isNullOrBlank()) {
            runCatching { File(path).delete() }
        }
        item?.regions?.forEach { region ->
            region.maskPath?.let { mPath -> runCatching { File(mPath).delete() } }
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        dao.deleteAll()
        val capturesDir = File(context.filesDir, "captures")
        if (capturesDir.exists()) {
            capturesDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
        val masksDir = File(context.filesDir, "masks")
        if (masksDir.exists()) {
            masksDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    suspend fun getCapturesStorageBytes(): Long = withContext(Dispatchers.IO) {
        val capturesBytes = File(context.filesDir, "captures").listFiles()?.sumOf { it.length() } ?: 0L
        val masksBytes = File(context.filesDir, "masks").listFiles()?.sumOf { it.length() } ?: 0L
        capturesBytes + masksBytes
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

        return CapturedPaletteItem(
            id = id,
            objectLabel = objectLabel,
            secondaryLabels = parsedSecondary,
            confidencePercent = confidencePercent,
            swatches = parsedSwatches,
            regions = parsedRegions,
            dominantArgb = dominantArgb,
            colorFamily = colorFamily,
            perceptualHash = perceptualHash,
            imagePath = imagePath,
            createdAtMillis = createdAtMillis
        )
    }
}
