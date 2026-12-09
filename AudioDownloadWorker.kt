package com.example.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.local.QuranDatabase
import com.example.data.repository.QuranRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Packages/downloads built-in APK audio recordings into persistent device-local storage
 * via WorkManager with live progress and duplicate prevention.
 */
class AudioDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val trackId = inputData.getString(KEY_TRACK_ID) ?: return@withContext Result.failure()
        val database = QuranDatabase.getInstance(applicationContext)
        val repository = QuranRepository(applicationContext, database)
        val track = repository.getTrackById(trackId) ?: return@withContext Result.failure()

        // Avoid duplicate downloads
        track.localFilePath?.let { existingPath ->
            val existing = File(existingPath)
            if (existing.exists() && existing.length() > 0L) {
                setProgress(workDataOf(KEY_PROGRESS to 100))
                return@withContext Result.success(workDataOf(KEY_OUTPUT_PATH to existingPath))
            }
        }

        val downloadDir = File(applicationContext.filesDir, "downloaded_audio").apply { mkdirs() }
        val ext = track.format.lowercase().ifBlank { "mp3" }
        val destFile = File(downloadDir, "${track.id}.$ext")

        // Online library track: download from the internet into app storage.
        val remoteUrl = track.remoteUrl
        if (remoteUrl != null) {
            return@withContext downloadFromInternet(remoteUrl, destFile, track.id, track.fileSizeBytes, repository)
        }

        val assetPath = track.assetPath ?: return@withContext Result.failure()

        return@withContext try {
            val totalBytes = track.fileSizeBytes.coerceAtLeast(1L)
            applicationContext.assets.open(assetPath).use { input ->
                destFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var copied = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        val pct = ((copied * 100) / totalBytes).toInt().coerceIn(0, 99)
                        setProgress(workDataOf(KEY_PROGRESS to pct))
                    }
                }
            }
            repository.markTrackDownloaded(track.id, destFile.absolutePath)
            setProgress(workDataOf(KEY_PROGRESS to 100))
            Result.success(workDataOf(KEY_OUTPUT_PATH to destFile.absolutePath))
        } catch (_: Exception) {
            runCatching { destFile.delete() }
            Result.failure()
        }
    }

    private suspend fun downloadFromInternet(
        url: String,
        destFile: File,
        trackId: String,
        expectedBytes: Long,
        repository: QuranRepository
    ): Result {
        val partFile = File(destFile.parentFile, destFile.name + ".part")
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                requestMethod = "GET"
                instanceFollowRedirects = true
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                // 4xx means the file link is wrong: retrying will not help. 5xx may be temporary.
                return if (code in 500..599 && runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
            }
            val totalBytes = connection.contentLengthLong.takeIf { it > 0L }
                ?: expectedBytes.coerceAtLeast(1L)

            connection.inputStream.use { input ->
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var copied = 0L
                    var lastPct = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        val pct = ((copied * 100) / totalBytes).toInt().coerceIn(0, 99)
                        if (pct != lastPct) {
                            lastPct = pct
                            setProgress(workDataOf(KEY_PROGRESS to pct))
                        }
                    }
                }
            }
            if (partFile.length() <= 0L) {
                partFile.delete()
                return Result.failure()
            }
            if (destFile.exists()) destFile.delete()
            if (!partFile.renameTo(destFile)) {
                partFile.copyTo(destFile, overwrite = true)
                partFile.delete()
            }
            repository.markTrackDownloaded(trackId, destFile.absolutePath)
            setProgress(workDataOf(KEY_PROGRESS to 100))
            Result.success(workDataOf(KEY_OUTPUT_PATH to destFile.absolutePath))
        } catch (_: IOException) {
            // Network dropped mid-download: clean the partial file and try again automatically.
            runCatching { partFile.delete() }
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        } catch (_: Exception) {
            runCatching { partFile.delete() }
            Result.failure()
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        const val MAX_RETRIES = 5
        const val KEY_TRACK_ID = "track_id"
        const val KEY_PROGRESS = "progress"
        const val KEY_OUTPUT_PATH = "output_path"
        const val WORK_TAG = "squrantwi_audio_download"
    }
}

data class DownloadProgressItem(
    val trackId: String,
    val progressPercent: Int,
    val isRunning: Boolean
)

class OfflineDownloadCoordinator(private val context: Context) {

    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    fun enqueueDownload(trackId: String) {
        val request = OneTimeWorkRequestBuilder<AudioDownloadWorker>()
            .setInputData(workDataOf(AudioDownloadWorker.KEY_TRACK_ID to trackId))
            .addTag(AudioDownloadWorker.WORK_TAG)
            .addTag(trackId)
            // Wait for an internet connection before downloading from the online library.
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()

        workManager.enqueueUniqueWork(
            "download_$trackId",
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun observeActiveDownloads(): Flow<Map<String, DownloadProgressItem>> {
        return workManager.getWorkInfosByTagFlow(AudioDownloadWorker.WORK_TAG).map { infos ->
            val map = mutableMapOf<String, DownloadProgressItem>()
            for (info in infos) {
                if (info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED) {
                    val trackId = info.tags.firstOrNull {
                        it != AudioDownloadWorker.WORK_TAG && !it.contains('.')
                    } ?: continue
                    val pct = info.progress.getInt(AudioDownloadWorker.KEY_PROGRESS, 0)
                    map[trackId] = DownloadProgressItem(
                        trackId = trackId,
                        progressPercent = pct,
                        isRunning = info.state == WorkInfo.State.RUNNING
                    )
                }
            }
            map
        }
    }
}
