package com.example.data.model

enum class ColorFamilyFilter {
    ALL,
    WARM,
    COOL,
    EARTHY,
    NEUTRAL
}

data class CapturedPaletteItem(
    val id: Long,
    val objectLabel: String,
    val secondaryLabels: List<String>,
    val confidencePercent: Int,
    val swatches: List<ColorSwatchItem>,
    val dominantArgb: Int,
    val colorFamily: String,
    val imagePath: String,
    val createdAtMillis: Long
)
