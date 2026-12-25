package com.aljin.whatsapp

import android.app.Application
import com.aljin.whatsapp.data.bridge.BotBridgeClient
import com.aljin.whatsapp.data.db.AppDatabase
import com.aljin.whatsapp.runtime.RuntimeManager
import com.aljin.whatsapp.service.WatchdogWorker
import com.aljin.whatsapp.shizuku.ShizukuManager

class AlJinApp : Application() {

    lateinit var database: AppDatabase
        private set
    lateinit var runtimeManager: RuntimeManager
        private set
    lateinit var bridgeClient: BotBridgeClient
        private set
    lateinit var shizukuManager: ShizukuManager
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.get(this)
        runtimeManager = RuntimeManager(this)
        bridgeClient = BotBridgeClient(
            context = this,
            port = runtimeManager.bridgePort,
            token = runtimeManager.bridgeToken,
            db = database
        )
        shizukuManager = ShizukuManager(this).apply { init() }
        WatchdogWorker.schedule(this)
    }

    override fun onTerminate() {
        super.onTerminate()
        shizukuManager.destroy()
        bridgeClient.stop()
    }
}
