package com.arashsajjadi.vocabsprig.download

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.arashsajjadi.vocabsprig.MainActivity
import com.arashsajjadi.vocabsprig.R
import com.arashsajjadi.vocabsprig.VocabSprigApp
import kotlin.coroutines.cancellation.CancellationException

/** Runs one download, showing its progress in a notification while it does. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val manager = NotificationManagerCompat.from(context)

    override suspend fun doWork(): Result {
        val graph = (applicationContext as VocabSprigApp).graph
        val id = inputData.getString(KEY_ID) ?: return problem(DownloadProblem.OTHER)
        val download = graph.downloads.resolve(id) ?: return problem(DownloadProblem.OTHER)
        var done = graph.downloads.job.done(download)
        foreground(id, download, done)
        var shownAt = 0L
        return try {
            graph.downloads.perform(download) { bytes ->
                done = bytes
                val now = SystemClock.elapsedRealtime()
                if (now - shownAt >= PROGRESS_MS || bytes == download.totalBytes) {
                    shownAt = now
                    setProgressAsync(workDataOf(KEY_DONE to bytes))
                    post(notificationId(id), progressNotification(download, bytes))
                }
            }
            if (graph.appVisible) {
                graph.feedback.checkPending()
            } else {
                post(notificationId(id) + 1, finishedNotification(download))
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: DownloadFailure) {
            Log.w(TAG, "Download stopped: ${failure.message}")
            when (failure) {
                is DownloadFailure.Network -> retryOr(MAX_ATTEMPTS, DownloadProblem.NETWORK)
                is DownloadFailure.Corrupt -> retryOr(1, DownloadProblem.CORRUPT)
                is DownloadFailure.Unavailable -> problem(DownloadProblem.UNAVAILABLE)
                is DownloadFailure.NoSpace -> problem(DownloadProblem.NO_SPACE)
            }
        } catch (failure: Exception) {
            Log.w(TAG, "Download failed", failure)
            problem(DownloadProblem.OTHER)
        }
    }

    private suspend fun foreground(id: String, download: Download, done: Long) {
        val notification = progressNotification(download, done)
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId(id), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId(id), notification)
        }
        try {
            setForeground(info)
        } catch (notAllowed: IllegalStateException) {
            // Started again from the background: it runs as ordinary work and resumes if stopped.
            Log.i(TAG, "Running without a foreground service")
        }
    }

    private fun retryOr(attempts: Int, problem: DownloadProblem): Result =
        if (runAttemptCount < attempts) Result.retry() else problem(problem)

    private fun problem(problem: DownloadProblem): Result = Result.failure(workDataOf(KEY_PROBLEM to problem.name))

    private fun progressNotification(download: Download, done: Long): Notification {
        channel()
        val total = download.totalBytes.coerceAtLeast(1)
        return base()
            .setContentTitle("Downloading ${download.name}")
            .setProgress(PERCENT, (done * PERCENT / total).toInt(), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Cancel", WorkManager.getInstance(applicationContext).createCancelPendingIntent(this.id))
            .build()
    }

    private fun finishedNotification(download: Download): Notification {
        channel()
        return base()
            .setContentTitle("${download.name} downloaded")
            .setContentText("Open VocabSprig to finish setting it up.")
            .setAutoCancel(true)
            .build()
    }

    private fun base(): NotificationCompat.Builder {
        val open = Intent(applicationContext, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(PendingIntent.getActivity(applicationContext, 0, open, PendingIntent.FLAG_IMMUTABLE))
    }

    private fun channel() = manager.createNotificationChannel(
        NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName("Downloads")
            .setDescription("Progress of files you choose to download.")
            .build(),
    )

    @SuppressLint("MissingPermission") // Checked first.
    private fun post(notificationId: Int, notification: Notification) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (allowed) manager.notify(notificationId, notification)
    }

    private fun notificationId(id: String): Int = NOTIFICATION_BASE + 2 * (id.hashCode() and 0xffff)

    companion object {
        const val KEY_ID = "id"
        const val KEY_DONE = "done"
        const val KEY_PROBLEM = "problem"
        private const val CHANNEL = "downloads"
        private const val TAG = "Download"
        private const val MAX_ATTEMPTS = 8
        private const val PROGRESS_MS = 750L
        private const val PERCENT = 100
        private const val NOTIFICATION_BASE = 2_000_000
    }
}
