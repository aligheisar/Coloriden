package com.example.data.model

enum class ColorFamilyFilter {
    ALL,
    WARM,
    COOL,
    EARTHY,
    NEUTRAL
}

enum class HistoryViewMode {
    TIMELINE,
    BY_OBJECT,
    SIMILAR_SHOTS
}

data class CapturedPaletteItem(
    val id: Long,
    val objectLabel: String,
    val secondaryLabels: List<String>,
    val confidencePercent: Int,
    val swatches: List<ColorSwatchItem>,
    val regions: List<DetectedRegionItem>,
    val dominantArgb: Int,
    val colorFamily: String,
    val perceptualHash: Long,
    val imagePath: String,
    val createdAtMillis: Long
)
