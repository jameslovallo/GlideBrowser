package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [FavoriteEntity::class, OpenTabEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class GlideDatabase : RoomDatabase() {
    abstract fun favoriteDao(): FavoriteDao
    abstract fun openTabDao(): OpenTabDao

    companion object {
        @Volatile private var instance: GlideDatabase? = null

        private val MIGRATION_1_2 =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `open_tabs` (
                            `id` TEXT NOT NULL,
                            `url` TEXT NOT NULL,
                            `title` TEXT NOT NULL,
                            `iconUrl` TEXT,
                            `navColorArgb` INTEGER,
                            `position` INTEGER NOT NULL,
                            `isActive` INTEGER NOT NULL,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent()
                    )
                }
            }

        fun getInstance(context: Context): GlideDatabase =
            instance
                ?: synchronized(this) {
                    instance
                        ?: Room.databaseBuilder(
                                context.applicationContext,
                                GlideDatabase::class.java,
                                "glide_browser.db",
                            )
                            .addMigrations(MIGRATION_1_2)
                            .build()
                            .also { instance = it }
                }
    }
}
