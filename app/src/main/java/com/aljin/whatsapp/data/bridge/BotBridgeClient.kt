package com.aljin.whatsapp.data.bridge

import android.content.Context
import android.util.Base64
import android.util.Log
import com.aljin.whatsapp.data.db.AppDatabase
import com.aljin.whatsapp.data.db.ChatEntity
import com.aljin.whatsapp.data.db.MessageEntity
import com.aljin.whatsapp.data.db.StatusEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class BotSettingsState(
    val prefix: String = ".",
    val ghostOn: Boolean = true,
    val ghostEdit: Boolean = true,
    val ghostRelay: Boolean = true,
    val peekAuto: Boolean = false,
    val peekDest: String = "owner",
    val lurkOn: Boolean = false,
    val lurkReact: Boolean = false,
    val lurkEmoji: String = "❤️",
    val lurkDownload: Boolean = true,
    val alwaysOnline: Boolean = false,
    val readReceipts: Boolean = false,
    val autoJoinCommunity: Boolean = false,
    val syncFullHistory: Boolean = false,
    val androidUa: Boolean = true
)

data class BridgeConnectionState(
    val bridgeReachable: Boolean = false,
    val connection: String = "idle", // idle | connecting | open | close | logged_out
    val jid: String? = null,
    val number: String? = null,
    val name: String? = null,
    val pairingCode: String? = null,
    val pairingNumber: String? = null,
    val pairingError: String? = null,
    val qr: String? = null,
    val uptimeSec: Long = 0,
    val memRssMb: Int = 0,
    val settings: BotSettingsState = BotSettingsState()
)

