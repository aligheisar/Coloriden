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

    @Query("SELECT imagePath FROM captured_palettes WHERE id = :id")
    suspend fun getImagePathById(id: Long): String?

    @Query("DELETE FROM captured_palettes WHERE id = :id")
    suspend fun deleteById(id: Long)
}
