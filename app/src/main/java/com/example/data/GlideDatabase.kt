package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [FavoriteEntity::class, FavoriteFolderEntity::class, OpenTabEntity::class],
    version = 3,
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

        private val MIGRATION_2_3 =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `favorite_folders` (
                            `id` TEXT NOT NULL,
                            `name` TEXT NOT NULL,
                            `position` INTEGER NOT NULL,
                            `createdAt` INTEGER NOT NULL,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL("ALTER TABLE `favorites` ADD COLUMN `folderId` TEXT")
                    db.execSQL(
                        "ALTER TABLE `favorites` ADD COLUMN `position` INTEGER NOT NULL DEFAULT 0"
                    )
                    // Preserve the previous createdAt DESC display order when seeding positions.
                    val cursor = db.query("SELECT `id` FROM `favorites` ORDER BY `createdAt` DESC")
                    cursor.use { c ->
                        var index = 0
                        while (c.moveToNext()) {
                            val favId = c.getLong(0)
                            db.execSQL(
                                "UPDATE `favorites` SET `position` = ? WHERE `id` = ?",
                                arrayOf<Any>(index, favId),
                            )
                            index++
                        }
                    }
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
                            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                            .build()
                            .also { instance = it }
                }
    }
}
