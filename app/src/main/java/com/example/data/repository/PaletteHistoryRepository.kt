package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import com.example.data.local.CapturedPaletteDao
import com.example.data.local.CapturedPaletteEntity
import com.example.data.model.CapturedPaletteItem
import com.example.data.model.ColorSwatchItem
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

    suspend fun saveCapture(
        croppedBitmap: Bitmap,
        objectLabel: String,
        secondaryLabels: List<String>,
        confidencePercent: Int,
        swatches: List<ColorSwatchItem>,
        dominantArgb: Int,
        colorFamily: String
    ): CapturedPaletteItem = withContext(Dispatchers.IO) {
        val capturesDir = File(context.filesDir, "captures").apply { mkdirs() }
        val fileName = "capture_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg"
        val imageFile = File(capturesDir, fileName)
        FileOutputStream(imageFile).use { stream ->
            croppedBitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)
        }

        val now = System.currentTimeMillis()
        val entity = CapturedPaletteEntity(
            objectLabel = objectLabel,
            secondaryLabelsJson = json.encodeToString(secondaryLabels),
            confidencePercent = confidencePercent,
            swatchesJson = json.encodeToString(swatches),
            dominantArgb = dominantArgb,
            colorFamily = colorFamily,
            imagePath = imageFile.absolutePath,
            createdAtMillis = now
        )
        val insertedId = dao.insert(entity)
        entity.copy(id = insertedId).toDomain()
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
            runCatching { File(path).delete() }
        }
    }

    private fun CapturedPaletteEntity.toDomain(): CapturedPaletteItem {
        val parsedSwatches = runCatching {
            json.decodeFromString<List<ColorSwatchItem>>(swatchesJson)
        }.getOrDefault(emptyList())

        val parsedSecondary = runCatching {
            json.decodeFromString<List<String>>(secondaryLabelsJson)
        }.getOrDefault(emptyList())

        return CapturedPaletteItem(
            id = id,
            objectLabel = objectLabel,
            secondaryLabels = parsedSecondary,
            confidencePercent = confidencePercent,
            swatches = parsedSwatches,
            dominantArgb = dominantArgb,
            colorFamily = colorFamily,
            imagePath = imagePath,
            createdAtMillis = createdAtMillis
        )
    }
}
