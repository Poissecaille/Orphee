package com.orphee.player.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.orphee.player.MainActivity
import com.orphee.player.OrpheeApp
import com.orphee.player.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Service au premier plan : les téléchargements continuent écran éteint ou app fermée. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var lastNotify = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Téléchargements", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(this, NOTIF_ID, build("Préparation…", null, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (job?.isActive != true) {
            val downloader = (application as OrpheeApp).container.downloader
            job = scope.launch {
                downloader.runQueue { current, remaining ->
                    val now = System.currentTimeMillis()
                    if (current == null || now - lastNotify > 700) {
                        lastNotify = now
                        val text = current?.let { "${it.status.label} · ${it.meta?.artist ?: ""}" }
                        val p = current?.let { (it.progress * 100).toInt() } ?: 0
                        getSystemService(NotificationManager::class.java)
                            .notify(NOTIF_ID, build(current?.meta?.title ?: current?.displayTitle ?: "Terminé", text, p, remaining))
                    }
                }
                (application as OrpheeApp).container.drive.onDownloadsFinished()
                ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun build(title: String, text: String?, progress: Int, remaining: Int = 0) =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(listOfNotNull(text, if (remaining > 1) "$remaining en attente" else null).joinToString(" · "))
            .setProgress(100, progress, progress == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
            .build()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "downloads"
        const val NOTIF_ID = 42
    }
}
