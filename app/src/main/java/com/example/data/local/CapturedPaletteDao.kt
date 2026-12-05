package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CapturedPaletteDao {
    @Query("SELECT * FROM captured_palettes ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<CapturedPaletteEntity>>

    @Query("SELECT * FROM captured_palettes WHERE id = :id")
    fun observeById(id: Long): Flow<CapturedPaletteEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CapturedPaletteEntity): Long

    @Query("UPDATE captured_palettes SET objectLabel = :newLabel WHERE id = :id")
    suspend fun updateLabel(id: Long, newLabel: String)

    @Query(
        """
        UPDATE captured_palettes
        SET objectLabel = :objectLabel,
            secondaryLabelsJson = :secondaryLabelsJson,
            confidencePercent = :confidencePercent,
            swatchesJson = :swatchesJson,
            regionsJson = :regionsJson,
            dominantArgb = :dominantArgb,
            colorFamily = :colorFamily
        WHERE id = :id
        """
    )
    suspend fun updateRegions(
        id: Long,
        objectLabel: String,
        secondaryLabelsJson: String,
        confidencePercent: Int,
        swatchesJson: String,
        regionsJson: String,
        dominantArgb: Int,
        colorFamily: String
    )

    @Query("SELECT * FROM captured_palettes WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CapturedPaletteEntity?

    @Query("SELECT imagePath FROM captured_palettes WHERE id = :id")
    suspend fun getImagePathById(id: Long): String?

    @Query("DELETE FROM captured_palettes WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM captured_palettes")
    suspend fun deleteAll()
}
