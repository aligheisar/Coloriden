package com.example.data.model

import kotlinx.serialization.Serializable

@Serializable
data class DetectedRegionItem(
    val regionId: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val label: String,
    val secondaryLabels: List<String> = emptyList(),
    val confidencePercent: Int = 0,
    val swatches: List<ColorSwatchItem> = emptyList(),
    val dominantArgb: Int = 0xFF2B59FF.toInt(),
    val colorFamily: String = "NEUTRAL",
    val maskPath: String? = null
)
