package com.example.data.repository

import kotlin.math.roundToInt

private const val OUTLINE_RADIUS = 4

internal fun createMaskOutline(alphas: FloatArray, width: Int, height: Int): IntArray {
    val rowMinima = FloatArray(alphas.size)
    val rowMaxima = FloatArray(alphas.size)
    val outline = IntArray(alphas.size)

    // Square-window extrema are separable. Clamp the window to the image by
    // repeating border values, which leaves its minimum and maximum unchanged.
    for (y in 0 until height) {
        val row = y * width
        var minimum = 1f
        var maximum = 0f
        for (x in 0 until width) {
            val left = (x - OUTLINE_RADIUS).coerceAtLeast(0)
            val right = (x + OUTLINE_RADIUS).coerceAtMost(width - 1)
            val leaving = alphas[row + (x - OUTLINE_RADIUS - 1).coerceAtLeast(0)]
            val entering = alphas[row + right]
            // Equal entering and leaving values preserve the window's extrema.
            if (x == 0 || leaving != entering) {
                minimum = 1f
                maximum = 0f
                for (index in row + left..row + right) {
                    val value = alphas[index]
                    if (value < minimum) minimum = value
                    if (value > maximum) maximum = value
                }
            }
            rowMinima[row + x] = minimum
            rowMaxima[row + x] = maximum
        }
    }

    val columnMinima = FloatArray(width)
    val columnMaxima = FloatArray(width)
    for (y in 0 until height) {
        val row = y * width
        val top = (y - OUTLINE_RADIUS).coerceAtLeast(0) * width
        val bottom = (y + OUTLINE_RADIUS).coerceAtMost(height - 1) * width
        val leaving = (y - OUTLINE_RADIUS - 1).coerceAtLeast(0) * width
        for (x in 0 until width) {
            var minimum = columnMinima[x]
            var maximum = columnMaxima[x]
            if (y == 0 || rowMinima[leaving + x] != rowMinima[bottom + x] ||
                rowMaxima[leaving + x] != rowMaxima[bottom + x]
            ) {
                minimum = 1f
                maximum = 0f
                for (index in top + x..bottom + x step width) {
                    if (rowMinima[index] < minimum) minimum = rowMinima[index]
                    if (rowMaxima[index] > maximum) maximum = rowMaxima[index]
                }
                columnMinima[x] = minimum
                columnMaxima[x] = maximum
            }
            val alpha = ((maximum - minimum) * 0.88f * 255f).roundToInt()
            outline[row + x] = (alpha shl 24) or 0x00FFFFFF
        }
    }
    return outline
}
