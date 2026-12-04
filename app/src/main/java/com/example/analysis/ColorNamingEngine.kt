package com.example.analysis

import android.graphics.Color
import kotlin.math.roundToInt
import kotlin.math.sqrt

object ColorNamingEngine {

    private data class NamedColor(val name: String, val r: Int, val g: Int, val b: Int)

    private val dictionary = listOf(
        NamedColor("Obsidian Ink", 20, 18, 28),
        NamedColor("Charcoal Slate", 48, 48, 56),
        NamedColor("Graphite", 82, 84, 92),
        NamedColor("Ash Gray", 136, 138, 146),
        NamedColor("Silver Mist", 188, 190, 198),
        NamedColor("Warm Alabaster", 244, 239, 230),
        NamedColor("Pure Snow", 250, 250, 252),
        NamedColor("Warm Ivory", 245, 235, 214),
        NamedColor("Cream Linen", 232, 218, 194),
        NamedColor("Sandstone", 209, 184, 148),
        NamedColor("Camel Tan", 184, 142, 98),
        NamedColor("Cinnamon Clay", 164, 102, 66),
        NamedColor("Chestnut", 122, 68, 44),
        NamedColor("Espresso Bean", 68, 40, 28),
        NamedColor("Crimson Red", 196, 30, 58),
        NamedColor("Ruby Berry", 168, 28, 66),
        NamedColor("Cherry Red", 222, 48, 62),
        NamedColor("Terracotta", 214, 90, 62),
        NamedColor("Coral Pop", 255, 102, 82),
        NamedColor("Salmon Blush", 244, 138, 122),
        NamedColor("Peach Cream", 250, 188, 158),
        NamedColor("Rust Copper", 178, 72, 42),
        NamedColor("Tangerine", 242, 118, 42),
        NamedColor("Marigold", 246, 166, 36),
        NamedColor("Amber Gold", 224, 158, 42),
        NamedColor("Honey Ochre", 198, 146, 54),
        NamedColor("Sunflower", 248, 206, 58),
        NamedColor("Lemon Zest", 242, 230, 94),
        NamedColor("Buttercream", 248, 236, 168),
        NamedColor("Chartreuse", 174, 208, 66),
        NamedColor("Olive Moss", 118, 132, 64),
        NamedColor("Sage Leaf", 142, 168, 132),
        NamedColor("Forest Pine", 36, 92, 62),
        NamedColor("Emerald", 22, 152, 98),
        NamedColor("Jade Green", 52, 168, 132),
        NamedColor("Mint Fresh", 128, 218, 178),
        NamedColor("Seafoam", 168, 224, 212),
        NamedColor("Deep Teal", 18, 108, 116),
        NamedColor("Turquoise", 42, 184, 192),
        NamedColor("Aqua Sky", 112, 208, 228),
        NamedColor("Ice Blue", 192, 228, 244),
        NamedColor("Cerulean", 46, 138, 214),
        NamedColor("Cobalt Blue", 42, 92, 242),
        NamedColor("Royal Blue", 34, 68, 182),
        NamedColor("Midnight Navy", 24, 38, 86),
        NamedColor("Denim Slate", 78, 104, 146),
        NamedColor("Periwinkle", 136, 152, 228),
        NamedColor("Indigo Ink", 68, 52, 148),
        NamedColor("Violet Iris", 122, 78, 204),
        NamedColor("Soft Lavender", 188, 168, 234),
        NamedColor("Plum Berry", 116, 42, 96),
        NamedColor("Orchid Pink", 208, 102, 178),
        NamedColor("Magenta Pop", 222, 46, 138),
        NamedColor("Dusty Rose", 196, 128, 142),
        NamedColor("Blush Petal", 242, 194, 206)
    )

    fun toHex(argb: Int): String =
        String.format("#%02X%02X%02X", Color.red(argb), Color.green(argb), Color.blue(argb))

    fun toRgbString(argb: Int): String =
        "rgb(${Color.red(argb)}, ${Color.green(argb)}, ${Color.blue(argb)})"

    fun toHslString(argb: Int): String {
        val hsl = FloatArray(3)
        colorToHsl(argb, hsl)
        val h = hsl[0].roundToInt()
        val s = (hsl[1] * 100f).roundToInt()
        val l = (hsl[2] * 100f).roundToInt()
        return "hsl($h°, $s%, $l%)"
    }

    fun isLightColor(argb: Int): Boolean {
        val r = Color.red(argb) / 255.0
        val g = Color.green(argb) / 255.0
        val b = Color.blue(argb) / 255.0
        val luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b
        return luminance > 0.56
    }

    fun nameColor(argb: Int): String {
        val r = Color.red(argb)
        val g = Color.green(argb)
        val b = Color.blue(argb)
        var bestName = "Studio Tone"
        var bestDist = Double.MAX_VALUE
        for (entry in dictionary) {
            val dr = r - entry.r
            val dg = g - entry.g
            val db = b - entry.b
            // Weighted perceptual RGB distance
            val dist = 2.0 * dr * dr + 4.0 * dg * dg + 3.0 * db * db
            if (dist < bestDist) {
                bestDist = dist
                bestName = entry.name
            }
        }
        return bestName
    }

    fun perceptualDistance(argbA: Int, argbB: Int): Double {
        val dr = Color.red(argbA) - Color.red(argbB)
        val dg = Color.green(argbA) - Color.green(argbB)
        val db = Color.blue(argbA) - Color.blue(argbB)
        return sqrt(2.0 * dr * dr + 4.0 * dg * dg + 3.0 * db * db)
    }

    fun classifyColorFamily(argb: Int): String {
        val hsl = FloatArray(3)
        colorToHsl(argb, hsl)
        val h = hsl[0]
        val s = hsl[1]
        val l = hsl[2]

        if (s < 0.16f || l < 0.12f || l > 0.90f) {
            return "NEUTRAL"
        }
        if ((h in 18f..65f || h in 75f..145f) && s < 0.50f && l in 0.20f..0.72f) {
            return "EARTHY"
        }
        return if (h < 72f || h >= 295f) {
            "WARM"
        } else {
            "COOL"
        }
    }

    private fun colorToHsl(argb: Int, outHsl: FloatArray) {
        val r = Color.red(argb) / 255f
        val g = Color.green(argb) / 255f
        val b = Color.blue(argb) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val l = (max + min) / 2f

        val s = if (delta == 0f) 0f else delta / (1f - kotlin.math.abs(2f * l - 1f))
        val h = when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        outHsl[0] = h
        outHsl[1] = s.coerceIn(0f, 1f)
        outHsl[2] = l.coerceIn(0f, 1f)
    }
}
