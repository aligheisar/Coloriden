package com.example.analysis

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.model.CapturedPaletteItem
import kotlin.math.roundToInt

data class SimilarShotsGrouping(
    val clusters: List<List<CapturedPaletteItem>>,
    val uniqueItems: List<CapturedPaletteItem>
)

object PerceptualSimilarityEngine {

    /**
     * Computes a 64-bit difference hash (dHash) over a 9x8 grayscale grid for offline visual similarity.
     */
    fun computeDHash(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val leftLuma = luminance(scaled.getPixel(x, y))
                val rightLuma = luminance(scaled.getPixel(x + 1, y))
                if (leftLuma > rightLuma) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return hash
    }

    fun hammingDistance(hashA: Long, hashB: Long): Int =
        java.lang.Long.bitCount(hashA xor hashB)

    fun areSimilarShots(a: CapturedPaletteItem, b: CapturedPaletteItem): Boolean {
        val colorDistance = ColorNamingEngine.perceptualDistance(a.dominantArgb, b.dominantArgb)
        if (a.perceptualHash != 0L && b.perceptualHash != 0L) {
            val hamming = hammingDistance(a.perceptualHash, b.perceptualHash)
            if (hamming <= 14) return true
            if (hamming <= 22 && colorDistance < 80.0) return true
        }
        // Fallback if one capture is legacy without a perceptual hash
        return a.objectLabel.equals(b.objectLabel, ignoreCase = true) && colorDistance < 48.0
    }

    fun groupSimilarShots(items: List<CapturedPaletteItem>): SimilarShotsGrouping {
        if (items.size <= 1) {
            return SimilarShotsGrouping(clusters = emptyList(), uniqueItems = items)
        }

        val visited = BooleanArray(items.size)
        val clusters = mutableListOf<List<CapturedPaletteItem>>()
        val unique = mutableListOf<CapturedPaletteItem>()

        for (i in items.indices) {
            if (visited[i]) continue
            val component = mutableListOf<CapturedPaletteItem>()
            val queue = ArrayDeque<Int>()
            queue.add(i)
            visited[i] = true

            while (queue.isNotEmpty()) {
                val idx = queue.removeFirst()
                component.add(items[idx])
                for (j in items.indices) {
                    if (!visited[j] && areSimilarShots(items[idx], items[j])) {
                        visited[j] = true
                        queue.add(j)
                    }
                }
            }

            if (component.size >= 2) {
                clusters.add(component.sortedByDescending { it.createdAtMillis })
            } else {
                unique.add(component.first())
            }
        }

        return SimilarShotsGrouping(
            clusters = clusters.sortedByDescending { it.size },
            uniqueItems = unique
        )
    }

    private fun luminance(argb: Int): Int {
        val r = Color.red(argb)
        val g = Color.green(argb)
        val b = Color.blue(argb)
        return (0.299f * r + 0.587f * g + 0.114f * b).roundToInt()
    }
}
