package com.orphee.player.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.orphee.player.OrpheeApp
import java.util.concurrent.TimeUnit

/** Complète la réserve de propositions toutes les 12 h, même app fermée (réseau dispo, batterie OK). */
class DiscoveryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as OrpheeApp).container
        if (!c.music.hasPermission()) return Result.success()
        c.music.reload()
        runCatching { c.discovery.fillOnce(max = 8) }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<DiscoveryWorker>(12, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .setInitialDelay(1, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("orphee-discovery", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
