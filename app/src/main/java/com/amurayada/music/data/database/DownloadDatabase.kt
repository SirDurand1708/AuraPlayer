package com.amurayada.music.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [DownloadEntity::class, DownloadQueueEntity::class],
    version = 5,
    exportSchema = false
)
abstract class DownloadDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun downloadQueueDao(): DownloadQueueDao

    companion object {
        @Volatile
        private var INSTANCE: DownloadDatabase? = null

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_queue` (
                        `processId` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `normalizedUrl` TEXT NOT NULL,
                        `formatName` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `errorReason` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`processId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `download_queue` ADD COLUMN `clipStartSec` INTEGER")
                db.execSQL("ALTER TABLE `download_queue` ADD COLUMN `clipEndSec` INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_downloads_downloadedAt` ON `downloads` (`downloadedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_downloads_isVideo` ON `downloads` (`isVideo`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_downloads_localPath` ON `downloads` (`localPath`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_queue_createdAt` ON `download_queue` (`createdAt`)")
            }
        }

        fun getDatabase(context: Context): DownloadDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    DownloadDatabase::class.java,
                    "download_database"
                )
                    .addMigrations(MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1, 2)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
