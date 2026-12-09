package com.example.data.repository

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.BuildConfig
import com.example.data.local.AudioLanguage
import com.example.data.local.AudioSourceType
import com.example.data.local.AudioTrackEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.ExtractedAudioEntity
import com.example.data.local.JuzEntity
import com.example.data.local.ListeningHistoryEntity
import com.example.data.local.QuranDatabase
import com.example.data.local.ReleaseMetadataEntity
import com.example.data.local.SurahEntity
import com.example.data.seed.AudioCatalogLoader
import com.example.data.seed.QuranSeedData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.zip.ZipInputStream

class QuranRepository(
    private val context: Context,
    private val database: QuranDatabase,
    private val catalogLoader: AudioCatalogLoader = AudioCatalogLoader(context)
) {

    private val surahDao = database.surahDao()
    private val juzDao = database.juzDao()
    private val trackDao = database.audioTrackDao()
    private val historyDao = database.listeningHistoryDao()
    private val extractedDao = database.extractedAudioDao()
    private val metadataDao = database.releaseMetadataDao()

    val surahsFlow: Flow<List<SurahEntity>> = surahDao.observeAllSurahs()
    val juzFlow: Flow<List<JuzEntity>> = juzDao.observeAllJuz()
    val allTracksFlow: Flow<List<AudioTrackEntity>> = trackDao.observeAllTracks()
    val builtInTracksFlow: Flow<List<AudioTrackEntity>> =
        trackDao.observeTracksBySource(AudioSourceType.BUILT_IN.name)
    val downloadedTracksFlow: Flow<List<AudioTrackEntity>> = trackDao.observeDownloadedTracks()
    val importedTracksFlow: Flow<List<AudioTrackEntity>> =
        trackDao.observeTracksBySource(AudioSourceType.IMPORTED.name)
    val historyFlow: Flow<List<ListeningHistoryEntity>> = historyDao.observeHistory()
    val extractedAudioFlow: Flow<List<ExtractedAudioEntity>> = extractedDao.observeAllExtracts()
    val releaseMetadataFlow: Flow<ReleaseMetadataEntity?> = metadataDao.observeMetadata()

    fun observeSurah(number: Int): Flow<SurahEntity?> = surahDao.observeSurah(number)
    fun observeTracksForSurah(surahNumber: Int): Flow<List<AudioTrackEntity>> =
        trackDao.observeTracksForSurah(surahNumber)

    /**
     * Initializes 114 Surahs, 30 Juz divisions, and administrator-packaged built-in catalog
     * without ever overwriting user listening history, downloads, or saved A-B extracts.
     */
    suspend fun ensureInitialized() = withContext(Dispatchers.IO) {
        if (surahDao.countSurahs() < 114) {
            surahDao.upsertAll(QuranSeedData.allSurahs)
        }
        if (juzDao.countJuz() < 30) {
            juzDao.upsertAll(QuranSeedData.allJuz)
        }

        val manifest = catalogLoader.loadManifest()
        metadataDao.upsert(catalogLoader.toReleaseMetadata(manifest))

        val existingDownloads = trackDao.getDownloadedTracks().associateBy { it.id }
        val builtInTracks = catalogLoader.resolveBuiltInTracks(manifest, existingDownloads)
        if (builtInTracks.isEmpty()) {
            trackDao.deleteAllBuiltInTracks()
        } else {
            trackDao.upsertAll(builtInTracks)
            trackDao.deleteRemovedBuiltInTracks(builtInTracks.map { it.id })
        }
    }

    /**
     * Downloads the online catalog (catalog.json on your server) and adds/updates its tracks.
     * Safe to call on every start: when offline it silently keeps the last list that was fetched,
     * and it never touches recordings the listener already saved.
     * Returns the number of online tracks, or null if the catalog could not be reached.
     */
    suspend fun refreshRemoteCatalog(): Int? = withContext(Dispatchers.IO) {
        val catalogUrl = BuildConfig.REMOTE_CATALOG_URL
        if (catalogUrl.isBlank() || catalogUrl.contains("REPLACE")) return@withContext null
        try {
            val connection = (URL(catalogUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                requestMethod = "GET"
                useCaches = false
            }
            val raw = try {
                if (connection.responseCode !in 200..299) return@withContext null
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
            val manifest = catalogLoader.parseManifest(raw)
            val existing = trackDao.getDownloadedTracks().associateBy { it.id }
            val remoteTracks = catalogLoader.resolveBuiltInTracks(manifest, existing)
                .filter { it.remoteUrl != null }
            trackDao.upsertAll(remoteTracks)
            trackDao.deleteRemovedRemoteTracks(remoteTracks.map { it.id })
            remoteTracks.size
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getTrackById(id: String): AudioTrackEntity? = withContext(Dispatchers.IO) {
        trackDao.getTrackById(id)
    }

    suspend fun getHistoryForAudio(audioId: String): ListeningHistoryEntity? =
        withContext(Dispatchers.IO) { historyDao.getByAudioId(audioId) }

    suspend fun recordListeningProgress(
        track: AudioTrackEntity,
        positionMs: Long,
        durationMs: Long
    ) = withContext(Dispatchers.IO) {
        val status = when {
            track.localFilePath != null && File(track.localFilePath).exists() ->
                DownloadStatus.DOWNLOADED.name
            (track.assetPath != null || track.remoteUrl != null) && track.isAvailable ->
                DownloadStatus.BUILT_IN_ONLY.name
            else -> DownloadStatus.UNAVAILABLE.name
        }
        val safeDuration = if (durationMs > 0L) durationMs else track.durationMs
        val entry = ListeningHistoryEntity(
            audioId = track.id,
            surahNumber = track.surahNumber,
            surahName = track.surahName,
            audioTitle = track.title,
            language = track.language,
            reciterOrTranslator = track.reciterOrTranslator,
            lastListenedAt = System.currentTimeMillis(),
            lastPositionMs = positionMs.coerceAtLeast(0L),
            durationMs = safeDuration,
            downloadStatus = status
        )
        historyDao.upsert(entry)
    }

    suspend fun removeHistoryEntry(id: Long) = withContext(Dispatchers.IO) {
        historyDao.deleteById(id)
    }

    suspend fun clearAllHistory() = withContext(Dispatchers.IO) {
        historyDao.clearAll()
    }

    suspend fun markTrackDownloaded(trackId: String, localPath: String) =
        withContext(Dispatchers.IO) {
            trackDao.updateLocalFilePath(trackId, localPath)
            historyDao.updateDownloadStatus(trackId, DownloadStatus.DOWNLOADED.name)
        }

    suspend fun deleteDownloadedTrack(track: AudioTrackEntity) = withContext(Dispatchers.IO) {
        track.localFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        if (track.sourceType == AudioSourceType.IMPORTED.name) {
            trackDao.deleteById(track.id)
        } else {
            trackDao.updateLocalFilePath(track.id, null)
            val newStatus = if (track.isAvailable) DownloadStatus.BUILT_IN_ONLY.name
            else DownloadStatus.UNAVAILABLE.name
            historyDao.updateDownloadStatus(track.id, newStatus)
        }
    }

    suspend fun saveExtractedClip(extract: ExtractedAudioEntity): Long =
        withContext(Dispatchers.IO) {
            extractedDao.insert(extract)
        }

    suspend fun deleteExtractedClip(extract: ExtractedAudioEntity) =
        withContext(Dispatchers.IO) {
            runCatching { File(extract.filePath).delete() }
            extractedDao.deleteById(extract.id)
        }

    /**
     * Imports a user-selected local audio file (or administrator-distributed offline .zip audio pack)
     * into app-local storage for offline playback without modifying the central built-in library.
     */
    suspend fun importLocalAudioFromUri(
        uri: Uri,
        surahNumber: Int = 1,
        language: AudioLanguage = AudioLanguage.TWI,
        reciterOrTranslator: String = "Local Offline Pack"
    ): Result<List<AudioTrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val importedDir = File(context.filesDir, "imported_audio").apply { mkdirs() }
            val displayName = queryDisplayName(uri) ?: "imported_${System.currentTimeMillis()}.mp3"
            val ext = displayName.substringAfterLast('.', "").lowercase()

            val importedTracks = mutableListOf<AudioTrackEntity>()

            if (ext == "zip") {
                context.contentResolver.openInputStream(uri)?.use { rawIn ->
                    ZipInputStream(rawIn).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory) {
                                val entryName = File(entry.name).name
                                val audioExt = entryName.substringAfterLast('.', "").lowercase()
                                if (audioExt in setOf("mp3", "m4a", "aac", "wav", "ogg")) {
                                    val destFile = File(importedDir, "${System.currentTimeMillis()}_$entryName")
                                    destFile.outputStream().use { out -> zis.copyTo(out) }
                                    val inferredSurah = inferSurahNumber(entryName, surahNumber)
                                    val track = buildImportedTrack(destFile, entryName, inferredSurah, language, reciterOrTranslator)
                                    trackDao.upsertTrack(track)
                                    importedTracks.add(track)
                                }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                } ?: error("Unable to open selected archive.")
            } else {
                val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val destFile = File(importedDir, "${System.currentTimeMillis()}_$safeName")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Unable to read selected audio file.")

                val inferredSurah = inferSurahNumber(displayName, surahNumber)
                val track = buildImportedTrack(destFile, displayName, inferredSurah, language, reciterOrTranslator)
                trackDao.upsertTrack(track)
                importedTracks.add(track)
            }

            if (importedTracks.isEmpty()) {
                error("No supported audio files (MP3, M4A, AAC, WAV) found.")
            }
            importedTracks
        }
    }

    private suspend fun buildImportedTrack(
        destFile: File,
        displayName: String,
        surahNumber: Int,
        language: AudioLanguage,
        reciterOrTranslator: String
    ): AudioTrackEntity {
        val surah = surahDao.getSurah(surahNumber) ?: QuranSeedData.allSurahs.first()
        val durationMs = extractDurationMs(destFile.absolutePath)
        val ext = destFile.extension.uppercase().ifBlank { "MP3" }
        val cleanTitle = displayName.substringBeforeLast('.').replace('_', ' ')
        return AudioTrackEntity(
            id = "imported_${UUID.randomUUID()}",
            surahNumber = surah.number,
            surahName = surah.nameTransliteration,
            juzNumber = surah.juzNumbersCsv.split(',').firstOrNull()?.toIntOrNull() ?: 1,
            ayahNumber = null,
            title = cleanTitle.ifBlank { "Surah ${surah.nameTransliteration}" },
            description = "Device-local offline recording",
            language = language.name,
            reciterOrTranslator = reciterOrTranslator,
            durationMs = durationMs,
            assetPath = null,
            remoteUrl = null,
            localFilePath = destFile.absolutePath,
            format = ext,
            fileSizeBytes = destFile.length(),
            sourceType = AudioSourceType.IMPORTED.name,
            isAvailable = true,
            libraryVersion = BuildConfig.AUDIO_LIBRARY_VERSION
        )
    }

    private fun inferSurahNumber(fileName: String, fallback: Int): Int {
        val match = Regex("(?:surah[_\\- ]*|s)(\\d{1,3})", RegexOption.IGNORE_CASE).find(fileName)
            ?: Regex("^(\\d{1,3})[_\\- ]").find(fileName)
        val candidate = match?.groupValues?.getOrNull(1)?.toIntOrNull()
        return if (candidate != null && candidate in 1..114) candidate else fallback
    }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }

    private fun extractDurationMs(filePath: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(filePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun computeStorageStats(): StorageStats {
        val downloadedDir = File(context.filesDir, "downloaded_audio")
        val importedDir = File(context.filesDir, "imported_audio")
        val extractedDir = File(context.filesDir, "extracted_audio")
        return StorageStats(
            downloadedBytes = dirSize(downloadedDir),
            importedBytes = dirSize(importedDir),
            extractedBytes = dirSize(extractedDir)
        )
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}

data class StorageStats(
    val downloadedBytes: Long = 0L,
    val importedBytes: Long = 0L,
    val extractedBytes: Long = 0L
) {
    val totalBytes: Long get() = downloadedBytes + importedBytes + extractedBytes
}
