package com.aljin.whatsapp.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.aljin.whatsapp.AlJinApp
import com.aljin.whatsapp.MainActivity
import com.aljin.whatsapp.power.BatteryOptimizationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class AlJinForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "aljin_bot_foreground"
        const val NOTIF_ID = 1001
        const val ACTION_START = "com.aljin.whatsapp.ACTION_START"
        const val ACTION_RESTART_BOT = "com.aljin.whatsapp.ACTION_RESTART_BOT"
        const val ACTION_STOP = "com.aljin.whatsapp.ACTION_STOP"

        fun start(context: Context) {
            val intent = Intent(context, AlJinForegroundService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        acquireLocks()
        registerNetworkWatcher()

        val app = application as AlJinApp
        app.runtimeManager.startBotDaemon()
        app.bridgeClient.start()

        scope.launch {
            app.bridgeClient.state.collectLatest { st ->
                val title = when (st.connection) {
                    "open" -> "Al-Jin Online · +${st.number ?: "Linked"}"
                    "connecting" -> "Al-Jin Connecting…"
                    "logged_out" -> "Al-Jin Needs Re-Linking"
                    else -> if (st.pairingCode != null) "Pair Code: ${st.pairingCode}" else "Al-Jin Local Bot Active"
                }
                val batteryOk = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(this@AlJinForegroundService)
                val extras = buildList {
                    if (st.settings.ghostOn) add("Ghost")
                    if (st.settings.peekAuto) add("Auto-Peek")
                    if (st.settings.lurkOn) add("Lurk")
                    if (!batteryOk) add("⚠ Battery Restricted")
                }.joinToString(" · ")
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIF_ID, buildNotification(title, extras.ifEmpty { "Tap to open chats" }))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                (application as AlJinApp).runtimeManager.stopBotDaemon()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESTART_BOT -> {
                (application as AlJinApp).runtimeManager.restartBotDaemon()
            }
        }

        val notif = buildNotification("Al-Jin WhatsApp Running", "Starting local Baileys engine…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        unregisterNetworkWatcher()
        releaseLocks()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Al-Jin WhatsApp Background Engine",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the local WhatsApp Baileys connection alive in the foreground"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val restartIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AlJinForegroundService::class.java).apply { action = ACTION_RESTART_BOT },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, AlJinForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.aljin.whatsapp.R.drawable.ic_stat_genie)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "Restart", restartIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun acquireLocks() {
        try {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AlJin::BotWakeLock").apply {
                setReferenceCounted(false)
                acquire()
            }
            val wm = applicationContext.getSystemService(WifiManager::class.java)
            @Suppress("DEPRECATION")
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "AlJin::BotWifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {}
    }

    private fun releaseLocks() {
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) {}
        try { if (wifiLock?.isHeld == true) wifiLock?.release() } catch (_: Exception) {}
    }

    private fun registerNetworkWatcher() {
        try {
            val cm = getSystemService(ConnectivityManager::class.java)
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch(Dispatchers.IO) {
                        (application as AlJinApp).bridgeClient.refreshStatus()
                    }
                }
            }
            netCallback = cb
            cm.registerDefaultNetworkCallback(cb)
        } catch (_: Exception) {}
    }

    private fun unregisterNetworkWatcher() {
        try {
            netCallback?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        } catch (_: Exception) {}
    }
}
