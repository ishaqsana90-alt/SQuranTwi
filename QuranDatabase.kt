package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SurahEntity::class,
        JuzEntity::class,
        AudioTrackEntity::class,
        ListeningHistoryEntity::class,
        ExtractedAudioEntity::class,
        ReleaseMetadataEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class QuranDatabase : RoomDatabase() {
    abstract fun surahDao(): SurahDao
    abstract fun juzDao(): JuzDao
    abstract fun audioTrackDao(): AudioTrackDao
    abstract fun listeningHistoryDao(): ListeningHistoryDao
    abstract fun extractedAudioDao(): ExtractedAudioDao
    abstract fun releaseMetadataDao(): ReleaseMetadataDao

    companion object {
        const val DATABASE_NAME = "squrantwi_offline.db"

        /**
         * Preserves listening_history, downloaded audio tracks, and extracted A-B clips
         * across APK upgrades when database structure evolves.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `release_metadata` (
                        `id` INTEGER NOT NULL,
                        `appVersion` TEXT NOT NULL,
                        `audioLibraryVersion` TEXT NOT NULL,
                        `releaseDate` TEXT NOT NULL,
                        `releaseNotes` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /** Adds the online-library download link column. Existing rows, downloads and history are kept. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `audio_tracks` ADD COLUMN `remoteUrl` TEXT")
            }
        }

        @Volatile
        private var instance: QuranDatabase? = null

        fun getInstance(context: Context): QuranDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    QuranDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
