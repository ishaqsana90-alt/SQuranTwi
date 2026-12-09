package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class AudioLanguage(val displayLabel: String) {
    TWI("Twi Translation"),
    ARABIC("Arabic Recitation"),
    COMBINED("Arabic & Twi")
}

enum class AudioSourceType(val displayLabel: String) {
    BUILT_IN("Built-in"),
    DOWNLOADED("Downloaded"),
    IMPORTED("Local Import")
}

enum class DownloadStatus(val displayLabel: String) {
    NOT_DOWNLOADED("Not Downloaded"),
    DOWNLOADING("Downloading"),
    DOWNLOADED("Downloaded"),
    BUILT_IN_ONLY("In APK Assets"),
    UNAVAILABLE("Pending Release")
}

@Entity(tableName = "surahs")
data class SurahEntity(
    @PrimaryKey val number: Int,
    val nameTransliteration: String,
    val nameArabic: String,
    val nameEnglish: String,
    val revelationType: String,
    val versesCount: Int,
    val startPage: Int,
    val juzNumbersCsv: String
)

@Entity(tableName = "juz_divisions")
data class JuzEntity(
    @PrimaryKey val number: Int,
    val nameArabic: String,
    val nameTransliteration: String,
    val startSurahNumber: Int,
    val startVerse: Int,
    val endSurahNumber: Int,
    val endVerse: Int,
    val startPage: Int
)

@Entity(
    tableName = "audio_tracks",
    indices = [
        Index(value = ["surahNumber"]),
        Index(value = ["juzNumber"]),
        Index(value = ["sourceType"])
    ]
)
data class AudioTrackEntity(
    @PrimaryKey val id: String,
    val surahNumber: Int,
    val surahName: String,
    val juzNumber: Int,
    val ayahNumber: Int? = null,
    val title: String,
    val description: String = "",
    val language: String, // AudioLanguage.name
    val reciterOrTranslator: String,
    val durationMs: Long,
    val assetPath: String? = null,
    /** HTTPS link to the audio file on the online library (Cloudflare R2). Null for APK/local tracks. */
    val remoteUrl: String? = null,
    val localFilePath: String? = null,
    val format: String, // MP3, M4A, AAC, WAV
    val fileSizeBytes: Long,
    val sourceType: String, // AudioSourceType.name
    val isAvailable: Boolean,
    val libraryVersion: String
)

@Entity(
    tableName = "listening_history",
    indices = [
        Index(value = ["audioId"], unique = true),
        Index(value = ["lastListenedAt"])
    ]
)
data class ListeningHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val audioId: String,
    val surahNumber: Int,
    val surahName: String,
    val audioTitle: String,
    val language: String,
    val reciterOrTranslator: String,
    val lastListenedAt: Long,
    val lastPositionMs: Long,
    val durationMs: Long,
    val downloadStatus: String
)

@Entity(
    tableName = "extracted_audio",
    indices = [
        Index(value = ["surahNumber"]),
        Index(value = ["createdAt"])
    ]
)
data class ExtractedAudioEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceAudioId: String,
    val surahNumber: Int,
    val surahName: String,
    val title: String,
    val filePath: String,
    val safUri: String? = null,
    val format: String,
    val startMs: Long,
    val endMs: Long,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val createdAt: Long
)

@Entity(tableName = "release_metadata")
data class ReleaseMetadataEntity(
    @PrimaryKey val id: Int = 1,
    val appVersion: String,
    val audioLibraryVersion: String,
    val releaseDate: String,
    val releaseNotes: String
)