class BotBridgeClient(
    private val context: Context,
    private val port: Int,
    private val token: String,
    private val db: AppDatabase
) {
    companion object {
        private const val TAG = "BotBridgeClient"
        private val JSON_MT = "application/json; charset=utf-8".toMediaType()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(BridgeConnectionState())
    val state: StateFlow<BridgeConnectionState> = _state.asStateFlow()

    private var webSocket: WebSocket? = null
    @Volatile private var started = false
    private val mediaCacheDir = File(context.filesDir, "media_cache").apply { mkdirs() }

    fun start() {
        if (started) return
        started = true
        scope.launch {
            while (started) {
                if (webSocket == null) {
                    connectWs()
                }
                delay(3000)
            }
        }
        scope.launch {
            while (started) {
                delay(15_000)
                refreshStatus()
            }
        }
    }

    fun stop() {
        started = false
        webSocket?.close(1000, "stop")
        webSocket = null
    }

    private fun connectWs() {
        val req = Request.Builder()
            .url("ws://127.0.0.1:$port/ws?token=$token")
            .build()
        webSocket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _state.value = _state.value.copy(bridgeReachable = true)
                scope.launch { refreshStatus() }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch { handleWsEvent(text) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                this@BotBridgeClient.webSocket = null
                _state.value = _state.value.copy(bridgeReachable = false)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                this@BotBridgeClient.webSocket = null
                _state.value = _state.value.copy(bridgeReachable = false)
            }
        })
    }

    private suspend fun handleWsEvent(raw: String) {
        try {
            val evt = JSONObject(raw)
            val type = evt.optString("type")
            when (type) {
                "hello", "connection" -> {
                    val d = evt.optJSONObject("data") ?: return
                    val cur = _state.value
                    val nextConn = d.optString("connection", cur.connection)
                    _state.value = cur.copy(
                        bridgeReachable = true,
                        connection = nextConn,
                        jid = d.optString("jid").takeIf { it.isNotEmpty() && it != "null" },
                        number = d.optString("number").takeIf { it.isNotEmpty() && it != "null" },
                        name = d.optString("name").takeIf { it.isNotEmpty() && it != "null" },
                        pairingCode = d.optString("pairingCode").takeIf { it.isNotEmpty() && it != "null" },
                        pairingNumber = d.optString("pairingNumber").takeIf { it.isNotEmpty() && it != "null" },
                        pairingError = if (nextConn == "open") null else cur.pairingError,
                        qr = d.optString("qr").takeIf { it.isNotEmpty() && it != "null" },
                        settings = d.optJSONObject("settings")?.let { parseSettings(it) } ?: cur.settings
                    )
                }
                "pairing_code" -> {
                    val d = evt.optJSONObject("data") ?: return
                    _state.value = _state.value.copy(
                        pairingCode = d.optString("code"),
                        pairingNumber = d.optString("number"),
                        pairingError = null
                    )
                }
                "pairing_error" -> {
                    val d = evt.optJSONObject("data") ?: return
                    _state.value = _state.value.copy(
                        pairingError = d.optString("error", "Pairing failed")
                    )
                }
                "qr" -> {
                    val d = evt.optJSONObject("data") ?: return
                    _state.value = _state.value.copy(qr = d.optString("qr"))
                }
                "settings_updated" -> {
                    val d = evt.optJSONObject("data") ?: return
                    _state.value = _state.value.copy(settings = parseSettings(d))
                }
                "chats_upsert", "chats_update", "contacts_upsert" -> {
                    val arr = evt.optJSONArray("data") ?: return
                    ingestChats(arr)
                }
                "history_set" -> {
                    val d = evt.optJSONObject("data") ?: return
                    d.optJSONArray("chats")?.let { ingestChats(it) }
                    d.optJSONArray("messages")?.let { ingestMessages(it, incrementUnread = false) }
                }
                "messages_upsert" -> {
                    val arr = evt.optJSONArray("data") ?: return
                    ingestMessages(arr, incrementUnread = true)
                }
                "messages_update" -> {
                    val arr = evt.optJSONArray("data") ?: return
                    for (i in 0 until arr.length()) {
                        val u = arr.optJSONObject(i) ?: continue
                        val id = u.optString("id")
                        if (id.isEmpty()) continue
                        if (u.has("status") && !u.isNull("status")) {
                            db.messageDao().updateStatus(id, u.optInt("status", 1))
                        }
                        val edited = u.optString("editedText")
                        if (edited.isNotEmpty() && edited != "null") {
                            db.messageDao().updateText(id, "$edited (edited)")
                        }
                    }
                }
                "messages_delete" -> {
                    val d = evt.optJSONObject("data") ?: return
                    val id = d.optString("id")
                    val recovered = d.optString("recoveredText").takeIf { it.isNotEmpty() && it != "null" }
                    if (id.isNotEmpty()) {
                        db.messageDao().markDeleted(id, recovered != null, recovered)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "WS parse error: ${e.message}")
        }
    }

    private suspend fun ingestChats(arr: JSONArray) {
        val list = mutableListOf<ChatEntity>()
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val jid = c.optString("id")
            if (jid.isEmpty() || jid == "status@broadcast") continue
            val existing = db.chatDao().getChat(jid)
            val name = c.optString("name").takeIf { it.isNotEmpty() && it != "null" }
                ?: c.optString("subject").takeIf { it.isNotEmpty() && it != "null" }
                ?: c.optString("notify").takeIf { it.isNotEmpty() && it != "null" }
                ?: existing?.name
                ?: jid.substringBefore("@")
            val tsSec = c.optLong("conversationTimestamp", c.optLong("lastMsgTimestamp", 0L))
            val tsMs = if (tsSec > 10_000_000_000L) tsSec else tsSec * 1000L
            list.add(
                ChatEntity(
                    jid = jid,
                    name = name,
                    isGroup = jid.endsWith("@g.us"),
                    lastMessagePreview = existing?.lastMessagePreview ?: "",
                    lastMessageTime = maxOf(existing?.lastMessageTime ?: 0L, tsMs),
                    unreadCount = if (c.has("unreadCount")) c.optInt("unreadCount") else (existing?.unreadCount ?: 0),
                    pinned = existing?.pinned ?: (c.optLong("pin", 0L) > 0L),
                    archived = existing?.archived ?: c.optBoolean("archived", false)
                )
            )
        }
        if (list.isNotEmpty()) db.chatDao().upsertAll(list)
    }

    private suspend fun ingestMessages(arr: JSONArray, incrementUnread: Boolean) {
        val msgs = mutableListOf<MessageEntity>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val id = m.optString("id")
            val chatJid = m.optString("chatJid")
            if (id.isEmpty() || chatJid.isEmpty()) continue
            val isStatus = m.optBoolean("isStatus", false) || chatJid == "status@broadcast"
            val ts = m.optLong("timestamp", System.currentTimeMillis())
            val mediaType = m.optString("mediaType").takeIf { it.isNotEmpty() && it != "null" }
            val text = m.optString("text", "")
            val rawMediaJson = m.optString("rawMediaJson").takeIf { it.isNotEmpty() && it != "null" }

            if (isStatus) {
                db.statusDao().upsert(
                    StatusEntity(
                        id = id,
                        senderJid = m.optString("senderJid", ""),
                        senderName = m.optString("senderName", "Status"),
                        timestamp = ts,
                        mediaType = mediaType,
                        caption = text,
                        rawMediaJson = rawMediaJson
                    )
                )
                continue
            }

            val fromMe = m.optBoolean("fromMe", false)
            val senderName = m.optString("senderName", chatJid.substringBefore("@"))
            val entity = MessageEntity(
                id = id,
                chatJid = chatJid,
                senderJid = m.optString("senderJid", ""),
                senderName = senderName,
                fromMe = fromMe,
                timestamp = ts,
                text = text,
                mediaType = mediaType,
                mimetype = m.optString("mimetype").takeIf { it.isNotEmpty() && it != "null" },
                fileName = m.optString("fileName").takeIf { it.isNotEmpty() && it != "null" },
                rawMediaJson = rawMediaJson,
                quotedId = m.optString("quotedId").takeIf { it.isNotEmpty() && it != "null" },
                quotedText = m.optString("quotedText").takeIf { it.isNotEmpty() && it != "null" },
                status = if (fromMe) 1 else 2,
                isViewOnce = m.optBoolean("viewOnce", false)
            )
            val old = db.messageDao().getById(id)
            msgs.add(if (old == null) entity else entity.copy(
                text = if (old.isDeleted || old.text.endsWith("(edited)")) old.text else entity.text,
                localMediaPath = old.localMediaPath,
                rawMediaJson = entity.rawMediaJson ?: old.rawMediaJson,
                status = maxOf(old.status, entity.status),
                isDeleted = old.isDeleted,
                isRecoveredByGhost = old.isRecoveredByGhost,
                isViewOnceRevealed = old.isViewOnceRevealed
            ))

            val existingChat = db.chatDao().getChat(chatJid)
            val preview = text.ifBlank {
                when (mediaType) {
                    "image" -> if (entity.isViewOnce) "👁️ View-once photo" else "📷 Photo"
                    "video" -> if (entity.isViewOnce) "👁️ View-once video" else "🎥 Video"
                    "audio" -> "🎵 Audio"
                    "sticker" -> "✨ Sticker"
                    "document" -> "📄 ${entity.fileName ?: "Document"}"
                    else -> ""
                }
            }
            // a redelivered message must not raise the unread badge again
            val unread = if (!fromMe && incrementUnread && old == null) 1 else 0
            // replace a bare number with the sender's name once known
            if (existingChat != null && !fromMe && !existingChat.isGroup &&
                existingChat.name == chatJid.substringBefore("@") && senderName.isNotBlank()) {
                db.chatDao().upsertAll(listOf(existingChat.copy(name = senderName)))
            }
            if (existingChat == null) {
                db.chatDao().upsertAll(
                    listOf(
                        ChatEntity(
                            jid = chatJid,
                            name = if (!fromMe && !chatJid.endsWith("@g.us")) senderName else chatJid.substringBefore("@"),
                            isGroup = chatJid.endsWith("@g.us"),
                            lastMessagePreview = preview,
                            lastMessageTime = ts,
                            unreadCount = unread
                        )
                    )
                )
            } else if (ts >= existingChat.lastMessageTime) {
                db.chatDao().updateLastMessage(
                    jid = chatJid,
                    preview = preview,
                    ts = ts,
                    unreadDelta = unread
                )
            }
        }
        if (msgs.isNotEmpty()) db.messageDao().upsertAll(msgs)
    }

    private fun parseSettings(o: JSONObject): BotSettingsState {
        val g = o.optJSONObject("ghost")
        val p = o.optJSONObject("peek")
        val l = o.optJSONObject("lurk")
        val pr = o.optJSONObject("presence")
        val a = o.optJSONObject("android")
        return BotSettingsState(
            prefix = o.optString("prefix", "."),
            ghostOn = g?.optBoolean("on", true) ?: true,
            ghostEdit = g?.optBoolean("edit", true) ?: true,
            ghostRelay = g?.optBoolean("relay", true) ?: true,
            peekAuto = p?.optBoolean("auto", false) ?: false,
            peekDest = p?.optString("dest", "owner") ?: "owner",
            lurkOn = l?.optBoolean("on", false) ?: false,
            lurkReact = l?.optBoolean("react", false) ?: false,
            lurkEmoji = l?.optString("emoji", "❤️") ?: "❤️",
            lurkDownload = l?.optBoolean("download", true) ?: true,
            alwaysOnline = pr?.optBoolean("alwaysOnline", false) ?: false,
            readReceipts = pr?.optBoolean("readReceipts", false) ?: false,
            autoJoinCommunity = a?.optBoolean("autoJoinCommunity", false) ?: false,
            syncFullHistory = a?.optBoolean("syncFullHistory", false) ?: false,
            androidUa = a?.optBoolean("androidUa", true) ?: true
        )
    }

    suspend fun refreshStatus() {
        val res = get("/api/status") ?: return
        val cur = _state.value
        _state.value = cur.copy(
            bridgeReachable = true,
            connection = res.optString("connection", cur.connection),
            jid = res.optString("jid").takeIf { it.isNotEmpty() && it != "null" },
            number = res.optString("number").takeIf { it.isNotEmpty() && it != "null" },
            name = res.optString("name").takeIf { it.isNotEmpty() && it != "null" },
            pairingCode = res.optString("pairingCode").takeIf { it.isNotEmpty() && it != "null" },
            qr = res.optString("qr").takeIf { it.isNotEmpty() && it != "null" },
            uptimeSec = res.optLong("uptimeSec", 0),
            memRssMb = res.optInt("memRssMb", 0),
            settings = res.optJSONObject("settings")?.let { parseSettings(it) } ?: cur.settings
        )
    }

    suspend fun requestPairingCode(phoneNumber: String): Result<String> {
        val body = JSONObject().put("phoneNumber", phoneNumber)
        val res = post("/api/pair", body) ?: return Result.failure(Exception("Bridge unreachable"))
        if (res.has("error")) return Result.failure(Exception(res.optString("error")))
        val code = res.optString("code", "")
        if (code.isNotEmpty() && code != "null") {
            _state.value = _state.value.copy(pairingCode = code, pairingNumber = phoneNumber)
        }
        return Result.success(code)
    }

    suspend fun restoreSessionId(sessionId: String): Result<Boolean> {
        val body = JSONObject().put("sessionId", sessionId)
        val res = post("/api/session-id", body) ?: return Result.failure(Exception("Bridge unreachable"))
        if (res.has("error")) return Result.failure(Exception(res.optString("error")))
        return Result.success(res.optBoolean("restored", false))
    }

    suspend fun sendMessage(
        jid: String,
        text: String,
        quoted: MessageEntity? = null
    ): Result<Unit> {
        val body = JSONObject()
            .put("jid", jid)
            .put("text", text)
        if (quoted != null) {
            body.put("quotedId", quoted.id)
                .put("quotedText", quoted.text)
                .put("quotedFromMe", quoted.fromMe)
                .put("quotedParticipant", quoted.senderJid)
        }
        val res = post("/api/send", body) ?: return Result.failure(Exception("Bridge unreachable"))
        if (res.has("error")) return Result.failure(Exception(res.optString("error")))
        return Result.success(Unit)
    }

    suspend fun sendMedia(
        jid: String,
        mediaType: String,
        bytes: ByteArray,
        mimetype: String,
        fileName: String? = null,
        caption: String? = null,
        viewOnce: Boolean = false
    ): Result<Unit> {
        val body = JSONObject()
            .put("jid", jid)
            .put("mediaType", mediaType)
            .put("mediaBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
            .put("mimetype", mimetype)
            .put("viewOnce", viewOnce)
        if (!fileName.isNullOrEmpty()) body.put("fileName", fileName)
        if (!caption.isNullOrEmpty()) body.put("caption", caption)
        val res = post("/api/send", body) ?: return Result.failure(Exception("Bridge unreachable"))
        if (res.has("error")) return Result.failure(Exception(res.optString("error")))
        return Result.success(Unit)
    }

    suspend fun markChatRead(jid: String, unreadMessages: List<MessageEntity>) {
        db.chatDao().clearUnread(jid)
        if (unreadMessages.isEmpty()) return
        val keys = JSONArray()
        for (m in unreadMessages.takeLast(15)) {
            keys.put(
                JSONObject()
                    .put("remoteJid", jid)
                    .put("id", m.id)
                    .put("fromMe", m.fromMe)
            )
        }
        post("/api/read", JSONObject().put("jid", jid).put("keys", keys))
    }

    suspend fun downloadMediaToCache(id: String, rawMediaJson: String, ext: String, isStatus: Boolean = false): String? {
        val file = File(mediaCacheDir, "${id.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.$ext")
        if (file.exists() && file.length() > 0) {
            if (isStatus) db.statusDao().updateMediaPath(id, file.absolutePath)
            else db.messageDao().updateMediaPath(id, file.absolutePath, true)
            return file.absolutePath
        }
        val res = post("/api/download-media", JSONObject().put("rawMediaJson", rawMediaJson)) ?: return null
        val b64 = res.optString("dataBase64")
        if (b64.isEmpty()) return null
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        withContext(Dispatchers.IO) { file.writeBytes(bytes) }
        if (isStatus) db.statusDao().updateMediaPath(id, file.absolutePath)
        else db.messageDao().updateMediaPath(id, file.absolutePath, true)
        return file.absolutePath
    }

    suspend fun updateSettings(patch: JSONObject) {
        val res = post("/api/settings", patch) ?: return
        if (!res.has("error")) {
            _state.value = _state.value.copy(settings = parseSettings(res))
        }
    }

    suspend fun restartSession() {
        post("/api/restart", JSONObject())
    }

    suspend fun logoutSession() {
        post("/api/logout", JSONObject())
    }

    private suspend fun get(path: String): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("http://127.0.0.1:$port$path")
                .addHeader("X-AlJin-Token", token)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val str = resp.body?.string() ?: return@withContext null
                JSONObject(str)
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun post(path: String, body: JSONObject): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("http://127.0.0.1:$port$path")
                .addHeader("X-AlJin-Token", token)
                .post(body.toString().toRequestBody(JSON_MT))
                .build()
            client.newCall(req).execute().use { resp ->
                val str = resp.body?.string() ?: return@withContext null
                try {
                    JSONObject(str)
                } catch (_: Exception) {
                    JSONObject().put("error", "HTTP ${resp.code}: ${str.take(160)}")
                }
            }
        } catch (e: Exception) {
            JSONObject().put("error", e.message ?: "Request failed")
        }
    }
}
