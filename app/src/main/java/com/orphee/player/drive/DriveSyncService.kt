package com.orphee.player.drive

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

/** Service au premier plan pour l'envoi vers Google Drive. */
class DriveSyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var last = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Synchronisation Drive", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(this, ID, notif("Google Drive", "Préparation…", 0, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (job?.isActive != true) {
            job = scope.launch {
                (application as OrpheeApp).container.drive.run { s ->
                    val now = System.currentTimeMillis()
                    if (!s.running || now - last > 700) {
                        last = now
                        getSystemService(NotificationManager::class.java).notify(ID,
                            notif("Drive ${s.done}/${s.total}", s.current ?: s.message ?: "", s.done, s.total))
                    }
                }
                ServiceCompat.stopForeground(this@DriveSyncService, ServiceCompat.STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun notif(title: String, text: String, done: Int, total: Int) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(title)
        .setContentText(text)
        .setProgress(total.coerceAtLeast(0), done, total == 0)
        .setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .build()

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private companion object { const val CHANNEL = "drive"; const val ID = 43 }
}
