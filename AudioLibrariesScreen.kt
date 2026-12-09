package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.AudioLanguage
import com.example.data.local.AudioTrackEntity
import com.example.data.local.ReleaseMetadataEntity
import com.example.data.repository.StorageStats
import com.example.player.formatDurationMs
import com.example.player.formatFileSize
import com.example.ui.theme.LocalSQuranColors
import com.example.worker.DownloadProgressItem

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BuiltInLibraryScreen(
    builtInTracks: List<AudioTrackEntity>,
    releaseMetadata: ReleaseMetadataEntity?,
    activeDownloads: Map<String, DownloadProgressItem>,
    currentlyPlayingId: String?,
    onBack: () -> Unit,
    onPlayTrack: (AudioTrackEntity, List<AudioTrackEntity>) -> Unit,
    onDownloadTrack: (AudioTrackEntity) -> Unit,
    onDownloadAllAvailable: () -> Unit,
    onOpenFullPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extra = LocalSQuranColors.current
    var selectedLangFilter by remember { mutableStateOf<String?>(null) }

    val filteredTracks = remember(builtInTracks, selectedLangFilter) {
        if (selectedLangFilter == null) builtInTracks
        else builtInTracks.filter { it.language == selectedLangFilter }
    }

    Scaffold(
        modifier = modifier.testTag("built_in_library_screen"),
        topBar = {
            TopAppBar(
                title = { Text("Built-in Audio Library") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Administrator APK Release Catalogue",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Audio Library v${releaseMetadata?.audioLibraryVersion ?: "1.0.0"} • Released ${releaseMetadata?.releaseDate ?: ""}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Quran recitations and Twi translations are published online by the SQuranTwi administrator. Play them instantly, or save them for offline listening.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = extra.textSecondary
                        )
                        if (builtInTracks.any { it.isAvailable && it.localFilePath == null }) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = onDownloadAllAvailable,
                                modifier = Modifier.testTag("download_all_available_button")
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save All Available Offline")
                            }
                        }
                    }
                }
            }

            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedLangFilter == null,
                        onClick = { selectedLangFilter = null },
                        label = { Text("All (${builtInTracks.size})") }
                    )
                    FilterChip(
                        selected = selectedLangFilter == AudioLanguage.TWI.name,
                        onClick = { selectedLangFilter = AudioLanguage.TWI.name },
                        label = { Text("Twi") }
                    )
                    FilterChip(
                        selected = selectedLangFilter == AudioLanguage.ARABIC.name,
                        onClick = { selectedLangFilter = AudioLanguage.ARABIC.name },
                        label = { Text("Arabic") }
                    )
                }
            }

            if (filteredTracks.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Filled.LibraryMusic,
                                contentDescription = null,
                                tint = extra.textSecondary,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "No Built-in Audio Packaged Yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "This release includes the complete 114-Surah & 30-Juz offline catalogue and audio infrastructure. When the administrator packages recordings into app/src/main/assets/audio/ and publishes an updated APK, they appear here automatically.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = extra.textSecondary
                            )
                        }
                    }
                }
            } else {
                items(filteredTracks, key = { it.id }) { track ->
                    AudioTrackCard(
                        track = track,
                        downloadProgress = activeDownloads[track.id],
                        isPlayingThis = currentlyPlayingId == track.id,
                        onPlay = {
                            onPlayTrack(track, filteredTracks.filter { it.isAvailable })
                            onOpenFullPlayer()
                        },
                        onDownload = { onDownloadTrack(track) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadedLibraryScreen(
    downloadedTracks: List<AudioTrackEntity>,
    storageStats: StorageStats,
    confirmDelete: Boolean,
    onBack: () -> Unit,
    onPlayTrack: (AudioTrackEntity, List<AudioTrackEntity>) -> Unit,
    onDeleteTrack: (AudioTrackEntity) -> Unit,
    onImportLocalPack: (Uri) -> Unit,
    onOpenFullPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extra = LocalSQuranColors.current
    var pendingDeleteTrack by remember { mutableStateOf<AudioTrackEntity?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportLocalPack(uri)
    }

    Scaffold(
        modifier = modifier.testTag("downloaded_library_screen"),
        topBar = {
            TopAppBar(
                title = { Text("Downloaded Audio Library") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Offline Storage Usage", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            text = "Downloaded: ${formatFileSize(storageStats.downloadedBytes)} • Local Imports: ${formatFileSize(storageStats.importedBytes)} • Saved A-B Clips: ${formatFileSize(storageStats.extractedBytes)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = extra.textSecondary
                        )
                        Text(
                            text = "Total App Audio Storage: ${formatFileSize(storageStats.totalBytes)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = extra.emerald
                        )
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("audio/*", "application/zip")) },
                            modifier = Modifier.testTag("import_offline_pack_button")
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import Offline Audio / Pack (.zip, .mp3, .m4a)")
                        }
                    }
                }
            }

            if (downloadedTracks.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Text(
                                text = "No Downloaded Recordings Yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Save recordings from a Surah page or import an official SQuranTwi offline audio pack from your device to manage and listen here anytime.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = extra.textSecondary
                            )
                        }
                    }
                }
            } else {
                items(downloadedTracks, key = { it.id }) { track ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Surah ${track.surahName} — ${track.title}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${track.language} • ${track.reciterOrTranslator} • ${track.format}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = extra.textSecondary
                                    )
                                    Text(
                                        text = "${formatDurationMs(track.durationMs)} • ${formatFileSize(track.fileSizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extra.textSecondary
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = extra.emeraldContainer
                                ) {
                                    Text(
                                        text = if (track.sourceType == "IMPORTED") "Imported" else "Downloaded",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extra.emerald,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            HorizontalDivider(color = extra.divider)
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = {
                                        if (confirmDelete) pendingDeleteTrack = track
                                        else onDeleteTrack(track)
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("delete_download_${track.id}")
                                ) {
                                    Icon(
                                        Icons.Filled.DeleteOutline,
                                        contentDescription = "Delete downloaded audio",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Button(
                                    onClick = {
                                        onPlayTrack(track, downloadedTracks)
                                        onOpenFullPlayer()
                                    }
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Play Offline")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeleteTrack?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTrack = null },
            title = { Text("Delete Downloaded Audio?") },
            text = { Text("Remove \"${target.title}\" from your downloaded device storage?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteTrack(target)
                    pendingDeleteTrack = null
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTrack = null }) { Text("Cancel") }
            }
        )
    }
}
