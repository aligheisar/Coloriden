package com.example.data.repository

import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class MaskOutlineTest {
    @Test
    fun matchesSquareWindowForSoftMasksAndClippedEdges() {
        val random = Random(42)
        for ((width, height) in listOf(1 to 1, 1 to 19, 21 to 1, 3 to 5, 37 to 23)) {
            val masks = listOf(
                FloatArray(width * height),
                FloatArray(width * height) { if (it % width < width / 2) 1f else 0f },
                FloatArray(width * height) { random.nextFloat() }
            )
            for (mask in masks) {
                val expected = IntArray(mask.size) { pixel ->
                    val x = pixel % width
                    val y = pixel / width
                    var minimum = 1f
                    var maximum = 0f
                    for (sampleY in maxOf(0, y - 4)..minOf(height - 1, y + 4)) {
                        for (sampleX in maxOf(0, x - 4)..minOf(width - 1, x + 4)) {
                            val alpha = mask[sampleY * width + sampleX]
                            minimum = minOf(minimum, alpha)
                            maximum = maxOf(maximum, alpha)
                        }
                    }
                    val alpha = ((maximum - minimum) * 0.88f * 255f).roundToInt()
                    (alpha shl 24) or 0x00FFFFFF
                }
                assertArrayEquals(expected, createMaskOutline(mask, width, height))
            }
        }
    }
}
