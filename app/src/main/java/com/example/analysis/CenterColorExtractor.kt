package com.example.analysis

import android.graphics.Bitmap
import androidx.palette.graphics.Palette
import com.example.data.model.ColorSwatchItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

object CenterColorExtractor {

    private data class CandidateSwatch(
        val argb: Int,
        val role: String,
        val population: Int
    )

    suspend fun extractPaletteFromMask(
        bitmap: Bitmap,
        alphaMask: ByteArray?,
        maskGridSize: Int,
        maxColors: Int = 5
    ): List<ColorSwatchItem> = withContext(Dispatchers.Default) {
        if (alphaMask == null || maskGridSize <= 0 || alphaMask.size < maskGridSize * maskGridSize) {
            return@withContext extractPalette(bitmap, maxColors)
        }
        val fgBitmap = buildForegroundOnlyBitmap(bitmap, alphaMask, maskGridSize)
        if (fgBitmap == null) {
            return@withContext extractPalette(bitmap, maxColors)
        }
        try {
            extractPalette(fgBitmap, maxColors)
        } finally {
            runCatching { if (fgBitmap !== bitmap && !fgBitmap.isRecycled) fgBitmap.recycle() }
        }
    }

    private fun buildForegroundOnlyBitmap(
        source: Bitmap,
        alphaMask: ByteArray,
        grid: Int
    ): Bitmap? {
        if (source.isRecycled || source.width < 4 || source.height < 4) return null
        val sampleSide = 96
        val scaled = Bitmap.createScaledBitmap(source, sampleSide, sampleSide, true)
        return try {
            val srcPixels = IntArray(sampleSide * sampleSide)
            scaled.getPixels(srcPixels, 0, sampleSide, 0, 0, sampleSide, sampleSide)

            val fgPixels = IntArray(sampleSide * sampleSide)
            var fgCount = 0
            for (y in 0 until sampleSide) {
                val my = (y * grid / sampleSide).coerceIn(0, grid - 1)
                val maskRow = my * grid
                val pxRow = y * sampleSide
                for (x in 0 until sampleSide) {
                    val mx = (x * grid / sampleSide).coerceIn(0, grid - 1)
                    val alpha = alphaMask[maskRow + mx].toInt() and 0xFF
                    if (alpha >= 110) {
                        fgPixels[fgCount++] = srcPixels[pxRow + x] or (0xFF shl 24)
                    }
                }
            }

            if (fgCount < (sampleSide * sampleSide * 0.04f).toInt().coerceAtLeast(24)) {
                null
            } else {
                // Pack foreground pixels tightly so AndroidX Palette only clusters object colors
                val packed = IntArray(fgCount)
                System.arraycopy(fgPixels, 0, packed, 0, fgCount)
                Bitmap.createBitmap(packed, fgCount, 1, Bitmap.Config.ARGB_8888)
            }
        } finally {
            runCatching { if (scaled !== source && !scaled.isRecycled) scaled.recycle() }
        }
    }

