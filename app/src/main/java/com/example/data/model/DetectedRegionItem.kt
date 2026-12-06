package com.example.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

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
    val segmentationMaskPath: String? = null,
    val inverseSegmentationMaskPath: String? = null,
    val segmentationEdgeMaskPath: String? = null,
    @Transient val segmentationMask: ByteArray? = null,
    @Transient val segmentationMaskWidth: Int = 0,
    @Transient val segmentationMaskHeight: Int = 0
)
