package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [CapturedPaletteEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ColorIdenDatabase : RoomDatabase() {
    abstract fun capturedPaletteDao(): CapturedPaletteDao

    companion object {
        @Volatile
        private var instance: ColorIdenDatabase? = null

        fun getInstance(context: Context): ColorIdenDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ColorIdenDatabase::class.java,
                    "color_iden.db"
                ).build().also { instance = it }
            }
        }
    }
}
