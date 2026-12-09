package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.SQuranTwiApp
import com.example.data.local.AudioLanguage
import com.example.data.local.AudioTrackEntity
import com.example.data.local.ExtractedAudioEntity
import com.example.data.local.JuzEntity
import com.example.data.local.ListeningHistoryEntity
import com.example.data.local.ReleaseMetadataEntity
import com.example.data.local.SurahEntity
import com.example.data.preferences.UserPreferences
import com.example.data.repository.StorageStats
import com.example.player.ExtractionRequest
import com.example.player.ExtractionResult
import com.example.player.PlayerUiState
import com.example.worker.DownloadProgressItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface QuranIndexItem {
    data class JuzHeader(val juz: JuzEntity) : QuranIndexItem
    data class SurahRow(
        val surah: SurahEntity,
        val availableAudioCount: Int,
        val hasTwiAudio: Boolean
    ) : QuranIndexItem
}

data class ExtractionUiState(
    val isExtracting: Boolean = false,
    val progress: Float = 0f,
    val successExtract: ExtractedAudioEntity? = null,
    val errorMessage: String? = null
)

data class SearchResults(
    val query: String = "",
    val surahs: List<SurahEntity> = emptyList(),
    val juzList: List<JuzEntity> = emptyList(),
    val tracks: List<AudioTrackEntity> = emptyList()
) {
    val isEmpty: Boolean get() = surahs.isEmpty() && juzList.isEmpty() && tracks.isEmpty()
}

class SQuranViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SQuranTwiApp
    private val repository = app.repository
    private val preferencesRepo = app.preferencesRepository
    val playerManager = app.playerManager
    val extractorEngine = app.extractorEngine
    private val downloadCoordinator = app.downloadCoordinator

    private val _selectedTab = MutableStateFlow(0) // 0=SURAHS, 1=JUZ', 2=HISTORY
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isSearchActive = MutableStateFlow(false)
    val isSearchActive: StateFlow<Boolean> = _isSearchActive.asStateFlow()

    private val _storageStats = MutableStateFlow(StorageStats())
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    private val _extractionState = MutableStateFlow(ExtractionUiState())
    val extractionState: StateFlow<ExtractionUiState> = _extractionState.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    val playerState: StateFlow<PlayerUiState> = playerManager.state

    val surahs: StateFlow<List<SurahEntity>> = repository.surahsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val juzList: StateFlow<List<JuzEntity>> = repository.juzFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTracks: StateFlow<List<AudioTrackEntity>> = repository.allTracksFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val builtInTracks: StateFlow<List<AudioTrackEntity>> = repository.builtInTracksFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadedTracks: StateFlow<List<AudioTrackEntity>> = repository.downloadedTracksFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val historyList: StateFlow<List<ListeningHistoryEntity>> = repository.historyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val extractedClips: StateFlow<List<ExtractedAudioEntity>> = repository.extractedAudioFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val releaseMetadata: StateFlow<ReleaseMetadataEntity?> = repository.releaseMetadataFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val preferences: StateFlow<UserPreferences> = preferencesRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    val activeDownloads: StateFlow<Map<String, DownloadProgressItem>> =
        downloadCoordinator.observeActiveDownloads()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /**
     * Interleaves all 30 Juz headers and 114 Surahs in exact Mushaf page order
     * so Juz' 1..30 appear at their accurate page positions just like the reference UI.
     */
    val quranIndexItems: StateFlow<List<QuranIndexItem>> = combine(
        surahs,
        juzList,
        allTracks
    ) { surahItems, juzItems, tracks ->
        val tracksBySurah = tracks.filter { it.isAvailable }.groupBy { it.surahNumber }

        data class SortableNode(
            val page: Int,
            val orderPriority: Int, // 0 = Juz header first on tie, 1 = Surah row
            val subNumber: Int,
            val item: QuranIndexItem
        )

        val combined = mutableListOf<SortableNode>()
        juzItems.forEach { juz ->
            combined.add(
                SortableNode(
                    page = juz.startPage,
                    orderPriority = 0,
                    subNumber = juz.number,
                    item = QuranIndexItem.JuzHeader(juz)
                )
            )
        }
        surahItems.forEach { surah ->
            val available = tracksBySurah[surah.number].orEmpty()
            combined.add(
                SortableNode(
                    page = surah.startPage,
                    orderPriority = 1,
                    subNumber = surah.number,
                    item = QuranIndexItem.SurahRow(
                        surah = surah,
                        availableAudioCount = available.size,
                        hasTwiAudio = available.any {
                            it.language == AudioLanguage.TWI.name ||
                                it.language == AudioLanguage.COMBINED.name
                        }
                    )
                )
            )
        }
        combined
            .sortedWith(compareBy<SortableNode> { it.page }.thenBy { it.orderPriority }.thenBy { it.subNumber })
            .map { it.item }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val searchResults: StateFlow<SearchResults> = combine(
        _searchQuery,
        surahs,
        juzList,
        allTracks
    ) { rawQuery, surahItems, juzItems, tracks ->
        val q = rawQuery.trim()
        if (q.isEmpty()) {
            SearchResults()
        } else {
            val lower = q.lowercase()
            val numQuery = q.toIntOrNull()

            val matchedSurahs = surahItems.filter { s ->
                (numQuery != null && s.number == numQuery) ||
                    s.nameTransliteration.lowercase().contains(lower) ||
                    s.nameEnglish.lowercase().contains(lower) ||
                    s.nameArabic.contains(q) ||
                    s.revelationType.lowercase().contains(lower)
            }

            val matchedJuz = juzItems.filter { j ->
                (numQuery != null && j.number == numQuery) ||
                    "juz $numQuery".equals(lower, ignoreCase = true) ||
                    "juz' ${j.number}".lowercase().contains(lower) ||
                    j.nameTransliteration.lowercase().contains(lower) ||
                    j.nameArabic.contains(q)
            }

            val matchedTracks = tracks.filter { t ->
                t.title.lowercase().contains(lower) ||
                    t.reciterOrTranslator.lowercase().contains(lower) ||
                    t.surahName.lowercase().contains(lower) ||
                    t.language.lowercase().contains(lower) ||
                    (numQuery != null && (t.surahNumber == numQuery || t.juzNumber == numQuery))
            }

            SearchResults(
                query = q,
                surahs = matchedSurahs,
                juzList = matchedJuz,
                tracks = matchedTracks
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchResults())

    init {
        viewModelScope.launch {
            repository.ensureInitialized()
            refreshStorageStats()
            // Fetch the latest online audio list (silently skipped when offline).
            repository.refreshRemoteCatalog()
        }
    }

    fun selectTab(index: Int) {
        _selectedTab.value = index.coerceIn(0, 2)
    }

    fun setSearchActive(active: Boolean) {
        _isSearchActive.value = active
        if (!active) _searchQuery.value = ""
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun observeSurah(surahNumber: Int): Flow<SurahEntity?> = repository.observeSurah(surahNumber)

    fun observeTracksForSurah(surahNumber: Int): Flow<List<AudioTrackEntity>> =
        repository.observeTracksForSurah(surahNumber)

    fun playTrack(track: AudioTrackEntity, queue: List<AudioTrackEntity> = listOf(track), resume: Boolean = true) {
        playerManager.playTrack(track, queue, resumeFromSavedPosition = resume)
    }

    fun resumeFromHistory(entry: ListeningHistoryEntity) {
        viewModelScope.launch {
            val track = repository.getTrackById(entry.audioId)
            if (track != null && (track.isAvailable || track.localFilePath != null)) {
                playerManager.playTrack(
                    track = track,
                    queue = listOf(track),
                    resumeFromSavedPosition = false,
                    explicitStartMs = entry.lastPositionMs
                )
            } else {
                _statusBannerMessage.value = "Audio file for ${entry.audioTitle} is not currently available offline."
            }
        }
    }

    fun replayFromHistory(entry: ListeningHistoryEntity) {
        viewModelScope.launch {
            val track = repository.getTrackById(entry.audioId)
            if (track != null && (track.isAvailable || track.localFilePath != null)) {
                playerManager.playTrack(
                    track = track,
                    queue = listOf(track),
                    resumeFromSavedPosition = false,
                    explicitStartMs = 0L
                )
            } else {
                _statusBannerMessage.value = "Audio file for ${entry.audioTitle} is not currently available offline."
            }
        }
    }

    fun downloadTrack(track: AudioTrackEntity) {
        if ((track.assetPath == null && track.remoteUrl == null) || !track.isAvailable) {
            _statusBannerMessage.value = "This recording is not available yet."
            return
        }
        downloadCoordinator.enqueueDownload(track.id)
        _statusBannerMessage.value = "Saving ${track.title} for offline library…"
    }

    fun downloadAllAvailable() {
        val available = builtInTracks.value.filter { it.isAvailable && (it.assetPath != null || it.remoteUrl != null) && it.localFilePath == null }
        if (available.isEmpty()) {
            _statusBannerMessage.value = "All packaged recordings are already saved locally."
            return
        }
        available.forEach { downloadCoordinator.enqueueDownload(it.id) }
        _statusBannerMessage.value = "Downloading ${available.size} available recording(s)…"
    }

    fun deleteDownloadedTrack(track: AudioTrackEntity) {
        viewModelScope.launch {
            repository.deleteDownloadedTrack(track)
            refreshStorageStats()
            _statusBannerMessage.value = "Removed ${track.title} from downloaded storage."
        }
    }

    fun importLocalAudio(
        uri: Uri,
        surahNumber: Int,
        language: AudioLanguage,
        reciterName: String
    ) {
        viewModelScope.launch {
            val result = repository.importLocalAudioFromUri(uri, surahNumber, language, reciterName)
            result.onSuccess { imported ->
                refreshStorageStats()
                _statusBannerMessage.value = "Imported ${imported.size} offline recording(s) to Downloaded Library."
            }.onFailure { err ->
                _statusBannerMessage.value = err.localizedMessage ?: "Failed to import local audio."
            }
        }
    }

    fun extractAbSelection(
        outputFileName: String,
        outputFormat: String,
        safUri: Uri?
    ) {
        val ps = playerState.value
        val track = ps.currentTrack
        val startMs = ps.pointAMs
        val endMs = ps.pointBMs
        if (track == null || startMs == null || endMs == null || endMs <= startMs) {
            _extractionState.update {
                it.copy(errorMessage = "Please set valid A and B points (B after A) first.")
            }
            return
        }

        viewModelScope.launch {
            _extractionState.value = ExtractionUiState(isExtracting = true, progress = 0.05f)
            val result = extractorEngine.extractAudioClip(
                request = ExtractionRequest(
                    sourceTrack = track,
                    startMs = startMs,
                    endMs = endMs,
                    outputFileName = outputFileName,
                    outputFormat = outputFormat,
                    safDestinationUri = safUri
                ),
                onProgress = { pct ->
                    _extractionState.update { it.copy(progress = pct) }
                }
            )
            when (result) {
                is ExtractionResult.Success -> {
                    val savedId = repository.saveExtractedClip(result.extracted)
                    val savedEntity = result.extracted.copy(id = savedId)
                    refreshStorageStats()
                    _extractionState.value = ExtractionUiState(
                        isExtracting = false,
                        progress = 1.0f,
                        successExtract = savedEntity
                    )
                }
                is ExtractionResult.Error -> {
                    _extractionState.value = ExtractionUiState(
                        isExtracting = false,
                        progress = 0f,
                        errorMessage = result.message
                    )
                }
            }
        }
    }

    fun resetExtractionFeedback() {
        _extractionState.value = ExtractionUiState()
    }

    fun deleteExtractedClip(extract: ExtractedAudioEntity) {
        viewModelScope.launch {
            repository.deleteExtractedClip(extract)
            refreshStorageStats()
        }
    }

    fun removeHistoryEntry(id: Long) {
        viewModelScope.launch { repository.removeHistoryEntry(id) }
    }

    fun clearAllHistory() {
        viewModelScope.launch { repository.clearAllHistory() }
    }

    fun setDefaultSpeed(speed: Float) {
        viewModelScope.launch {
            preferencesRepo.setDefaultSpeed(speed)
            playerManager.setPlaybackSpeed(speed)
        }
    }

    fun setAutoResume(enabled: Boolean) {
        viewModelScope.launch { preferencesRepo.setAutoResume(enabled) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        viewModelScope.launch { preferencesRepo.setKeepScreenOn(enabled) }
    }

    fun setConfirmDelete(enabled: Boolean) {
        viewModelScope.launch { preferencesRepo.setConfirmDelete(enabled) }
    }

    fun refreshStorageStats() {
        _storageStats.value = repository.computeStorageStats()
    }

    fun dismissBanner() {
        _statusBannerMessage.value = null
    }
}