    suspend fun extractPalette(bitmap: Bitmap, maxColors: Int = 5): List<ColorSwatchItem> =
        withContext(Dispatchers.Default) {
            val scaled = scaleForAnalysis(bitmap, maxDim = 200)
            val palette = Palette.from(scaled)
                .maximumColorCount(24)
                .clearFilters()
                .generate()

            val orderedCandidates = mutableListOf<CandidateSwatch>()

            palette.dominantSwatch?.let {
                orderedCandidates += CandidateSwatch(it.rgb, "Dominant", max(1, it.population))
            }
            palette.vibrantSwatch?.let {
                orderedCandidates += CandidateSwatch(it.rgb, "Vibrant", max(1, it.population))
            }
            palette.mutedSwatch?.let {
                orderedCandidates += CandidateSwatch(it.rgb, "Muted", max(1, it.population))
            }
            palette.darkVibrantSwatch?.let {
                orderedCandidates += CandidateSwatch(it.rgb, "Deep Accent", max(1, it.population))
            }
            palette.lightVibrantSwatch?.let {
                orderedCandidates += CandidateSwatch(it.rgb, "Highlight", max(1, it.population))
            }
            palette.darkMutedSwatch?.let {
                orderedCandidates += CandidateSwatch(it.rgb, "Shadow", max(1, it.population))
            }
            palette.lightMutedSwatch?.let {
                orderedCandidates += CandidateSwatch(it.rgb, "Tint", max(1, it.population))
            }

            palette.swatches
                .sortedByDescending { it.population }
                .forEach { swatch ->
                    orderedCandidates += CandidateSwatch(swatch.rgb, "Tone", max(1, swatch.population))
                }

            val selected = mutableListOf<CandidateSwatch>()
            // First pass: keep visually distinct colors
            for (candidate in orderedCandidates) {
                if (selected.size >= maxColors) break
                val isDistinct = selected.none {
                    ColorNamingEngine.perceptualDistance(it.argb, candidate.argb) < 62.0
                }
                if (isDistinct) {
                    selected += candidate
                }
            }

            // Second pass if image is very monochromatic: relax distance threshold
            if (selected.size < maxColors) {
                for (candidate in orderedCandidates) {
                    if (selected.size >= maxColors) break
                    val isDifferent = selected.none {
                        ColorNamingEngine.perceptualDistance(it.argb, candidate.argb) < 18.0
                    }
                    if (isDifferent) {
                        selected += candidate
                    }
                }
            }

            // Final fallback if still empty
            if (selected.isEmpty()) {
                val centerPixel = scaled.getPixel(scaled.width / 2, scaled.height / 2)
                selected += CandidateSwatch(centerPixel, "Dominant", 100)
            }

            val totalPop = selected.sumOf { it.population }.coerceAtLeast(1)
            val rawPercentages = selected.map {
                ((it.population * 100f) / totalPop).roundToInt().coerceAtLeast(1)
            }.toMutableList()
            val diff = 100 - rawPercentages.sum()
            if (rawPercentages.isNotEmpty()) {
                rawPercentages[0] = (rawPercentages[0] + diff).coerceAtLeast(1)
            }

            selected.mapIndexed { index, candidate ->
                ColorSwatchItem(
                    hex = ColorNamingEngine.toHex(candidate.argb),
                    argb = candidate.argb,
                    name = ColorNamingEngine.nameColor(candidate.argb),
                    role = if (index == 0) "Dominant" else candidate.role,
                    populationPercent = rawPercentages[index]
                )
            }
        }

    fun extractLiveSwatches(bitmap: Bitmap, maxColors: Int = 4): List<ColorSwatchItem> {
        val scaled = scaleForAnalysis(bitmap, maxDim = 96)
        val palette = Palette.from(scaled)
            .maximumColorCount(12)
            .clearFilters()
            .generate()

        val swatches = palette.swatches.sortedByDescending { it.population }
        val picked = mutableListOf<Palette.Swatch>()
        for (swatch in swatches) {
            if (picked.size >= maxColors) break
            if (picked.none { ColorNamingEngine.perceptualDistance(it.rgb, swatch.rgb) < 55.0 }) {
                picked += swatch
            }
        }
        if (picked.isEmpty()) {
            palette.dominantSwatch?.let { picked += it }
        }
        val total = picked.sumOf { max(1, it.population) }.coerceAtLeast(1)
        return picked.mapIndexed { idx, sw ->
            ColorSwatchItem(
                hex = ColorNamingEngine.toHex(sw.rgb),
                argb = sw.rgb,
                name = ColorNamingEngine.nameColor(sw.rgb),
                role = if (idx == 0) "Dominant" else "Accent",
                populationPercent = ((max(1, sw.population) * 100f) / total).roundToInt().coerceAtLeast(1)
            )
        }
    }

    private fun scaleForAnalysis(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val maxSide = max(w, h)
        if (maxSide <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxSide
        val targetW = (w * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (h * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}
