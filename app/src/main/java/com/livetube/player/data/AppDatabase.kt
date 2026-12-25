package com.livetube.player.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LibraryItemEntity::class,
        CachedStreamEntity::class,
        PlaybackProgressEntity::class,
    ],
    version = 2,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao

    companion object {
        const val NAME = "livetube.db"

        fun open(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2)
                .build()

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cached_streams ADD COLUMN uploader TEXT")
                db.execSQL("ALTER TABLE cached_streams ADD COLUMN uploadedAt INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS playback_progress (" +
                        "videoKey TEXT NOT NULL PRIMARY KEY, positionMs INTEGER NOT NULL, " +
                        "durationMs INTEGER NOT NULL, updatedAt INTEGER NOT NULL)",
                )
            }
        }
    }
}
