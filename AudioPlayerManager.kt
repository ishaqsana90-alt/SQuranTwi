package com.example.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.local.AudioTrackEntity
import com.example.data.local.ExtractedAudioEntity
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.QuranRepository
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlayerUiState(
    val currentTrack: AudioTrackEntity? = null,
    val activeExtractTitle: String? = null,
    val queue: List<AudioTrackEntity> = emptyList(),
    val currentQueueIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val volume: Float = 1.0f,
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
    val isAbRepeatEnabled: Boolean = false,
    val abValidationMessage: String? = null,
    val playbackError: String? = null
) {
    val hasActiveMedia: Boolean get() = currentTrack != null || activeExtractTitle != null
    val hasValidAbRange: Boolean
        get() = pointAMs != null && pointBMs != null && pointBMs > pointAMs
}

class AudioPlayerManager(
    private val context: Context,
    private val repository: QuranRepository,
    private val preferencesRepository: UserPreferencesRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var progressPollingJob: Job? = null
    private var lastHistoryPersistMs: Long = 0L

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    val speedOptions: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

    init {
        scope.launch {
            val prefs = preferencesRepository.preferencesFlow.first()
            _state.update { it.copy(playbackSpeed = prefs.defaultPlaybackSpeed) }
        }
    }

    fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                val controller = future.get()
                mediaController = controller
                attachListener(controller)
                controller.setPlaybackSpeed(_state.value.playbackSpeed)
                controller.volume = _state.value.volume
            } catch (e: Exception) {
                _state.update { it.copy(playbackError = "Unable to connect audio service: ${e.message}") }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun disconnect() {
        progressPollingJob?.cancel()
        persistCurrentProgress(force = true)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
    }

    private fun attachListener(controller: MediaController) {
        controller.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) {
                    startProgressPolling()
                } else {
                    progressPollingJob?.cancel()
                    persistCurrentProgress(force = true)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = controller.duration.takeIf { it > 0L } ?: _state.value.durationMs
                _state.update {
                    it.copy(
                        isBuffering = playbackState == Player.STATE_BUFFERING,
                        durationMs = dur
                    )
                }
                if (playbackState == Player.STATE_ENDED) {
                    val current = _state.value
                    if (current.isAbRepeatEnabled && current.hasValidAbRange) {
                        controller.seekTo(current.pointAMs!!)
                        controller.play()
                    } else {
                        persistCurrentProgress(force = true)
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                _state.update {
                    it.copy(
                        isPlaying = false,
                        playbackError = error.localizedMessage ?: "Audio playback error"
                    )
                }
            }
        })
    }

    fun playTrack(
        track: AudioTrackEntity,
        queue: List<AudioTrackEntity> = listOf(track),
        resumeFromSavedPosition: Boolean = true,
        explicitStartMs: Long? = null
    ) {
        if (!track.isAvailable && track.localFilePath == null && track.assetPath == null && track.remoteUrl == null) {
            _state.update {
                it.copy(playbackError = "This recording is not yet included in this release.")
            }
            return
        }
        val uri = resolvePlayableUri(track)
        if (uri == null) {
            _state.update {
                it.copy(playbackError = "Audio file could not be located on device.")
            }
            return
        }

        connect()
        scope.launch {
            val prefs = preferencesRepository.preferencesFlow.first()
            val savedHistory = if (resumeFromSavedPosition && prefs.autoResumeLastPosition) {
                repository.getHistoryForAudio(track.id)
            } else null

            val startPos = explicitStartMs
                ?: savedHistory?.lastPositionMs?.takeIf {
                    it > 1000L && (savedHistory.durationMs <= 0L || it < savedHistory.durationMs - 2000L)
                }
                ?: 0L

            val queueIndex = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
            _state.update {
                it.copy(
                    currentTrack = track,
                    activeExtractTitle = null,
                    queue = if (queue.isEmpty()) listOf(track) else queue,
                    currentQueueIndex = queueIndex,
                    positionMs = startPos,
                    durationMs = track.durationMs,
                    pointAMs = null,
                    pointBMs = null,
                    isAbRepeatEnabled = false,
                    abValidationMessage = null,
                    playbackError = null
                )
            }

            val controller = awaitController() ?: return@launch
            val mediaItem = MediaItem.Builder()
                .setMediaId(track.id)
                .setUri(uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setSubtitle("${track.surahName} • ${track.reciterOrTranslator}")
                        .setArtist(track.reciterOrTranslator)
                        .setAlbumTitle("SQuranTwi — ${track.surahName}")
                        .build()
                )
                .build()

            controller.setMediaItem(mediaItem, startPos)
            controller.setPlaybackSpeed(_state.value.playbackSpeed)
            controller.volume = _state.value.volume
            controller.prepare()
            controller.play()

            preferencesRepository.setLastPlayedAudioId(track.id)
            repository.recordListeningProgress(track, startPos, track.durationMs)
        }
    }

    fun playExtractedClip(extract: ExtractedAudioEntity) {
        val uri = when {
            File(extract.filePath).exists() -> Uri.fromFile(File(extract.filePath))
            extract.safUri != null -> Uri.parse(extract.safUri)
            else -> null
        } ?: run {
            _state.update { it.copy(playbackError = "Extracted audio file no longer exists.") }
            return
        }

        connect()
        scope.launch {
            val pseudoTrack = AudioTrackEntity(
                id = "extract_${extract.id}",
                surahNumber = extract.surahNumber,
                surahName = extract.surahName,
                juzNumber = 1,
                title = extract.title,
                description = "Saved A-B Audio Clip",
                language = "A-B Clip",
                reciterOrTranslator = "Saved Offline Extract",
                durationMs = extract.durationMs,
                localFilePath = extract.filePath,
                format = extract.format,
                fileSizeBytes = extract.fileSizeBytes,
                sourceType = "EXTRACTED",
                isAvailable = true,
                libraryVersion = "local"
            )
            _state.update {
                it.copy(
                    currentTrack = pseudoTrack,
                    activeExtractTitle = extract.title,
                    queue = listOf(pseudoTrack),
                    currentQueueIndex = 0,
                    positionMs = 0L,
                    durationMs = extract.durationMs,
                    pointAMs = null,
                    pointBMs = null,
                    isAbRepeatEnabled = false,
                    abValidationMessage = null,
                    playbackError = null
                )
            }
            val controller = awaitController() ?: return@launch
            val mediaItem = MediaItem.Builder()
                .setMediaId(pseudoTrack.id)
                .setUri(uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(extract.title)
                        .setArtist("SQuranTwi Clip • ${extract.surahName}")
                        .build()
                )
                .build()
            controller.setMediaItem(mediaItem, 0L)
            controller.setPlaybackSpeed(_state.value.playbackSpeed)
            controller.volume = _state.value.volume
            controller.prepare()
            controller.play()
        }
    }

    private suspend fun awaitController(): MediaController? {
        mediaController?.let { return it }
        repeat(25) {
            delay(100)
            mediaController?.let { return it }
        }
        return null
    }

    fun resolvePlayableUri(track: AudioTrackEntity): Uri? {
        track.localFilePath?.let { path ->
            val file = File(path)
            if (file.exists() && file.length() > 0L) {
                return Uri.fromFile(file)
            }
        }
        track.assetPath?.let { asset ->
            return Uri.parse("asset:///$asset")
        }
        // Not saved offline yet: stream it from the online library.
        track.remoteUrl?.let { url ->
            return Uri.parse(url)
        }
        return null
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            controller.pause()
        } else {
            if (controller.playbackState == Player.STATE_ENDED) {
                controller.seekTo(0L)
            }
            controller.play()
        }
    }

    fun stopPlayback() {
        persistCurrentProgress(force = true)
        mediaController?.apply {
            pause()
            seekTo(0L)
            stop()
        }
        _state.update {
            it.copy(
                isPlaying = false,
                positionMs = 0L,
                isAbRepeatEnabled = false
            )
        }
    }

    fun clearActivePlayer() {
        stopPlayback()
        _state.update { PlayerUiState(playbackSpeed = it.playbackSpeed, volume = it.volume) }
    }

    fun seekTo(positionMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        mediaController?.seekTo(safePos)
        _state.update { it.copy(positionMs = safePos) }
    }

    fun playNext() {
        val current = _state.value
        val availableQueue = current.queue.filter { it.isAvailable || it.localFilePath != null }
        val idx = availableQueue.indexOfFirst { it.id == current.currentTrack?.id }
        if (idx in 0 until availableQueue.lastIndex) {
            playTrack(availableQueue[idx + 1], current.queue, resumeFromSavedPosition = false)
        }
    }

    fun playPrevious() {
        val current = _state.value
        if (current.positionMs > 4000L) {
            seekTo(0L)
            return
        }
        val availableQueue = current.queue.filter { it.isAvailable || it.localFilePath != null }
        val idx = availableQueue.indexOfFirst { it.id == current.currentTrack?.id }
        if (idx > 0) {
            playTrack(availableQueue[idx - 1], current.queue, resumeFromSavedPosition = false)
        } else {
            seekTo(0L)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        mediaController?.setPlaybackSpeed(clamped)
        _state.update { it.copy(playbackSpeed = clamped) }
        scope.launch { preferencesRepository.setDefaultSpeed(clamped) }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        mediaController?.volume = clamped
        _state.update { it.copy(volume = clamped) }
    }

    fun markPointA() {
        val currentPos = mediaController?.currentPosition ?: _state.value.positionMs
        _state.update { state ->
            val existingB = state.pointBMs
            if (existingB != null && existingB <= currentPos) {
                state.copy(
                    pointAMs = currentPos,
                    pointBMs = null,
                    isAbRepeatEnabled = false,
                    abValidationMessage = "Point A updated. Now press B at a later time."
                )
            } else {
                state.copy(pointAMs = currentPos, abValidationMessage = null)
            }
        }
    }

    fun markPointB() {
        val currentPos = mediaController?.currentPosition ?: _state.value.positionMs
        val pointA = _state.value.pointAMs
        if (pointA == null) {
            _state.update {
                it.copy(abValidationMessage = "Please press A first to mark the start point.")
            }
            return
        }
        if (currentPos <= pointA) {
            _state.update {
                it.copy(abValidationMessage = "Point B must be later than Point A.")
            }
            return
        }
        _state.update {
            it.copy(
                pointBMs = currentPos,
                isAbRepeatEnabled = true,
                abValidationMessage = null
            )
        }
        mediaController?.seekTo(pointA)
    }

    fun toggleAbRepeat(enabled: Boolean) {
        val current = _state.value
        if (enabled && !current.hasValidAbRange) {
            _state.update {
                it.copy(abValidationMessage = "Set both A and B (with B after A) to enable repeat.")
            }
            return
        }
        _state.update { it.copy(isAbRepeatEnabled = enabled, abValidationMessage = null) }
        if (enabled) {
            val a = current.pointAMs!!
            val b = current.pointBMs!!
            if (current.positionMs < a || current.positionMs >= b) {
                seekTo(a)
            }
        }
    }

    fun clearAbSelection() {
        _state.update {
            it.copy(
                pointAMs = null,
                pointBMs = null,
                isAbRepeatEnabled = false,
                abValidationMessage = null
            )
        }
    }

    fun dismissError() {
        _state.update { it.copy(playbackError = null, abValidationMessage = null) }
    }

    private fun startProgressPolling() {
        progressPollingJob?.cancel()
        progressPollingJob = scope.launch {
            while (isActive) {
                val controller = mediaController
                if (controller != null && controller.isPlaying) {
                    val pos = controller.currentPosition
                    val dur = controller.duration.takeIf { it > 0L } ?: _state.value.durationMs
                    val st = _state.value

                    // Enforce A-B Repeat loop
                    if (st.isAbRepeatEnabled && st.pointAMs != null && st.pointBMs != null &&
                        st.pointBMs > st.pointAMs && pos >= st.pointBMs
                    ) {
                        controller.seekTo(st.pointAMs)
                        _state.update { it.copy(positionMs = st.pointAMs, durationMs = dur) }
                    } else {
                        _state.update { it.copy(positionMs = pos, durationMs = dur) }
                    }

                    val now = System.currentTimeMillis()
                    if (now - lastHistoryPersistMs > 3000L) {
                        lastHistoryPersistMs = now
                        persistCurrentProgress(force = false)
                    }
                }
                delay(150L)
            }
        }
    }

    private fun persistCurrentProgress(force: Boolean) {
        val st = _state.value
        val track = st.currentTrack ?: return
        if (track.sourceType == "EXTRACTED") return
        if (!force && !st.isPlaying) return
        val pos = mediaController?.currentPosition ?: st.positionMs
        val dur = mediaController?.duration?.takeIf { it > 0L } ?: st.durationMs
        scope.launch {
            repository.recordListeningProgress(track, pos, dur)
        }
    }
}
