package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SurahDao {
    @Query("SELECT * FROM surahs ORDER BY number ASC")
    fun observeAllSurahs(): Flow<List<SurahEntity>>

    @Query("SELECT * FROM surahs WHERE number = :number LIMIT 1")
    fun observeSurah(number: Int): Flow<SurahEntity?>

    @Query("SELECT * FROM surahs WHERE number = :number LIMIT 1")
    suspend fun getSurah(number: Int): SurahEntity?

    @Query("SELECT COUNT(*) FROM surahs")
    suspend fun countSurahs(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(surahs: List<SurahEntity>)
}

@Dao
interface JuzDao {
    @Query("SELECT * FROM juz_divisions ORDER BY number ASC")
    fun observeAllJuz(): Flow<List<JuzEntity>>

    @Query("SELECT COUNT(*) FROM juz_divisions")
    suspend fun countJuz(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(juzList: List<JuzEntity>)
}

@Dao
interface AudioTrackDao {
    @Query("SELECT * FROM audio_tracks ORDER BY surahNumber ASC, language ASC, title ASC")
    fun observeAllTracks(): Flow<List<AudioTrackEntity>>

    @Query("SELECT * FROM audio_tracks WHERE surahNumber = :surahNumber ORDER BY language DESC, title ASC")
    fun observeTracksForSurah(surahNumber: Int): Flow<List<AudioTrackEntity>>

    @Query("SELECT * FROM audio_tracks WHERE sourceType = :sourceType ORDER BY surahNumber ASC, title ASC")
    fun observeTracksBySource(sourceType: String): Flow<List<AudioTrackEntity>>

    @Query("SELECT * FROM audio_tracks WHERE localFilePath IS NOT NULL ORDER BY surahNumber ASC, title ASC")
    fun observeDownloadedTracks(): Flow<List<AudioTrackEntity>>

    @Query("SELECT * FROM audio_tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: String): AudioTrackEntity?

    @Query("SELECT * FROM audio_tracks WHERE sourceType = 'BUILT_IN'")
    suspend fun getBuiltInTracks(): List<AudioTrackEntity>

    @Query("SELECT * FROM audio_tracks WHERE localFilePath IS NOT NULL")
    suspend fun getDownloadedTracks(): List<AudioTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: AudioTrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tracks: List<AudioTrackEntity>)

    @Query("UPDATE audio_tracks SET localFilePath = :localFilePath WHERE id = :id")
    suspend fun updateLocalFilePath(id: String, localFilePath: String?)

    @Query("DELETE FROM audio_tracks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM audio_tracks WHERE sourceType = 'BUILT_IN' AND remoteUrl IS NULL AND id NOT IN (:activeIds)")
    suspend fun deleteRemovedBuiltInTracks(activeIds: List<String>)

    @Query("DELETE FROM audio_tracks WHERE sourceType = 'BUILT_IN' AND remoteUrl IS NULL")
    suspend fun deleteAllBuiltInTracks()

    /** Removes online tracks that were taken off the server catalog (never touches ones the user saved offline). */
    @Query("DELETE FROM audio_tracks WHERE remoteUrl IS NOT NULL AND localFilePath IS NULL AND id NOT IN (:activeIds)")
    suspend fun deleteRemovedRemoteTracks(activeIds: List<String>)
}

@Dao
interface ListeningHistoryDao {
    @Query("SELECT * FROM listening_history ORDER BY lastListenedAt DESC")
    fun observeHistory(): Flow<List<ListeningHistoryEntity>>

    @Query("SELECT * FROM listening_history WHERE audioId = :audioId LIMIT 1")
    suspend fun getByAudioId(audioId: String): ListeningHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: ListeningHistoryEntity)

    @Query("UPDATE listening_history SET downloadStatus = :status WHERE audioId = :audioId")
    suspend fun updateDownloadStatus(audioId: String, status: String)

    @Query("DELETE FROM listening_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM listening_history")
    suspend fun clearAll()
}

@Dao
interface ExtractedAudioDao {
    @Query("SELECT * FROM extracted_audio ORDER BY createdAt DESC")
    fun observeAllExtracts(): Flow<List<ExtractedAudioEntity>>

    @Query("SELECT * FROM extracted_audio WHERE id = :id LIMIT 1")
    suspend fun getExtractById(id: Long): ExtractedAudioEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(extract: ExtractedAudioEntity): Long

    @Query("DELETE FROM extracted_audio WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface ReleaseMetadataDao {
    @Query("SELECT * FROM release_metadata WHERE id = 1 LIMIT 1")
    fun observeMetadata(): Flow<ReleaseMetadataEntity?>

    @Query("SELECT * FROM release_metadata WHERE id = 1 LIMIT 1")
    suspend fun getMetadata(): ReleaseMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(metadata: ReleaseMetadataEntity)
}
