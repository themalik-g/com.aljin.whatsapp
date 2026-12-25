package com.aljin.whatsapp.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aljin.whatsapp.AlJinApp
import com.aljin.whatsapp.data.bridge.BridgeConnectionState
import com.aljin.whatsapp.data.db.ChatEntity
import com.aljin.whatsapp.data.db.MessageEntity
import com.aljin.whatsapp.data.db.StatusEntity
import com.aljin.whatsapp.power.BatteryOptimizationHelper
import com.aljin.whatsapp.service.AlJinForegroundService
import com.aljin.whatsapp.shizuku.ShizukuUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as AlJinApp
    private val db = app.database
    val bridge = app.bridgeClient
    val runtime = app.runtimeManager
    val shizuku = app.shizukuManager

    val bridgeState: StateFlow<BridgeConnectionState> = bridge.state
    val shizukuState: StateFlow<ShizukuUiState> = shizuku.state
    val botRunning: StateFlow<Boolean> = runtime.botRunning
    val botLogs: StateFlow<List<String>> = runtime.botLogs
    val shellOutput: StateFlow<String> = runtime.shellOutput
    val shellRunning: StateFlow<Boolean> = runtime.shellRunning

    val chats: StateFlow<List<ChatEntity>> = db.chatDao().observeChats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val statuses: StateFlow<List<StatusEntity>> = db.statusDao().observeStatuses()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _batteryIgnored = MutableStateFlow(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(app))
    val batteryIgnored: StateFlow<Boolean> = _batteryIgnored.asStateFlow()

    private val _uiNotice = MutableStateFlow<String?>(null)
    val uiNotice: StateFlow<String?> = _uiNotice.asStateFlow()

    fun refreshBatteryStatus() {
        _batteryIgnored.value = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(app)
    }

    fun clearNotice() {
        _uiNotice.value = null
    }

    fun ensureServiceRunning() {
        AlJinForegroundService.start(app)
    }

    fun messagesFor(jid: String): Flow<List<MessageEntity>> = db.messageDao().observeMessages(jid)

    suspend fun getChat(jid: String): ChatEntity? = db.chatDao().getChat(jid)

    fun requestPairingCode(rawPhone: String) {
        val digits = rawPhone.filter { it.isDigit() }
        if (digits.length < 8) {
            _uiNotice.value = "Enter full phone number with country code (e.g. 923001234567)"
            return
        }
        viewModelScope.launch {
            val res = bridge.requestPairingCode(digits)
            if (res.isFailure) {
                _uiNotice.value = "Pairing error: ${res.exceptionOrNull()?.message}"
            }
        }
    }

    fun restoreSessionId(sessionId: String) {
        viewModelScope.launch {
            val res = bridge.restoreSessionId(sessionId.trim())
            _uiNotice.value = if (res.isSuccess) "Session ID applied. Connecting…" else "Restore failed: ${res.exceptionOrNull()?.message}"
        }
    }

    fun sendMessage(jid: String, text: String, quoted: MessageEntity? = null) {
        if (text.isBlank()) return
        viewModelScope.launch {
            val res = bridge.sendMessage(jid, text.trim(), quoted)
            if (res.isFailure) {
                _uiNotice.value = "Send failed: ${res.exceptionOrNull()?.message}"
            }
        }
    }

    fun sendMediaUri(jid: String, uri: Uri, mediaType: String, caption: String = "", viewOnce: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cr = app.contentResolver
                val mime = cr.getType(uri) ?: when (mediaType) {
                    "image" -> "image/jpeg"
                    "video" -> "video/mp4"
                    "audio" -> "audio/mp4"
                    else -> "application/octet-stream"
                }
                var fileName: String? = null
                cr.query(uri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && c.moveToFirst()) fileName = c.getString(idx)
                }
                val size = cr.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
                if (size > 50L * 1024 * 1024) throw Exception("File is larger than 50 MB")
                val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: throw Exception("Cannot read file")
                val res = bridge.sendMedia(jid, mediaType, bytes, mime, fileName, caption, viewOnce)
                if (res.isFailure) {
                    _uiNotice.value = "Media send failed: ${res.exceptionOrNull()?.message}"
                }
            } catch (e: Exception) {
                _uiNotice.value = "Media error: ${e.message}"
            }
        }
    }

    fun openNewChat(phoneOrJid: String, onReady: (String) -> Unit) {
        val trimmed = phoneOrJid.trim()
        val jid = if ("@" in trimmed) trimmed else "${trimmed.filter { it.isDigit() }}@s.whatsapp.net"
        if (jid.startsWith("@")) return
        viewModelScope.launch {
            if (db.chatDao().getChat(jid) == null) {
                db.chatDao().upsertAll(
                    listOf(
                        ChatEntity(
                            jid = jid,
                            name = jid.substringBefore("@"),
                            isGroup = jid.endsWith("@g.us"),
                            lastMessageTime = System.currentTimeMillis()
                        )
                    )
                )
            }
            onReady(jid)
        }
    }

    fun markRead(jid: String, messages: List<MessageEntity>) {
        viewModelScope.launch {
            val unread = messages.filter { !it.fromMe }
            bridge.markChatRead(jid, unread)
        }
    }

    fun downloadMedia(msg: MessageEntity) {
        val raw = msg.rawMediaJson ?: return
        val ext = when (msg.mediaType) {
            "image" -> "jpg"
            "video" -> "mp4"
            "audio" -> "ogg"
            "sticker" -> "webp"
            else -> msg.fileName?.substringAfterLast('.', "bin") ?: "bin"
        }
        viewModelScope.launch {
            val path = bridge.downloadMediaToCache(msg.id, raw, ext, isStatus = false)
            if (path == null) _uiNotice.value = "Could not download media"
        }
    }

    fun downloadStatusMedia(st: StatusEntity) {
        val raw = st.rawMediaJson ?: return
        val ext = when (st.mediaType) {
            "image" -> "jpg"
            "video" -> "mp4"
            "audio" -> "ogg"
            else -> "bin"
        }
        viewModelScope.launch {
            val path = bridge.downloadMediaToCache(st.id, raw, ext, isStatus = true)
            if (path == null) _uiNotice.value = "Could not download status media"
        }
    }

    fun updateSetting(block: JSONObject.() -> Unit) {
        viewModelScope.launch {
            val obj = JSONObject().apply(block)
            bridge.updateSettings(obj)
        }
    }

    fun restartBot() {
        runtime.restartBotDaemon()
    }

    fun logoutWhatsApp() {
        viewModelScope.launch {
            bridge.logoutSession()
        }
    }

    fun startShell() {
        runtime.startInteractiveShell()
    }

    fun sendShellCommand(cmd: String) {
        runtime.sendShellCommand(cmd)
    }

    fun sendShellCtrlC() {
        runtime.sendShellRawBytes(byteArrayOf(3))
    }

    fun clearShell() {
        runtime.clearShellOutput()
    }

    fun clearBotLogs() {
        runtime.clearBotLogs()
    }

    fun requestShizukuPermission() {
        shizuku.requestPermission()
    }

    fun shizukuWhitelistBattery() {
        viewModelScope.launch {
            val out = shizuku.forceWhitelistAndKeepAlive()
            refreshBatteryStatus()
            _uiNotice.value = if (out.contains("[exit=0]")) "Battery & background whitelisted via Shizuku!" else out.take(140)
        }
    }

    fun shizukuDisablePhantomKiller() {
        viewModelScope.launch {
            val out = shizuku.disablePhantomProcessKiller()
            _uiNotice.value = if (out.contains("2147483647")) "Phantom Process Killer disabled via Shizuku!" else out.take(140)
        }
    }

    fun shizukuRunCommand(cmd: String, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val out = shizuku.execPrivileged(cmd)
            onDone(out)
        }
    }
}
