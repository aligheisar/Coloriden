package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [CapturedPaletteEntity::class],
    version = 2,
    exportSchema = false
)
abstract class ColorIdenDatabase : RoomDatabase() {
    abstract fun capturedPaletteDao(): CapturedPaletteDao

    companion object {
        @Volatile
        private var instance: ColorIdenDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE captured_palettes ADD COLUMN regionsJson TEXT NOT NULL DEFAULT '[]'"
                )
                db.execSQL(
                    "ALTER TABLE captured_palettes ADD COLUMN perceptualHash INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        fun getInstance(context: Context): ColorIdenDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ColorIdenDatabase::class.java,
                    "color_iden.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
