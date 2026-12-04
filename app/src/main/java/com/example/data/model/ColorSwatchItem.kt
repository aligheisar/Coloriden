package com.example.data.model

import kotlinx.serialization.Serializable

@Serializable
data class ColorSwatchItem(
    val hex: String,
    val argb: Int,
    val name: String,
    val role: String,
    val populationPercent: Int
)
