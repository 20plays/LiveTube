package com.livetube.player.download

import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.livetube.player.R
import com.livetube.player.extractor.StreamResolver
import com.livetube.player.playback.LiveStatusChangedException
import com.livetube.player.playback.TrackSource
import com.livetube.player.playback.UnplayableException
import com.livetube.player.util.Http
import com.livetube.player.util.Prefs
import com.livetube.player.util.sanitizeFilename
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Downloads one video, or just its audio, to the Downloads folder. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val title = inputData.getString(KEY_TITLE).orEmpty()
    private val notificationId = id.hashCode()
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private var lastUpdate = 0L

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foregroundInfo(applicationContext.getString(R.string.download_preparing), percent = null)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val videoId = inputData.getString(KEY_VIDEO_ID) ?: return@withContext Result.failure()
        val audioOnly = inputData.getBoolean(KEY_AUDIO_ONLY, false)
        val workFolder = File(applicationContext.cacheDir, "downloads/$id")
        try {
            showInForeground()
            workFolder.mkdirs()
            val uri = download(videoId, audioOnly, workFolder)
            showResult(applicationContext.getString(R.string.download_done), uri, audioOnly)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("LiveTube", "Download failed", e)
            showResult(messageFor(e), uri = null, audioOnly)
            Result.failure()
        } finally {
            workFolder.deleteRecursively()
        }
    }

    private suspend fun download(videoId: String, audioOnly: Boolean, folder: File): Uri? {
        val maxHeight = Prefs.settings.value.maxVideoHeight
        val audio = TrackSource(videoId, StreamResolver.shared) { it.bestAudio(mp4Only = true) }
        val video = TrackSource(videoId, StreamResolver.shared) {
            it.bestVideo(maxHeight, h264Only = true)
        }
        val sources = if (audioOnly) listOf(audio) else listOf(video, audio)

        val downloader = TrackDownloader(Http.client)
        val files = sources.mapIndexed { index, source ->
            File(folder, "track$index").also { file ->
                downloader.download(source, file) { saved, total ->
                    // The picture is nearly all of the data, so it gets nearly all of the bar.
                    val share = saved.toDouble() / total
                    val overall = when {
                        audioOnly -> share
                        index == 0 -> share * 0.9
                        else -> 0.9 + share * 0.1
                    }
                    showProgress((overall * 100).toInt())
                }
            }
        }

        notifications.notify(
            notificationId,
            progressNotification(applicationContext.getString(R.string.download_finishing), null),
        )
        val merged = File(folder, "merged")
        Muxer.mux(files, merged, isCancelled = { isStopped })
        if (isStopped) throw CancellationException()
        files.forEach { it.delete() }

        val extension = if (audioOnly) "m4a" else "mp4"
        return DownloadsFolder.save(
            applicationContext,
            merged,
            "${sanitizeFilename(title)}.$extension",
            mimeType(audioOnly),
        )
    }

    private fun mimeType(audioOnly: Boolean) = if (audioOnly) "audio/mp4" else "video/mp4"

    private fun messageFor(e: Exception): String = when (e) {
        is LiveStatusChangedException -> applicationContext.getString(R.string.download_live)
        is UnplayableException -> e.message
        else -> null
    } ?: applicationContext.getString(R.string.download_failed)

    // --- Notifications ---

    private suspend fun showInForeground() {
        notifications.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.channel_downloads),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        try {
            setForeground(getForegroundInfo())
        } catch (e: IllegalStateException) {
            // The app went to the background first. The download still runs, with less priority.
            Log.i("LiveTube", "Downloading without a foreground service", e)
        }
    }

    private fun showProgress(percent: Int) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastUpdate < 1_000) return // Android drops updates that come any faster.
        lastUpdate = now
        notifications.notify(notificationId, progressNotification("$percent%", percent))
    }

    private fun foregroundInfo(text: String, percent: Int?): ForegroundInfo {
        val notification = progressNotification(text, percent)
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun progressNotification(text: String, percent: Int?): Notification =
        NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                R.drawable.ic_close,
                applicationContext.getString(R.string.cancel),
                WorkManager.getInstance(applicationContext).createCancelPendingIntent(id),
            )
            .build()

    private fun showResult(text: String, uri: Uri?, audioOnly: Boolean) {
        val open = if (uri != null) {
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mimeType(audioOnly))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        notifications.notify(
            // Not the progress notification's ID: that one is removed along with the worker.
            notificationId + 1,
            NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        applicationContext,
                        notificationId,
                        open,
                        PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
                .build(),
        )
    }

    companion object {
        private const val CHANNEL_ID = "downloads"
        private const val KEY_VIDEO_ID = "videoId"
        private const val KEY_TITLE = "title"
        private const val KEY_AUDIO_ONLY = "audioOnly"

        fun enqueue(context: Context, videoId: String, title: String, audioOnly: Boolean) {
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(
                    workDataOf(
                        KEY_VIDEO_ID to videoId,
                        KEY_TITLE to title,
                        KEY_AUDIO_ONLY to audioOnly,
                    ),
                )
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                )
                .build()
            // KEEP ignores a second tap while the same download is still running.
            WorkManager.getInstance(context)
                .enqueueUniqueWork("$videoId:$audioOnly", ExistingWorkPolicy.KEEP, request)
        }
    }
}
