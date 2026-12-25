package com.aljin.whatsapp.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("aljin_prefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("auto_start_on_boot", true)) {
            AlJinForegroundService.start(context)
        }
    }
}

class WatchdogWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("aljin_prefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("keep_alive_watchdog", true)) {
            AlJinForegroundService.start(applicationContext)
        }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<WatchdogWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "aljin_watchdog",
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }
    }
}
