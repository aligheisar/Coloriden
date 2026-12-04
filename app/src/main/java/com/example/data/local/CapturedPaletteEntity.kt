package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "captured_palettes")
data class CapturedPaletteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val objectLabel: String,
    val secondaryLabelsJson: String,
    val confidencePercent: Int,
    val swatchesJson: String,
    val regionsJson: String = "[]",
    val dominantArgb: Int,
    val colorFamily: String,
    val perceptualHash: Long = 0L,
    val imagePath: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)
