package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AudioLanguage
import com.example.data.local.AudioTrackEntity
import com.example.data.local.SurahEntity
import com.example.player.formatDurationMs
import com.example.player.formatFileSize
import com.example.ui.theme.AmiriArabic
import com.example.ui.theme.LocalSQuranColors
import com.example.ui.theme.QuranDeepBlue
import com.example.worker.DownloadProgressItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SurahDetailScreen(
    surah: SurahEntity?,
    tracks: List<AudioTrackEntity>,
    activeDownloads: Map<String, DownloadProgressItem>,
    currentlyPlayingId: String?,
    onBack: () -> Unit,
    onPlayTrack: (AudioTrackEntity, List<AudioTrackEntity>) -> Unit,
    onDownloadTrack: (AudioTrackEntity) -> Unit,
    onOpenFullPlayer: () -> Unit,
    onImportLocalAudioForSurah: (Uri, Int, AudioLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    val extra = LocalSQuranColors.current

    val importTwiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && surah != null) {
            onImportLocalAudioForSurah(uri, surah.number, AudioLanguage.TWI)
        }
    }

    val importArabicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && surah != null) {
            onImportLocalAudioForSurah(uri, surah.number, AudioLanguage.ARABIC)
        }
    }

    Scaffold(
        modifier = modifier.testTag("surah_detail_screen"),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = surah?.let { "Surah ${it.nameTransliteration}" } ?: "Surah Details",
                        maxLines = 1
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        if (surah == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = QuranDeepBlue),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = surah.nameArabic,
                            fontFamily = AmiriArabic,
                            fontSize = 34.sp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${surah.number}. Surah ${surah.nameTransliteration}",
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White
                        )
                        Text(
                            text = surah.nameEnglish,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            InfoPill(surah.revelationType)
                            InfoPill("${surah.versesCount} Verses")
                            InfoPill("Page ${surah.startPage}")
                            InfoPill("Juz' ${surah.juzNumbersCsv}")
                        }
                    }
                }
            }

            if (tracks.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("surah_no_audio_card")
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Recordings Pending Administrator Release",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "No built-in Twi translation or Arabic recitation audio file has been packaged for Surah ${surah.nameTransliteration} in this APK release yet. When the administrator publishes updated APK releases or offline audio packs, recordings appear here automatically.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = extra.textSecondary
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Have an official offline audio file on your device?",
                                style = MaterialTheme.typography.labelLarge,
                                color = extra.textPrimary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        importTwiLauncher.launch(arrayOf("audio/*", "application/zip"))
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("import_twi_audio_button")
                                ) {
                                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add Twi Audio", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        importArabicLauncher.launch(arrayOf("audio/*", "application/zip"))
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("import_arabic_audio_button")
                                ) {
                                    Icon(Icons.Filled.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add Recitation", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            } else {
                val grouped = tracks.groupBy { it.language }
                grouped.forEach { (langKey, langTracks) ->
                    val label = runCatching { AudioLanguage.valueOf(langKey).displayLabel }
                        .getOrDefault(langKey)
                    item {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(langTracks, key = { it.id }) { track ->
                        AudioTrackCard(
                            track = track,
                            downloadProgress = activeDownloads[track.id],
                            isPlayingThis = currentlyPlayingId == track.id,
                            onPlay = {
                                onPlayTrack(track, tracks.filter { it.isAvailable || it.localFilePath != null })
                                onOpenFullPlayer()
                            },
                            onDownload = { onDownloadTrack(track) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoPill(text: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = 0.16f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun AudioTrackCard(
    track: AudioTrackEntity,
    downloadProgress: DownloadProgressItem?,
    isPlayingThis: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    val extra = LocalSQuranColors.current
    val isPlayable = track.isAvailable || track.localFilePath != null
    val isDownloaded = track.localFilePath != null

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isPlayingThis) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("track_card_${track.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = extra.textPrimary
                    )
                    Text(
                        text = track.reciterOrTranslator,
                        style = MaterialTheme.typography.bodyMedium,
                        color = extra.textSecondary
                    )
                    if (track.description.isNotBlank()) {
                        Text(
                            text = track.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = extra.textSecondary
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isPlayable) extra.emeraldContainer else MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = if (isPlayable) track.format else "Unavailable",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isPlayable) extra.emerald else extra.textSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = extra.divider)
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isPlayable) {
                        val dur = if (track.durationMs > 0L) formatDurationMs(track.durationMs) else "Ready"
                        "$dur • ${formatFileSize(track.fileSizeBytes)}"
                    } else {
                        "Not yet bundled in this APK"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = extra.textSecondary
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isPlayable && (track.assetPath != null || track.remoteUrl != null)) {
                        if (isDownloaded) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = extra.emeraldContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = "Saved offline",
                                        tint = extra.emerald,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Saved",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extra.emerald
                                    )
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = onDownload,
                                enabled = downloadProgress == null,
                                modifier = Modifier.testTag("download_track_${track.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (downloadProgress != null) "${downloadProgress.progressPercent}%" else "Save Offline")
                            }
                        }
                    }

                    Button(
                        onClick = onPlay,
                        enabled = isPlayable,
                        modifier = Modifier.testTag("play_track_${track.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isPlayingThis) "Open Player" else "Play")
                    }
                }
            }

            if (downloadProgress != null) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { downloadProgress.progressPercent / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
