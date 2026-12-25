package com.aljin.whatsapp.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import com.aljin.whatsapp.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

data class ShizukuUiState(
    val binderAlive: Boolean = false,
    val permissionGranted: Boolean = false,
    val serviceBound: Boolean = false,
    val privilegedUid: Int = -1,
    val phantomKillerPatched: Boolean = false,
    val batteryWhitelistedViaShizuku: Boolean = false,
    val lastResult: String = ""
)

class ShizukuManager(private val context: Context) {

    companion object {
        private const val TAG = "AlJinShizuku"
        private const val REQ_CODE = 9001
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(ShizukuUiState())
    val state: StateFlow<ShizukuUiState> = _state.asStateFlow()

    @Volatile private var userService: IUserService? = null

    private val serviceArgs = Shizuku.UserServiceArgs(
        ComponentName(context.packageName, ShizukuUserService::class.java.name)
    )
        .daemon(false)
        .processNameSuffix("shizuku_su")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    private val serviceConn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val svc = IUserService.Stub.asInterface(service)
            userService = svc
            scope.launch {
                val uid = try { svc.uid } catch (_: Exception) { -1 }
                _state.value = _state.value.copy(
                    serviceBound = true,
                    privilegedUid = uid,
                    lastResult = "Shizuku UserService connected (uid=$uid ${if (uid == 0) "ROOT" else "ADB Shell"})"
                )
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            userService = null
            _state.value = _state.value.copy(serviceBound = false, privilegedUid = -1)
        }
    }

    private val binderReceived = Shizuku.OnBinderReceivedListener {
        refreshAndBind()
    }

    private val binderDead = Shizuku.OnBinderDeadListener {
        userService = null
        _state.value = _state.value.copy(binderAlive = false, serviceBound = false, privilegedUid = -1)
    }

    private val permListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQ_CODE) {
            val granted = grantResult == PackageManager.PERMISSION_GRANTED
            _state.value = _state.value.copy(permissionGranted = granted)
            if (granted) bindUserService()
        }
    }

    fun init() {
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceived)
            Shizuku.addBinderDeadListener(binderDead)
            Shizuku.addRequestPermissionResultListener(permListener)
            refreshAndBind()
        } catch (e: Exception) {
            Log.w(TAG, "Shizuku init error: ${e.message}")
        }
    }

    fun destroy() {
        try {
            Shizuku.removeBinderReceivedListener(binderReceived)
            Shizuku.removeBinderDeadListener(binderDead)
            Shizuku.removeRequestPermissionResultListener(permListener)
            if (_state.value.serviceBound) {
                Shizuku.unbindUserService(serviceArgs, serviceConn, true)
            }
        } catch (_: Exception) {}
    }

    fun refreshAndBind() {
        val alive = try { Shizuku.pingBinder() } catch (_: Exception) { false }
        val granted = if (alive && !Shizuku.isPreV11()) {
            try { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED } catch (_: Exception) { false }
        } else false
        _state.value = _state.value.copy(binderAlive = alive, permissionGranted = granted)
        if (alive && granted && userService == null) {
            bindUserService()
        }
    }

    fun requestPermission() {
        try {
            if (!Shizuku.pingBinder()) {
                _state.value = _state.value.copy(lastResult = "Shizuku service is not running. Start Shizuku app first.")
                return
            }
            if (Shizuku.isPreV11()) {
                _state.value = _state.value.copy(lastResult = "Shizuku pre-v11 is not supported.")
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                _state.value = _state.value.copy(permissionGranted = true)
                bindUserService()
            } else {
                Shizuku.requestPermission(REQ_CODE)
            }
        } catch (e: Exception) {
            _state.value = _state.value.copy(lastResult = "Shizuku permission error: ${e.message}")
        }
    }

    private fun bindUserService() {
        try {
            Shizuku.bindUserService(serviceArgs, serviceConn)
        } catch (e: Exception) {
            _state.value = _state.value.copy(lastResult = "Bind UserService failed: ${e.message}")
        }
    }

    suspend fun execPrivileged(command: String): String = withContext(Dispatchers.IO) {
        val svc = userService ?: return@withContext "[error] Shizuku UserService not bound"
        try {
            val out = svc.execShell(command)
            _state.value = _state.value.copy(lastResult = out)
            out
        } catch (e: Exception) {
            val msg = "[error] ${e.message}"
            _state.value = _state.value.copy(lastResult = msg)
            msg
        }
    }

    suspend fun forceWhitelistAndKeepAlive(): String = withContext(Dispatchers.IO) {
        val pkg = context.packageName
        val cmd = """
            cmd deviceidle whitelist +$pkg
            am set-standby-bucket $pkg active
            cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow
            cmd appops set $pkg RUN_IN_BACKGROUND allow
            cmd deviceidle whitelist | grep $pkg
        """.trimIndent()
        val out = execPrivileged(cmd)
        val ok = out.contains(pkg) || out.contains("[exit=0]")
        _state.value = _state.value.copy(batteryWhitelistedViaShizuku = ok, lastResult = out)
        out
    }

    suspend fun disablePhantomProcessKiller(): String = withContext(Dispatchers.IO) {
        val cmd = """
            device_config set_sync_disabled_for_tests persistent
            device_config put activity_manager max_phantom_processes 2147483647
            settings put global settings_enable_monitor_phantom_procs false
            device_config get activity_manager max_phantom_processes
        """.trimIndent()
        val out = execPrivileged(cmd)
        val ok = out.contains("2147483647") || out.contains("[exit=0]")
        _state.value = _state.value.copy(phantomKillerPatched = ok, lastResult = out)
        out
    }
}
