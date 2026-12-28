package com.projectpc.app.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.projectpc.app.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

data class BackgroundDownloadState(
    val active: Boolean = false,
    val completed: Boolean = false,
    val failed: Boolean = false,
    val progressPercent: Int = 0,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val statusText: String = "",
    val errorMessage: String? = null,
    val outputPath: String? = null
)

class IsoDownloadService : Service() {

    companion object {
        const val CHANNEL_ID = "project_pc_download_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.projectpc.app.action.START_DOWNLOAD"
        const val ACTION_CANCEL = "com.projectpc.app.action.CANCEL_DOWNLOAD"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_DEST_PATH = "extra_dest_path"

        private val _downloadState = MutableStateFlow(BackgroundDownloadState())
        val downloadState: StateFlow<BackgroundDownloadState> = _downloadState.asStateFlow()

        fun start(context: Context, url: String, destFile: File) {
            val intent = Intent(context, IsoDownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_DEST_PATH, destFile.absolutePath)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancel(context: Context) {
            val intent = Intent(context, IsoDownloadService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }

        fun resetState() {
            _downloadState.value = BackgroundDownloadState()
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloader = IsoDownloadManager()
    private var notificationManager: NotificationManager? = null

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                serviceScope.cancel()
                _downloadState.value = BackgroundDownloadState(statusText = "Download cancelled")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val url = intent.getStringExtra(EXTRA_URL).orEmpty()
                val destPath = intent.getStringExtra(EXTRA_DEST_PATH).orEmpty()
                if (url.isBlank() || destPath.isBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                val initialNotification = buildNotification(0, "Connecting to official Microsoft server...")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIFICATION_ID, initialNotification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                } else {
                    startForeground(NOTIFICATION_ID, initialNotification)
                }

                _downloadState.value = BackgroundDownloadState(
                    active = true,
                    statusText = "Connecting to official Microsoft server..."
                )

                var lastNotifTime = 0L
                serviceScope.launch {
                    val destFile = File(destPath)
                    val result = downloader.downloadIso(url, destFile) { update ->
                        val pct = if (update.totalBytes > 0L) {
                            ((update.bytesDownloaded * 100L) / update.totalBytes).toInt().coerceIn(0, 100)
                        } else 0
                        val mbDone = update.bytesDownloaded / (1024 * 1024)
                        val mbTotal = update.totalBytes / (1024 * 1024)
                        val speedMb = update.speedBytesPerSec / (1024f * 1024f)
                        val text = if (mbTotal > 0L) {
                            "$pct% · $mbDone/$mbTotal MB · ${"%.1f".format(speedMb)} MB/s"
                        } else {
                            "Downloading... $mbDone MB"
                        }

                        _downloadState.value = BackgroundDownloadState(
                            active = true,
                            progressPercent = pct,
                            bytesDownloaded = update.bytesDownloaded,
                            totalBytes = update.totalBytes,
                            speedBytesPerSec = update.speedBytesPerSec,
                            etaSeconds = update.etaSeconds,
                            statusText = text
                        )

                        val now = System.currentTimeMillis()
                        if (now - lastNotifTime >= 750L) {
                            lastNotifTime = now
                            notificationManager?.notify(NOTIFICATION_ID, buildNotification(pct, text))
                        }
                    }

                    if (result.isSuccess) {
                        _downloadState.value = _downloadState.value.copy(
                            active = false,
                            completed = true,
                            progressPercent = 100,
                            statusText = "Download complete",
                            outputPath = destPath
                        )
                        notificationManager?.notify(
                            NOTIFICATION_ID,
                            buildNotification(100, "Windows 11 ISO downloaded (100%)", ongoing = false)
                        )
                    } else {
                        val err = result.exceptionOrNull()?.message ?: "Download failed"
                        _downloadState.value = _downloadState.value.copy(
                            active = false,
                            failed = true,
                            errorMessage = err,
                            statusText = "Download failed"
                        )
                        notificationManager?.notify(
                            NOTIFICATION_ID,
                            buildNotification(0, "Download failed: $err", ongoing = false)
                        )
                    }

                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Windows 11 Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress while downloading the official Windows 11 ISO in the background."
                setShowBadge(false)
            }
            notificationManager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(percent: Int, contentText: String, ongoing: Boolean = true): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading Windows 11")
            .setContentText(contentText)
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setProgress(100, percent, ongoing && percent == 0)
            .build()
    }
}
