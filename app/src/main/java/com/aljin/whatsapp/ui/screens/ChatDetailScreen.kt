package com.aljin.whatsapp.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aljin.whatsapp.data.db.ChatEntity
import com.aljin.whatsapp.data.db.MessageEntity
import com.aljin.whatsapp.ui.theme.WaColors
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatDetailScreen(
    jid: String,
    chat: ChatEntity?,
    messages: List<MessageEntity>,
    botPrefix: String,
    onBack: () -> Unit,
    onSendText: (String, MessageEntity?) -> Unit,
    onSendMedia: (Uri, String) -> Unit,
    onDownloadMedia: (MessageEntity) -> Unit,
    onMarkRead: (List<MessageEntity>) -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    var quotedMsg by remember { mutableStateOf<MessageEntity?>(null) }
    var showCommandBar by remember { mutableStateOf(false) }
    var previewImagePath by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onSendMedia(uri, "image")
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onSendMedia(uri, "document")
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
            if ((chat?.unreadCount ?: 0) > 0 || messages.lastOrNull()?.fromMe == false) {
                onMarkRead(messages)
            }
        }
    }

    Scaffold(
        containerColor = WaColors.Bg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WaColors.Surface),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = WaColors.TextPrimary)
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(WaColors.EmeraldDark),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                (chat?.name ?: jid).take(2).uppercase(),
                                color = WaColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                chat?.name ?: jid.substringBefore("@"),
                                color = WaColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (jid.endsWith("@g.us")) "Group chat" else jid.substringBefore("@"),
                                color = WaColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showCommandBar = !showCommandBar }) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = "Al-Jin Commands",
                            tint = if (showCommandBar) WaColors.Emerald else WaColors.TextPrimary
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 10.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    MessageBubble(
                        msg = msg,
                        isGroup = jid.endsWith("@g.us"),
                        onReply = { quotedMsg = msg },
                        onLoadMedia = { onDownloadMedia(msg) },
                        onPreviewImage = { path -> previewImagePath = path }
                    )
                }
            }

            if (showCommandBar) {
                val quickCmds = listOf("ping", "menu", "ghost", "peek", "lurk", "sticker", "toimg", "help")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaColors.Surface)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickCmds.forEach { cmd ->
                        AssistChip(
                            onClick = { inputText = "$botPrefix$cmd " },
                            label = { Text("$botPrefix$cmd", color = WaColors.Emerald, fontSize = 12.sp) }
                        )
                    }
                }
            }

            quotedMsg?.let { q ->
                Surface(
                    color = WaColors.Surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .background(WaColors.Bg, RoundedCornerShape(8.dp))
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(32.dp)
                                .background(WaColors.Emerald)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(q.senderName, color = WaColors.Emerald, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(q.text.ifBlank { "[${q.mediaType ?: "media"}]" }, color = WaColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { quotedMsg = null }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, null, tint = WaColors.TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            // Composer Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WaColors.Bg)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Surface(
                    color = WaColors.Surface,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        IconButton(onClick = { imagePicker.launch("image/*") }) {
                            Icon(Icons.Default.Image, contentDescription = "Send Image", tint = WaColors.TextSecondary)
                        }
                        TextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            placeholder = { Text("Message or ${botPrefix}command", color = WaColors.TextSecondary) },
                            maxLines = 4,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                focusedTextColor = WaColors.TextPrimary,
                                unfocusedTextColor = WaColors.TextPrimary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { filePicker.launch("*/*") }) {
                            Icon(Icons.Default.AttachFile, contentDescription = "Attach", tint = WaColors.TextSecondary)
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                FloatingActionButton(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            onSendText(inputText, quotedMsg)
                            inputText = ""
                            quotedMsg = null
                        }
                    },
                    containerColor = WaColors.Emerald,
                    contentColor = Color.Black,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                }
            }
        }
    }

    previewImagePath?.let { path ->
        AlertDialog(
            onDismissRequest = { previewImagePath = null },
            containerColor = WaColors.Surface,
            confirmButton = {
                TextButton(onClick = { previewImagePath = null }) {
                    Text("Close", color = WaColors.Emerald)
                }
            },
            text = {
                AsyncImage(
                    model = File(path),
                    contentDescription = "Preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            }
        )
    }
}

@Composable
private fun MessageBubble(
    msg: MessageEntity,
    isGroup: Boolean,
    onReply: () -> Unit,
    onLoadMedia: () -> Unit,
    onPreviewImage: (String) -> Unit
) {
    val bg = if (msg.fromMe) WaColors.BubbleOut else WaColors.BubbleIn
    val shape = if (msg.fromMe) {
        RoundedCornerShape(topStart = 14.dp, topEnd = 4.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (msg.fromMe) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = bg,
            shape = shape,
            modifier = Modifier
                .widthIn(min = 90.dp, max = 300.dp)
                .clickable(onClick = onReply)
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                if (isGroup && !msg.fromMe) {
                    Text(
                        msg.senderName,
                        color = WaColors.Emerald,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (msg.isDeleted) {
                    Text(
                        if (msg.isRecoveredByGhost) "👻 Recovered by Al-Jin Ghost" else "🚫 Message deleted",
                        color = WaColors.GhostBadge,
                        fontSize = 11.sp,
                        fontStyle = FontStyle.Italic
                    )
                }

                if (msg.isViewOnce) {
                    Text(
                        if (msg.isViewOnceRevealed) "👁️ View-Once Revealed by Peek" else "👁️ View-Once Media",
                        color = WaColors.PeekBadge,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (!msg.quotedText.isNullOrBlank()) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    ) {
                        Text(
                            msg.quotedText,
                            color = WaColors.TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(6.dp)
                        )
                    }
                }

                if (msg.mediaType != null) {
                    if (!msg.localMediaPath.isNullOrBlank() && (msg.mediaType == "image" || msg.mediaType == "sticker")) {
                        AsyncImage(
                            model = File(msg.localMediaPath),
                            contentDescription = msg.mediaType,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onPreviewImage(msg.localMediaPath) }
                        )
                    } else if (msg.rawMediaJson != null) {
                        OutlinedButton(
                            onClick = onLoadMedia,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            Icon(
                                when (msg.mediaType) {
                                    "image" -> Icons.Default.Image
                                    "video" -> Icons.Default.Videocam
                                    "audio" -> Icons.Default.Audiotrack
                                    "sticker" -> Icons.Default.EmojiEmotions
                                    else -> Icons.Default.Description
                                },
                                null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (msg.localMediaPath != null) "Saved (${msg.mediaType})"
                                else "Load ${msg.mediaType}",
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                if (msg.text.isNotBlank()) {
                    Text(
                        msg.text,
                        color = WaColors.TextPrimary,
                        fontSize = 14.sp
                    )
                }

                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        formatMsgTime(msg.timestamp),
                        color = WaColors.TextSecondary,
                        fontSize = 10.sp
                    )
                    if (msg.fromMe) {
                        Spacer(Modifier.width(4.dp))
                        val tickColor = if (msg.status >= 3) WaColors.ReadTick else WaColors.TextSecondary
                        Icon(
                            if (msg.status >= 2) Icons.Default.DoneAll else Icons.Default.Done,
                            contentDescription = null,
                            tint = tickColor,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun formatMsgTime(ms: Long): String {
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
}
